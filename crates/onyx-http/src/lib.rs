//! Shared async HTTP client with User-Agent, timeouts, retries and per-host rate limiting.
//!
//! Every outbound request made by ONYX goes through this client so that remote
//! services (Mojang, Modrinth, Adoptium, …) can identify traffic and we can
//! respect their rate limits.

use std::collections::HashMap;
use std::sync::Arc;
use std::time::{Duration, Instant};

use onyx_core::OnyxResult;
use parking_lot::Mutex;
use serde::de::DeserializeOwned;

/// Per-host rate limit state.
struct HostLimit {
    min_interval: Duration,
    last_request: Instant,
}

/// Rate limiter enforcing a minimum interval between requests to the same host.
#[derive(Default)]
pub struct RateLimiter {
    limits: Mutex<HashMap<String, HostLimit>>,
}

impl RateLimiter {
    /// Register a minimum interval for a host (e.g. `api.modrinth.com`).
    pub fn set_limit(&self, host: &str, min_interval: Duration) {
        self.limits.lock().insert(
            host.to_string(),
            HostLimit { min_interval, last_request: Instant::now() - min_interval },
        );
    }

    /// Wait until the next request to `host` is allowed.
    pub async fn acquire(&self, host: &str) {
        let wait = {
            let mut limits = self.limits.lock();
            if let Some(limit) = limits.get_mut(host) {
                let elapsed = limit.last_request.elapsed();
                if elapsed < limit.min_interval {
                    Some(limit.min_interval - elapsed)
                } else {
                    limit.last_request = Instant::now();
                    None
                }
            } else {
                None
            }
        };
        if let Some(delay) = wait {
            tokio::time::sleep(delay).await;
            let mut limits = self.limits.lock();
            if let Some(limit) = limits.get_mut(host) {
                limit.last_request = Instant::now();
            }
        }
    }
}

/// ONYX HTTP client.
#[derive(Clone)]
pub struct HttpClient {
    inner: reqwest::Client,
    rate_limiter: Arc<RateLimiter>,
    max_retries: u32,
}

impl Default for HttpClient {
    fn default() -> Self {
        Self::new(onyx_core::USER_AGENT).expect("default client")
    }
}

impl HttpClient {
    pub fn new(user_agent: &str) -> reqwest::Result<Self> {
        let inner = reqwest::Client::builder()
            .user_agent(user_agent)
            .timeout(Duration::from_secs(60))
            .connect_timeout(Duration::from_secs(20))
            .pool_idle_timeout(Duration::from_secs(60))
            .build()?;
        Ok(Self {
            inner,
            rate_limiter: Arc::new(RateLimiter::default()),
            max_retries: 3,
        })
    }

    pub fn rate_limiter(&self) -> &RateLimiter {
        &self.rate_limiter
    }

    pub fn raw(&self) -> &reqwest::Client {
        &self.inner
    }

    fn host_of(url: &str) -> String {
        url::host_of(url).unwrap_or_else(|| "unknown".into())
    }

    /// GET with retries and rate limiting, returning raw bytes.
    pub async fn get_bytes(&self, url: &str) -> OnyxResult<Vec<u8>> {
        let host = Self::host_of(url);
        let mut attempt = 0u32;
        loop {
            self.rate_limiter.acquire(&host).await;
            let result = self.inner.get(url).send().await;
            match result {
                Ok(resp) => {
                    let status = resp.status();
                    if status.as_u16() == 429 {
                        let wait = resp
                            .headers()
                            .get("retry-after")
                            .and_then(|v| v.to_str().ok())
                            .and_then(|v| v.parse::<u64>().ok())
                            .unwrap_or(2);
                        tokio::time::sleep(Duration::from_secs(wait.min(10))).await;
                        continue;
                    }
                    let resp = resp.error_for_status().map_err(|e| onyx_core::OnyxError::from(e))?;
                    let bytes = resp.bytes().await.map_err(onyx_core::OnyxError::from)?;
                    return Ok(bytes.to_vec());
                }
                Err(e) if e.is_timeout() || e.is_connect() => {
                    attempt += 1;
                    if attempt > self.max_retries {
                        return Err(onyx_core::OnyxError::from(e));
                    }
                    tokio::time::sleep(Duration::from_millis(300 * 2u64.pow(attempt - 1))).await;
                }
                Err(e) => return Err(onyx_core::OnyxError::from(e)),
            }
        }
    }

    /// GET with headers (e.g. Authorization), retries and rate limiting; raw bytes.
    pub async fn get_bytes_with_headers(
        &self,
        url: &str,
        headers: &[(&str, &str)],
    ) -> OnyxResult<Vec<u8>> {
        let host = Self::host_of(url);
        self.rate_limiter.acquire(&host).await;
        let mut req = self.inner.get(url);
        for (k, v) in headers {
            req = req.header(*k, *v);
        }
        let resp = req.send().await.map_err(onyx_core::OnyxError::from)?;
        let status = resp.status();
        let bytes = resp.bytes().await.map_err(onyx_core::OnyxError::from)?;
        if !status.is_success() {
            // Callers (auth in particular) need the real status to distinguish
            // an expired token from a network failure.
            return Err(onyx_core::OnyxError::HttpStatus {
                status: status.as_u16(),
                url: url.to_string(),
            });
        }
        Ok(bytes.to_vec())
    }

