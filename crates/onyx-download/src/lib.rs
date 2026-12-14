//! Real download engine: resumable HTTP downloads with hash verification,
//! atomic file replacement, progress reporting, concurrency limits and cancellation.

use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};
use std::sync::Arc;
use std::time::Instant;

use futures_util::StreamExt;
use onyx_core::{OnyxError, OnyxResult};
use onyx_http::HttpClient;
use sha1::Digest;
use tokio::io::{AsyncReadExt, AsyncWriteExt};

/// Hashes to verify a download against.
#[derive(Debug, Clone, Default)]
pub struct ExpectedHashes {
    pub sha1: Option<String>,
    pub sha256: Option<String>,
    pub sha512: Option<String>,
    pub size: Option<u64>,
}

impl ExpectedHashes {
    pub fn sha1(hex: impl Into<String>) -> Self {
        Self { sha1: Some(hex.into()), ..Default::default() }
    }
    pub fn sha256(hex: impl Into<String>) -> Self {
        Self { sha256: Some(hex.into()), ..Default::default() }
    }
    pub fn empty() -> Self {
        Self::default()
    }
}

/// Download progress snapshot.
#[derive(Debug, Clone, serde::Serialize)]
pub struct DownloadProgress {
    pub url: String,
    pub downloaded: u64,
    pub total: Option<u64>,
    pub bytes_per_second: u64,
    pub finished: bool,
}

/// Cancellation flag shared with the UI.
#[derive(Debug, Clone, Default)]
pub struct CancelToken(Arc<AtomicBool>);

impl CancelToken {
    pub fn new() -> Self {
        Self::default()
    }
    pub fn cancel(&self) {
        self.0.store(true, Ordering::SeqCst);
    }
    pub fn is_cancelled(&self) -> bool {
        self.0.load(Ordering::SeqCst)
    }
    pub fn from_flag(flag: Arc<AtomicBool>) -> Self {
        Self(flag)
    }
}

/// Progress callback: called with every chunk's aggregated snapshot.
pub type ProgressFn = Arc<dyn Fn(&DownloadProgress) + Send + Sync>;

/// The engine.
pub struct DownloadEngine {
    /// Dedicated client WITHOUT auto-decompression — integrity checks and Range
    /// resume must operate on the exact bytes the CDN serves.
    raw: reqwest::Client,
    rate_limiter: Arc<onyx_http::RateLimiter>,
    max_concurrency: usize,
}

impl DownloadEngine {
    pub fn new(_client: HttpClient) -> Self {
        let raw = reqwest::Client::builder()
            .user_agent(onyx_core::USER_AGENT)
            .no_gzip()
            .no_brotli()
            .no_deflate()
            .timeout(std::time::Duration::from_secs(300))
            .build()
            .expect("raw download client");
        Self {
            raw,
            rate_limiter: Arc::new(onyx_http::RateLimiter::default()),
            max_concurrency: 8,
        }
    }

    pub fn with_concurrency(mut self, n: usize) -> Self {
        self.max_concurrency = n.max(1);
        self
    }

