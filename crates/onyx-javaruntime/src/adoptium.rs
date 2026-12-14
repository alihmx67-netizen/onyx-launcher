//! Adoptium (Temurin) runtime provisioning: download + extract + register.

use std::path::PathBuf;

use onyx_core::OnyxResult;
use onyx_download::{CancelToken, DownloadEngine, ExpectedHashes};
use onyx_http::HttpClient;
use serde::{Deserialize, Serialize};

const ADOPTIUM_BINARY_URL: &str = "https://api.adoptium.net/v3/binary/latest/{major}/ga/{os}/{arch}/jdk/hotspot/normal/eclipse";
const ADOPTIUM_ASSETS_URL: &str =
    "https://api.adoptium.net/v3/assets/latest/{major}/hotspot?architecture={arch}&image_type=jdk&os={os}&vendor=eclipse";

/// Metadata recorded beside each managed runtime.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ManagedRuntimeInfo {
    pub major: u32,
    pub full_version: String,
    pub downloaded_at: String,
    pub source: String,
}

/// Downloads and manages ONYX-owned Java runtimes.
pub struct AdoptiumProvisioner {
    runtimes_dir: PathBuf,
    http: HttpClient,
    engine: DownloadEngine,
}

impl AdoptiumProvisioner {
    pub fn new(runtimes_dir: PathBuf, http: HttpClient) -> Self {
        let engine = DownloadEngine::new(http.clone()).with_concurrency(4);
        Self { runtimes_dir, http, engine }
    }

    /// List available Temurin builds for a Java major.
    pub async fn available_builds(&self, major: u32) -> OnyxResult<Vec<AdoptiumAsset>> {
        let os = adoptium_os();
        let arch = adoptium_arch();
        let url = ADOPTIUM_ASSETS_URL
            .replace("{major}", &major.to_string())
            .replace("{os}", os)
            .replace("{arch}", arch);
        self.http.get_json(&url).await
    }

    /// Resolve candidate archive URLs for this platform, best first:
    /// 1. Amazon Corretto (fast CDN). 2. Adoptium assets package link. 3. Adoptium binary endpoint.
    async fn resolve_zip_urls(&self, major: u32) -> Vec<String> {
        let os = adoptium_os();
        let mut urls = Vec::new();
        if cfg!(target_pointer_width = "64") {
            let corretto = match os {
                "windows" => Some(format!(
                    "https://corretto.aws/downloads/latest/amazon-corretto-{major}-x64-windows-jdk.zip"
                )),
                "linux" => Some(format!(
                    "https://corretto.aws/downloads/latest/amazon-corretto-{major}-x64-linux-jdk.tar.gz"
                )),
                "mac" => Some(format!(
                    "https://corretto.aws/downloads/latest/amazon-corretto-{major}-aarch64-macos-jdk.tar.gz"
                )),
                _ => None,
            };
            if let Some(url) = corretto {
                urls.push(url);
            }
        }
        // Adoptium assets API (tolerant parsing — only the package link is needed).
        let assets_url = ADOPTIUM_ASSETS_URL
            .replace("{major}", &major.to_string())
            .replace("{os}", os)
            .replace("{arch}", adoptium_arch());
        if let Ok(value) = self.http.get_json::<serde_json::Value>(&assets_url).await {
            if let Some(entries) = value.as_array() {
                for entry in entries {
                    if let Some(binaries) = entry.get("binaries").and_then(|b| b.as_array()) {
                        for binary in binaries {
                            if let Some(link) = binary.pointer("/package/link").and_then(|l| l.as_str()) {
                                let name = binary.pointer("/package/name").and_then(|n| n.as_str()).unwrap_or("");
                                let name_ok = match os {
                                    "windows" => name.ends_with(".zip"),
                                    _ => name.ends_with(".tar.gz"),
                                };
                                if name_ok && !urls.iter().any(|u| u == link) {
                                    urls.push(link.to_string());
                                }
                            }
                        }
                    }
                }
            }
        }
        urls.push(ADOPTIUM_BINARY_URL
            .replace("{major}", &major.to_string())
            .replace("{os}", os)
            .replace("{arch}", adoptium_arch()));
        urls
    }