    /// GET and parse JSON.
    pub async fn get_json<T: DeserializeOwned>(&self, url: &str) -> OnyxResult<T> {
        let bytes = self.get_bytes(url).await?;
        Ok(serde_json::from_slice(&bytes)?)
    }

    /// GET JSON from the first reachable URL in `urls` (mirror fallback).
    pub async fn get_json_first<T: DeserializeOwned>(&self, urls: &[&str]) -> OnyxResult<T> {
        let mut last_err = None;
        for url in urls {
            match self.get_json::<T>(url).await {
                Ok(v) => return Ok(v),
                Err(e) => last_err = Some(e),
            }
        }
        Err(last_err.unwrap_or(onyx_core::OnyxError::NotFound("no urls provided".into())))
    }

    /// POST JSON body and parse the JSON reply.
    pub async fn post_json<T: DeserializeOwned>(
        &self,
        url: &str,
        body: &serde_json::Value,
        headers: &[(&str, &str)],
    ) -> OnyxResult<T> {
        let host = Self::host_of(url);
        self.rate_limiter.acquire(&host).await;
        let mut req = self.inner.post(url).json(body);
        for (k, v) in headers {
            req = req.header(*k, *v);
        }
        let resp = req.send().await.map_err(onyx_core::OnyxError::from)?;
        let status = resp.status();
        let bytes = resp.bytes().await.map_err(onyx_core::OnyxError::from)?;
        if !status.is_success() {
            return Err(onyx_core::OnyxError::HttpStatus {
                status: status.as_u16(),
                url: url.to_string(),
            });
        }
        Ok(serde_json::from_slice(&bytes)?)
    }

    /// POST a form body (urlencoded pairs) and parse the JSON reply.
    pub async fn post_form<T: DeserializeOwned>(
        &self,
        url: &str,
        form: &[(&str, &str)],
    ) -> OnyxResult<T> {
        let host = Self::host_of(url);
        self.rate_limiter.acquire(&host).await;
        let resp = self
            .inner
            .post(url)
            .form(form)
            .send()
            .await
            .map_err(onyx_core::OnyxError::from)?;
        let status = resp.status();
        let bytes = resp.bytes().await.map_err(onyx_core::OnyxError::from)?;
        if !status.is_success() {
            // Microsoft token errors carry a JSON body with error codes — surface it.
            if let Ok(json) = serde_json::from_slice::<serde_json::Value>(&bytes) {
                return Err(onyx_core::OnyxError::Auth(format!(
                    "HTTP {} from {url}: {json}",
                    status.as_u16()
                )));
            }
            return Err(onyx_core::OnyxError::HttpStatus {
                status: status.as_u16(),
                url: url.to_string(),
            });
        }
        Ok(serde_json::from_slice(&bytes)?)
    }
}

/// Tiny URL helpers.
pub mod url {
    /// Extract `host[:port]` from a URL string.
    pub fn host_of(url: &str) -> Option<String> {
        let rest = url
            .strip_prefix("https://")
            .or_else(|| url.strip_prefix("http://"))?;
        let end = rest.find('/').unwrap_or(rest.len());
        Some(rest[..end].to_string())
    }

    /// Extract the path portion of a URL (used for caching keys).
    pub fn path_of(url: &str) -> Option<String> {
        let rest = url
            .strip_prefix("https://")
            .or_else(|| url.strip_prefix("http://"))?;
        Some(match rest.find('/') {
            Some(i) => rest[i..].to_string(),
            None => "/".to_string(),
        })
    }
}

#[cfg(test)]
mod tests {
    use super::url::*;

    #[test]
    fn host_extraction() {
        assert_eq!(host_of("https://api.modrinth.com/v2/search?q=a"), Some("api.modrinth.com".into()));
        assert_eq!(host_of("http://localhost:3000/x"), Some("localhost:3000".into()));
        assert_eq!(host_of("ftp://x"), None);
    }

    #[test]
    fn path_extraction() {
        assert_eq!(path_of("https://api.modrinth.com/v2/search"), Some("/v2/search".into()));
    }

    #[tokio::test]
    async fn rate_limiter_waits() {
        let rl = super::RateLimiter::default();
        rl.set_limit("test-host", std::time::Duration::from_millis(80));
        let start = std::time::Instant::now();
        rl.acquire("test-host").await;
        rl.acquire("test-host").await;
        let elapsed = start.elapsed();
        assert!(elapsed.as_millis() >= 70, "rate limiter did not wait: {elapsed:?}");
    }
}