    /// Download `url` into `dest`, resuming from `dest.part` when possible.
    /// Writes atomically (`.part` → rename) and verifies hashes afterwards.
    pub async fn download(
        &self,
        url: &str,
        dest: &Path,
        expected: &ExpectedHashes,
        progress: Option<ProgressFn>,
        cancel: &CancelToken,
    ) -> OnyxResult<()> {
        let part_path = part_path_for(dest);
        if let Some(parent) = dest.parent() {
            tokio::fs::create_dir_all(parent).await?;
        }

        // Resume only when no hash conflict risk and partial exists.
        let mut existing_len = 0u64;
        if part_path.exists() {
            existing_len = tokio::fs::metadata(&part_path).await?.len();
            // A partial file larger than the expected total is garbage — restart.
            if let Some(size) = expected.size {
                if existing_len > size {
                    let _ = tokio::fs::remove_file(&part_path).await;
                    existing_len = 0;
                }
            }
        }

        let mut hasher_sha1 = sha1::Sha1::new();
        let mut hasher_sha256 = sha2::Sha256::new();
        let mut hasher_sha512 = sha2::Sha512::new();
        // If resuming, hash existing prefix first.
        if existing_len > 0 {
            let mut f = tokio::fs::File::open(&part_path).await?;
            let mut buf = vec![0u8; 128 * 1024];
            loop {
                let n = f.read(&mut buf).await?;
                if n == 0 {
                    break;
                }
                hasher_sha1.update(&buf[..n]);
                hasher_sha256.update(&buf[..n]);
                hasher_sha512.update(&buf[..n]);
            }
        }

        // Open request (Range if resuming).
        let mut req = self.raw.get(url);
        if existing_len > 0 {
            req = req.header(reqwest::header::RANGE, format!("bytes={existing_len}-"));
        }
        let host = onyx_http::url::host_of(url).unwrap_or_else(|| "unknown".into());
        self.rate_limiter.acquire(&host).await;
        let resp = req.send().await.map_err(OnyxError::from)?;
        resp.error_for_status_ref().map_err(OnyxError::from)?;

        // Does the server actually honor range / partial?
        let resume_valid = existing_len > 0 && resp.status().as_u16() == 206;
        if existing_len > 0 && !resume_valid {
            // Server restarted from zero — drop the partial prefix hashers.
            hasher_sha1 = sha1::Sha1::new();
            hasher_sha256 = sha2::Sha256::new();
            hasher_sha512 = sha2::Sha512::new();
            existing_len = 0;
        }

        let total_from_headers = content_length(&resp);
        let total = match (&resume_valid, existing_len, total_from_headers) {
            (true, existing, Some(content)) if resp.status().as_u16() == 206 => {
                // 206 + Content-Range
                content_range_total(&resp).or(Some(existing + content))
            }
            _ => total_from_headers,
        };

        // Open writer.
        let mut writer = if resume_valid {
            tokio::fs::OpenOptions::new().append(true).open(&part_path).await?
        } else {
            if part_path.exists() {
                let _ = tokio::fs::remove_file(&part_path).await;
            }
            tokio::fs::File::create(&part_path).await?
        };

        let started = Instant::now();
        let downloaded = Arc::new(AtomicU64::new(existing_len));
        let mut stream = resp.bytes_stream();

        while let Some(chunk) = stream.next().await {
            if cancel.is_cancelled() {
                return Err(OnyxError::Cancelled);
            }
            let chunk = chunk.map_err(OnyxError::from)?;
            hasher_sha1.update(&chunk);
            hasher_sha256.update(&chunk);
            hasher_sha512.update(&chunk);
            writer.write_all(&chunk).await?;
            let now = downloaded.fetch_add(chunk.len() as u64, Ordering::SeqCst) + chunk.len() as u64;
            if let Some(cb) = &progress {
                let elapsed = started.elapsed().as_secs_f64().max(0.001);
                cb(&DownloadProgress {
                    url: url.to_string(),
                    downloaded: now,
                    total,
                    bytes_per_second: ((now - existing_len) as f64 / elapsed) as u64,
                    finished: false,
                });
            }
        }
        writer.flush().await?;
        drop(writer);

        // Truncated stream (clean EOF before the declared size): the CDN can drop
        // a connection without an error — treat as transient and retry by resuming.
        let partial_len = tokio::fs::metadata(&part_path).await?.len();
        if let Some(size) = expected.size {
            if partial_len < size {
                return Err(OnyxError::DownloadFailed {
                    url: url.into(),
                    reason: format!("truncated: got {partial_len} of {size} (retryable)"),
                });
            }
        }

        // Verify.
        let sha1_hex = hex::encode(hasher_sha1.finalize());
        let sha256_hex = hex::encode(hasher_sha256.finalize());
        let sha512_hex = hex::encode(hasher_sha512.finalize());
        let file_len = tokio::fs::metadata(&part_path).await?.len();

        if let Some(size) = expected.size {
            if file_len != size {
                // A failed verification leaves a useless partial — drop it so the
                // next attempt starts clean instead of resuming corrupted bytes.
                let _ = tokio::fs::remove_file(&part_path).await;
                return Err(OnyxError::DownloadFailed {
                    url: url.into(),
                    reason: format!("size mismatch: expected {size}, got {file_len}"),
                });
            }
        }
        // A bad hash must not leave a full-size `.part` behind: the next attempt
        // would resume bytes that can never verify. Drop it before returning.
        let verification: OnyxResult<()> = (|| {
            verify(&dest.display().to_string(), "sha1", &expected.sha1, &sha1_hex)?;
            verify(&dest.display().to_string(), "sha256", &expected.sha256, &sha256_hex)?;
            verify(&dest.display().to_string(), "sha512", &expected.sha512, &sha512_hex)?;
            Ok(())
        })();
        if let Err(err) = verification {
            let _ = tokio::fs::remove_file(&part_path).await;
            return Err(err);
        }

        // Atomic replace.
        if dest.exists() {
            let _ = tokio::fs::remove_file(dest).await;
        }
        tokio::fs::rename(&part_path, dest).await?;

        if let Some(cb) = &progress {
            cb(&DownloadProgress {
                url: url.to_string(),
                downloaded: file_len,
                total: Some(file_len),
                bytes_per_second: 0,
                finished: true,
            });
        }
        Ok(())
    }

