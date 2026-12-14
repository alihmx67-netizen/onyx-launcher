//! ONYX Store integration layer.
//!
//! The store backend URL is configurable (`ONYX_STORE_BASE_URL` or settings).
//! The client never holds payment secrets — checkout/2FA happen on the backend website.

use onyx_core::{OnyxError, OnyxResult};
use onyx_http::HttpClient;
use serde::{Deserialize, Serialize};

/// Default marketplace backend used by ONYX builds.
pub const DEFAULT_BASE_URL: &str = "https://oanxe.com";

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct StoreProduct {
    pub id: String,
    pub title: String,
    pub description: String,
    pub category: String, // plugins | mods | tools
    pub price: Option<f64>,
    pub currency: Option<String>,
    pub author: Option<String>,
    pub image_url: Option<String>,
    pub featured: bool,
    pub updated_at: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct StorePage {
    pub items: Vec<StoreProduct>,
    pub total: u64,
}

/// Client for the ONYX store backend. Unavailable when not configured — honest state.
pub struct StoreClient {
    http: HttpClient,
    base_url: Option<String>,
    /// Ready-to-send `Bearer <key>` header value.
    authorization: Option<String>,
}

impl StoreClient {
    /// Resolve base URL from settings > env `ONYX_STORE_BASE_URL`.
    pub fn new(http: HttpClient, configured_base_url: Option<String>) -> Self {
        Self::with_api_key(http, configured_base_url, None)
    }

    /// Same as [`new`](Self::new) with an optional Bearer token for private
    /// store endpoints. The key is only attached to ONYX store requests.
    pub fn with_api_key(
        http: HttpClient,
        configured_base_url: Option<String>,
        api_key: Option<String>,
    ) -> Self {
        let base_url = configured_base_url
            .filter(|s| !s.trim().is_empty())
            .or_else(|| std::env::var("ONYX_STORE_BASE_URL").ok())
            .filter(|s| !s.trim().is_empty());
        let authorization = api_key
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
            .map(|key| format!("Bearer {key}"));
        Self { http, base_url, authorization }
    }

    pub fn is_configured(&self) -> bool {
        self.base_url.is_some()
    }

    pub fn has_api_key(&self) -> bool {
        self.authorization.is_some()
    }

    pub fn base_url(&self) -> Option<&str> {
        self.base_url.as_deref()
    }

    fn setup_error() -> OnyxError {
        OnyxError::SetupNeeded(
            "متجر ONYX غير مربوط بعد. ضع عنوان خدمة المتجر في ONYX_STORE_BASE_URL أو إعدادات اللانشر، مع توثيق نقاط النهاية في docs/STORE-INTEGRATION.md".into(),
        )
    }

    fn check(&self) -> OnyxResult<&str> {
        self.base_url
            .as_deref()
            .ok_or_else(Self::setup_error)
    }

    fn auth_headers(&self) -> Vec<(&str, &str)> {
        let mut headers = vec![("Accept", "application/json")];
        if let Some(value) = self.authorization.as_deref() {
            headers.push(("Authorization", value));
        }
        headers
    }

    /// List products from the official backend endpoint `GET {base}/api/v1/products`.
    pub async fn products(&self, category: Option<&str>, page: u32) -> OnyxResult<StorePage> {
        let base = self.check()?;
        let mut url = format!("{base}/api/v1/products?page={page}");
        if let Some(cat) = category.filter(|c| !c.trim().is_empty()) {
            url.push_str(&format!("&category={}", urlencoded(cat)));
        }
        let cache = cache_key(&format!(
            "store-{}-{cat}-{page}",
            base_tag(base),
            cat = category.unwrap_or("all")
        ));
        let cached: Option<StorePage> = read_cache(&cache);
        if let Some(cached) = cached {
            return Ok(cached);
        }
        let headers = self.auth_headers();
        let bytes = self.http.get_bytes_with_headers(&url, &headers).await?;
        let page_data: StorePage = serde_json::from_slice(&bytes)?;
        write_cache(&cache, &page_data);
        Ok(page_data)
    }

    /// One product: `GET {base}/api/v1/products/{id}`.
    pub async fn product(&self, id: &str) -> OnyxResult<StoreProduct> {
        let base = self.check()?;
        let url = format!("{base}/api/v1/products/{}", urlencoded(id));
        let headers = self.auth_headers();
        let bytes = self.http.get_bytes_with_headers(&url, &headers).await?;
        Ok(serde_json::from_slice(&bytes)?)
    }
}

fn urlencoded(s: &str) -> String {
    s.bytes()
        .map(|b| match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' => (b as char).to_string(),
            _ => format!("%{b:02X}"),
        })
        .collect()
}

fn base_tag(base: &str) -> String {
    use std::hash::{Hash, Hasher};
    let mut hasher = std::collections::hash_map::DefaultHasher::new();
    base.hash(&mut hasher);
    format!("{:x}", hasher.finish())
}

fn cache_dir() -> std::path::PathBuf {
    onyx_core::OnyxPaths::detect().launcher_cache()
}

fn cache_key(name: &str) -> std::path::PathBuf {
    cache_dir().join("store").join(format!("{name}.json"))
}

fn read_cache<T: serde::de::DeserializeOwned>(path: &std::path::Path) -> Option<T> {
    let meta = std::fs::metadata(path).ok()?;
    let age = meta.modified().ok()?.elapsed().ok()?;
    // Store listings change (new products, prices) — keep the cache short.
    if age > std::time::Duration::from_secs(120) {
        return None;
    }
    onyx_core::util::read_json(path)
}

fn write_cache<T: Serialize>(path: &std::path::Path, value: &T) {
    let _ = onyx_core::util::write_json(path, value);
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn unconfigured_store_is_honest() {
        let client = StoreClient::new(HttpClient::default(), None);
        std::env::remove_var("ONYX_STORE_BASE_URL");
        assert!(!client.is_configured());
        let err = tokio_block(client.products(None, 1));
        assert!(matches!(err, Err(OnyxError::SetupNeeded(_))), "got: {err:?}");
    }

    #[test]
    fn configured_store_builds_urls() {
        let client = StoreClient::new(
            HttpClient::default(),
            Some("https://store.onyx.example".into()),
        );
        assert!(client.is_configured());
        assert_eq!(client.base_url(), Some("https://store.onyx.example"));
        assert!(!client.has_api_key());
    }

    #[test]
    fn api_key_is_sent_as_bearer() {
        let client = StoreClient::with_api_key(
            HttpClient::default(),
            Some("https://oanxe.com".into()),
            Some("oanxe_live_test".into()),
        );
        assert!(client.has_api_key());
        let headers = client.auth_headers();
        assert!(headers.contains(&("Authorization", "Bearer oanxe_live_test")));
    }

    fn tokio_block<F: std::future::Future>(fut: F) -> F::Output {
        let rt = tokio::runtime::Builder::new_current_thread()
            .enable_all()
            .build()
            .unwrap();
        rt.block_on(fut)
    }
}