    /// Ensure a managed runtime for `major` exists; downloads when missing.
    /// Returns the java executable path.
    pub async fn ensure_runtime(
        &self,
        major: u32,
        progress: Option<onyx_download::ProgressFn>,
        cancel: &CancelToken,
    ) -> OnyxResult<PathBuf> {
        let dir = self.runtimes_dir.join(format!("java-{major}"));
        let exe = dir.join("bin").join(onyx_javaruntime_detect_java_exe());
        if exe.exists() {
            return Ok(exe);
        }
        tokio::fs::create_dir_all(&self.runtimes_dir).await?;

        let candidates = self.resolve_zip_urls(major).await;
        let zip_path = self.runtimes_dir.join(format!("temurin-{major}.zip"));
        // Try each archive source in order; each gets a retry for transient errors.
        let mut download_err = None;
        'sources: for zip_url in &candidates {
            for attempt in 0..2u32 {
                match self
                    .engine
                    .download(zip_url, &zip_path, &ExpectedHashes::empty(), progress.clone(), cancel)
                    .await
                {
                    Ok(()) => {
                        download_err = None;
                        break 'sources;
                    }
                    Err(err) if attempt == 0 && !cancel.is_cancelled() => {
                        tracing::warn!(%err, "runtime download retry");
                        tokio::time::sleep(std::time::Duration::from_secs(1)).await;
                    }
                    Err(err) => download_err = Some(err),
                }
            }
        }
        if let Some(err) = download_err {
            return Err(err);
        }

        // Extract (strip the top-level "jdk-…" folder).
        let staging = self.runtimes_dir.join(format!(".staging-{major}"));
        let _ = onyx_core::util::remove_tree(&staging);
        tokio::fs::create_dir_all(&staging).await?;
        {
            let file = tokio::fs::File::open(&zip_path).await?;
            let mut archive = zip::ZipArchive::new(std::io::BufReader::new(file.into_std().await))?;
            for i in 0..archive.len() {
                let mut entry = archive.by_index(i)?;
                let Some(path) = entry.enclosed_name() else { continue };
                let components = path.components().collect::<Vec<_>>();
                // Skip the first component (jdk-xx folder).
                let rel: PathBuf = components.into_iter().skip(1).collect();
                if rel.as_os_str().is_empty() {
                    continue;
                }
                let out = staging.join(&rel);
                if entry.is_dir() {
                    let _ = tokio::fs::create_dir_all(&out).await;
                } else {
                    if let Some(parent) = out.parent() {
                        let _ = tokio::fs::create_dir_all(parent).await;
                    }
                    let mut buffer = Vec::new();
                    std::io::Read::read_to_end(&mut entry, &mut buffer)?;
                    let _ = onyx_core::util::atomic_write(&out, &buffer);
                }
            }
        }

        // Move staging into place.
        if dir.exists() {
            let _ = onyx_core::util::remove_tree(&dir);
        }
        tokio::fs::rename(&staging, &dir).await?;
        let _ = onyx_core::util::remove_tree(&zip_path);

        if !exe.exists() {
            return Err(onyx_core::OnyxError::InvalidData(format!(
                "runtime for java {major} extracted but executable missing: {}",
                exe.display()
            )));
        }

        let info = ManagedRuntimeInfo {
            major,
            full_version: "adoptium-latest".into(),
            downloaded_at: onyx_core::util::now_iso(),
            source: "adoptium.net".into(),
        };
        let _ = onyx_core::util::write_json(&self.runtimes_dir.join(format!("java-{major}.json")), &info);
        Ok(exe)
    }
}

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct AdoptiumAsset {
    #[serde(rename = "display_name", default)]
    pub display_name: String,
    /// The v3 assets API returns an array of binaries.
    #[serde(default)]
    pub binaries: Vec<AdoptiumBinary>,
    #[serde(default)]
    pub release_name: Option<String>,
}

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct AdoptiumBinary {
    pub package: Option<AdoptiumPackage>,
}

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct AdoptiumPackage {
    pub name: String,
    #[serde(rename = "link")]
    pub link: String,
}

fn adoptium_os() -> &'static str {
    if cfg!(target_os = "windows") {
        "windows"
    } else if cfg!(target_os = "macos") {
        "mac"
    } else {
        "linux"
    }
}

fn adoptium_arch() -> &'static str {
    if cfg!(target_pointer_width = "64") {
        "x64"
    } else {
        "x32"
    }
}

fn onyx_javaruntime_detect_java_exe() -> &'static str {
    crate::detect::java_exe_name()
}