    /// Download many files with bounded concurrency.
    /// Returns the list of failures (empty when all succeeded).
    pub async fn download_batch(
        &self,
        jobs: Vec<(String, PathBuf, ExpectedHashes)>,
        progress: Option<ProgressFn>,
        cancel: &CancelToken,
    ) -> Vec<(String, OnyxError)> {
        let semaphore = Arc::new(tokio::sync::Semaphore::new(self.max_concurrency));
        let client = self.raw.clone();
        let rate_limiter = self.rate_limiter.clone();
        let mut handles = Vec::with_capacity(jobs.len());
        for (url, dest, hashes) in jobs {
            let permit = semaphore.clone().acquire_owned().await;
            let cancel = cancel.clone();
            let client = client.clone();
            let progress_for_task = progress.clone();
            let rate_limiter = rate_limiter.clone();
            handles.push(tokio::spawn(async move {
                let engine = DownloadEngine {
                    raw: client,
                    rate_limiter,
                    max_concurrency: 1,
                };
                let _guard = permit;
                let mut result = engine.download(&url, &dest, &hashes, progress_for_task.clone(), &cancel).await;
                // Retry transient failures (flaky CDNs, resets, truncated streams).
                if let Err(err) = &result {
                    let transient = matches!(
                        err,
                        OnyxError::Http(_) | OnyxError::RateLimited { .. } | OnyxError::Io(_) | OnyxError::DownloadFailed { .. }
                    );
                    if transient && !cancel.is_cancelled() {
                        tokio::time::sleep(std::time::Duration::from_millis(700)).await;
                        result = engine.download(&url, &dest, &hashes, progress_for_task, &cancel).await;
                    }
                }
                (url, result)
            }));
        }
        let mut failures = Vec::new();
        for handle in handles {
            match handle.await {
                Ok((url, Ok(()))) => {
                    tracing::debug!("download ok: {url}");
                }
                Ok((url, Err(OnyxError::Cancelled))) => {
                    return vec![(url, OnyxError::Cancelled)];
                }
                Ok((url, Err(e))) => failures.push((url, e)),
                Err(join_err) => failures.push(("join".into(), OnyxError::Other(join_err.to_string()))),
            }
        }
        failures
    }
}

fn part_path_for(dest: &Path) -> PathBuf {
    let mut name = dest
        .file_name()
        .map(|n| n.to_string_lossy().into_owned())
        .unwrap_or_else(|| "file".into());
    name.push_str(".part");
    dest.with_file_name(name)
}

fn content_length(resp: &reqwest::Response) -> Option<u64> {
    resp.headers()
        .get(reqwest::header::CONTENT_LENGTH)?
        .to_str()
        .ok()?
        .parse()
        .ok()
}

fn content_range_total(resp: &reqwest::Response) -> Option<u64> {
    let cr = resp.headers().get(reqwest::header::CONTENT_RANGE)?.to_str().ok()?;
    // format: bytes 100-999/1234
    cr.rsplit('/').next()?.parse().ok()
}

fn verify(path: &str, algo: &str, expected: &Option<String>, actual: &str) -> OnyxResult<()> {
    if let Some(expected) = expected {
        if !expected.eq_ignore_ascii_case(actual) {
            return Err(OnyxError::HashMismatch {
                path: path.into(),
                expected: expected.clone(),
                actual: actual.to_string(),
            });
        }
    }
    let _ = algo;
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;

    /// Minimal HTTP server over tokio TcpListener for tests.
    struct TestServer {
        addr: std::net::SocketAddr,
    }

    impl TestServer {
        async fn spawn(payload: Vec<u8>, support_range: bool) -> Self {
            let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
            let addr = listener.local_addr().unwrap();
            tokio::spawn(async move {
                loop {
                    let Ok((mut sock, _)) = listener.accept().await else { break };
                    let payload = payload.clone();
                    tokio::spawn(async move {
                        let mut buf = [0u8; 8192];
                        let n = sock.read(&mut buf).await.unwrap_or(0);
                        let req = String::from_utf8_lossy(&buf[..n]).to_string();
                        let wants_range = req.contains("Range:");
                        let start = wants_range
                            .then(|| {
                                req.split_whitespace()
                                    .position(|t| t.starts_with("bytes="))
                            })
                            .flatten()
                            .map(|_| {
                                req.lines()
                                    .find_map(|l| l.strip_prefix("Range: bytes="))
                                    .and_then(|r| r.split('-').next())
                                    .and_then(|s| s.parse::<usize>().ok())
                                    .unwrap_or(0)
                            })
                            .unwrap_or(0);

                        if wants_range && support_range {
                            let end = payload.len();
                            let slice = &payload[start.min(end)..end];
                            let head = format!(
                                "HTTP/1.1 206 Partial Content\r\nContent-Range: bytes {start}-{}/{len}\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                                payload.len() - 1,
                                slice.len(),
                                len = payload.len()
                            );
                            let _ = sock.write_all(head.as_bytes()).await;
                            let _ = sock.write_all(slice).await;
                        } else {
                            let head = format!(
                                "HTTP/1.1 200 OK\r\nContent-Length: {}\r\nConnection: close\r\n\r\n",
                                payload.len()
                            );
                            let _ = sock.write_all(head.as_bytes()).await;
                            let _ = sock.write_all(&payload).await;
                        }
                        let _ = sock.flush().await;
                    });
                }
            });
            Self { addr }
        }

        fn url(&self) -> String {
            format!("http://{}", self.addr)
        }
    }

    #[tokio::test]
    async fn downloads_and_verifies_sha256() {
        let payload = b"onyx download engine test payload".repeat(64);
        let server = TestServer::spawn(payload.clone(), false).await;

        let dir = std::env::temp_dir().join(format!("onyx-dl-{}", uuid::Uuid::new_v4()));
        tokio::fs::create_dir_all(&dir).await.unwrap();
        let dest = dir.join("file.bin");

        let mut hasher = sha2::Sha256::new();
        hasher.update(&payload);
        let expected = ExpectedHashes { sha256: Some(hex::encode(hasher.finalize())), ..Default::default() };

        let engine = DownloadEngine::new(HttpClient::default());
        engine
            .download(&server.url(), &dest, &expected, None, &CancelToken::new())
            .await
            .expect("download should succeed");
        assert_eq!(tokio::fs::read(&dest).await.unwrap(), payload);
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[tokio::test]
    async fn hash_mismatch_fails() {
        let server = TestServer::spawn(b"data".to_vec(), false).await;
        let dir = std::env::temp_dir().join(format!("onyx-dl-{}", uuid::Uuid::new_v4()));
        tokio::fs::create_dir_all(&dir).await.unwrap();
        let dest = dir.join("f.bin");
        let engine = DownloadEngine::new(HttpClient::default());
        let err = engine
            .download(&server.url(), &dest, &ExpectedHashes::sha256("00"), None, &CancelToken::new())
            .await;
        assert!(matches!(err, Err(OnyxError::HashMismatch { .. })), "got: {err:?}");
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[tokio::test]
    async fn resume_from_partial() {
        let payload: Vec<u8> = (0..50_000u32).map(|i| (i % 251) as u8).collect();
        let server = TestServer::spawn(payload.clone(), true).await;

        let dir = std::env::temp_dir().join(format!("onyx-dl-{}", uuid::Uuid::new_v4()));
        tokio::fs::create_dir_all(&dir).await.unwrap();
        let dest = dir.join("big.bin");
        let part = dest.with_file_name("big.bin.part");

        // Simulate a previous partial download of the first 12,000 bytes.
        {
            let mut f = std::fs::File::create(&part).unwrap();
            f.write_all(&payload[..12_000]).unwrap();
        }

        let engine = DownloadEngine::new(HttpClient::default());
        engine
            .download(&server.url(), &dest, &ExpectedHashes::empty(), None, &CancelToken::new())
            .await
            .expect("resumed download should succeed");
        assert_eq!(tokio::fs::read(&dest).await.unwrap(), payload);
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[tokio::test]
    async fn batch_reports_failures() {
        let good = TestServer::spawn(b"good".to_vec(), false).await;
        let dir = std::env::temp_dir().join(format!("onyx-dl-{}", uuid::Uuid::new_v4()));
        tokio::fs::create_dir_all(&dir).await.unwrap();

        let jobs = vec![
            (good.url(), dir.join("a.bin"), ExpectedHashes::empty()),
            (
                good.url(),
                dir.join("b.bin"),
                ExpectedHashes::sha1("deadbeef"),
            ),
        ];
        let engine = DownloadEngine::new(HttpClient::default());
        let failures = engine.download_batch(jobs, None, &CancelToken::new()).await;
        assert_eq!(failures.len(), 1, "exactly one job should fail (bad hash)");
        assert!(dir.join("a.bin").exists());
        assert!(!dir.join("b.bin").exists());
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[tokio::test]
    async fn cancellation_stops_download() {
        let payload: Vec<u8> = vec![7u8; 5_000_000];
        let server = TestServer::spawn(payload, false).await;
        let dir = std::env::temp_dir().join(format!("onyx-dl-{}", uuid::Uuid::new_v4()));
        tokio::fs::create_dir_all(&dir).await.unwrap();
        let dest = dir.join("c.bin");

        let cancel = CancelToken::new();
        cancel.cancel();
        let engine = DownloadEngine::new(HttpClient::default());
        let result = engine.download(&server.url(), &dest, &ExpectedHashes::empty(), None, &cancel).await;
        assert!(matches!(result, Err(OnyxError::Cancelled)));
        let _ = std::fs::remove_dir_all(&dir);
    }
}
