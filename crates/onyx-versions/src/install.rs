//! Version installation: client jar, libraries, natives and assets — verified & cached.

use std::path::{Path, PathBuf};

use onyx_core::{OnyxError, OnyxResult};
use onyx_download::{CancelToken, DownloadEngine, ExpectedHashes};
use onyx_http::HttpClient;
use serde::{Deserialize, Serialize};
use sha1::Digest;

use crate::manifest::{ManifestService, VersionManifestV2};
use crate::profile::{maven_to_path, ArtifactRef, OnyxVersionProfile};
use crate::version::{self, VersionJson};

/// Which side a version is prepared for.
#[derive(Debug, Clone, Copy, PartialEq, Eq, serde::Serialize)]
pub enum InstallSide {
    Client,
    Server,
}

#[derive(Debug, Clone, Serialize)]
pub struct InstalledVersion {
    pub id: String,
    pub version_dir: PathBuf,
    pub client_jar: Option<PathBuf>,
    pub asset_index_id: Option<String>,
    pub java_major: Option<u32>,
}

/// Shared game storage (versions/, libraries/, assets/) + services.
pub struct GameStore {
    pub paths: onyx_core::OnyxPaths,
    pub http: HttpClient,
    pub downloads: DownloadEngine,
    pub manifest: ManifestService,
}

impl GameStore {
    pub fn new(paths: onyx_core::OnyxPaths) -> Self {
        let http = HttpClient::default();
        let downloads = DownloadEngine::new(http.clone());
        let manifest = ManifestService::new(http.clone(), &paths.launcher_cache());
        Self { paths, http, downloads, manifest }
    }

    /// Ensure the official manifest is loaded (returns it).
    pub async fn manifest(&self, force: bool) -> OnyxResult<VersionManifestV2> {
        self.manifest.fetch(force).await
    }

    /// A ready-to-run version: downloads everything that is missing.
    pub async fn install_version(
        &self,
        id: &str,
        side: InstallSide,
        progress: Option<onyx_download::ProgressFn>,
        cancel: &CancelToken,
    ) -> OnyxResult<InstalledVersion> {
        // 1. Fetch version JSON.
        let (json_url, json_sha1) = self.manifest.version_json_url(id).await?;
        let json_bytes = self.http.get_bytes(&json_url).await?;
        if let Some(expected) = json_sha1.as_deref() {
            let mut hasher = sha1::Sha1::new();
            hasher.update(&json_bytes);
            let actual = hex::encode(hasher.finalize());
            if !actual.eq_ignore_ascii_case(expected) {
                return Err(OnyxError::HashMismatch {
                    path: json_url.clone(),
                    expected: expected.into(),
                    actual,
                });
            }
        }
        let json: VersionJson = serde_json::from_slice(&json_bytes)?;
        self.install_version_json(id, json, side, progress, cancel).await
    }

    /// Install an arbitrary version profile (Fabric-style) that is not part of
    /// the official manifest. `inheritsFrom` is still resolved against the
    /// official parent, so libraries/assets/arguments remain real Mojang data.
    pub async fn install_version_json(
        &self,
        id: &str,
        json: VersionJson,
        side: InstallSide,
        progress: Option<onyx_download::ProgressFn>,
        cancel: &CancelToken,
    ) -> OnyxResult<InstalledVersion> {
        // 2. Resolve inheritance (loader profiles like fabric inherit the base version).
        let effective = match &json.inherits_from {
            Some(parent_id) => {
                let (parent_url, _parent_sha) = self.manifest.version_json_url(parent_id).await?;
                let parent: VersionJson = self.http.get_json(&parent_url).await?;
                let parent = match parent.inherits_from.clone() {
                    Some(grand) => {
                        let (gurl, gsha) = self.manifest.version_json_url(&grand).await?;
                        let grand_json: VersionJson = self.http.get_json(&gurl).await?;
                        let _ = gsha;
                        version::resolve_inheritance(grand_json, parent)
                    }
                    None => parent,
                };
                version::resolve_inheritance(parent, json.clone())
            }
            None => json.clone(),
        };

        let version_dir = self.paths.versions().join(id);
        tokio::fs::create_dir_all(&version_dir).await?;

        // 3. Persist the ONYX profile for this version. The saved version JSON is
        // the MERGED profile so launch argument templates include both the base
        // game arguments and the loader's own JVM flags.
        let profile = build_profile(id, &effective, side);
        profile.save(&version_dir.join("onyx-profile.json"))?;
        if let Ok(bytes) = serde_json::to_vec_pretty(&effective) {
            let _ = onyx_core::util::atomic_write(&version_dir.join(format!("{id}.json")), &bytes);
        }

        let os = os_name();
        let arch = if cfg!(target_pointer_width = "64") { 64 } else { 32 };

        // 4. Client/server jar.
        let client_jar_path = version_dir.join(format!("{id}.jar"));
        let key = if side == InstallSide::Client { "client" } else { "server" };
        let mut jobs: Vec<(String, PathBuf, ExpectedHashes)> = Vec::new();
        let mut client_jar = None;
        if let Some(entry) = effective.downloads.get(key) {
            let dest = if side == InstallSide::Client {
                client_jar_path.clone()
            } else {
                version_dir.join(format!("{id}-server.jar"))
            };
            client_jar = Some(dest.clone());
            jobs.push((
                entry.url.clone(),
                dest,
                ExpectedHashes {
                    sha1: entry.sha1.clone(),
                    ..Default::default()
                },
            ));
        }

        // 5. Libraries (rules-filtered).
        let mut artifacts: Vec<ArtifactRef> = Vec::new();
        for lib in &effective.libraries {
            if let Some(entry) = lib.artifact_for(os, arch) {
                if entry.url.is_empty() {
                    continue;
                }
                let path = library_relative_path(&lib.name);
                artifacts.push(ArtifactRef {
                    url: entry.url.clone(),
                    size: entry.size,
                    sha1: entry.sha1.clone(),
                    path: path.clone(),
                });
                let dest = self.paths.libraries().join(&path);
                jobs.push((
                    entry.url.clone(),
                    dest,
                    ExpectedHashes { sha1: entry.sha1.clone(), size: Some(entry.size).filter(|s| *s > 0), ..Default::default() },
                ));
            }
            if side == InstallSide::Client {
                if let Some(native) = lib.native_for(os, arch) {
                    if native.url.is_empty() {
                        continue;
                    }
                    let path = native_relative_path(&lib.name);
                    artifacts.push(ArtifactRef {
                        url: native.url.clone(),
                        size: native.size,
                        sha1: native.sha1.clone(),
                        path: path.clone(),
                    });
                    jobs.push((
                        native.url.clone(),
                        self.paths.libraries().join(&path),
                        ExpectedHashes { sha1: native.sha1.clone(), ..Default::default() },
                    ));
                }
            }
        }

        // 6. Assets index + objects (client only; servers don't need assets).
        let mut asset_index_id = None;
        if side == InstallSide::Client {
            if let Some(asset_index) = &effective.asset_index {
                let index_dest = self
                    .paths
                    .assets()
                    .join("indexes")
                    .join(format!("{}.json", asset_index.id));
                self.downloads
                    .download(
                        &asset_index.url,
                        &index_dest,
                        &ExpectedHashes {
                            sha1: asset_index.sha1.clone(),
                            ..Default::default()
                        },
                        None,
                        cancel,
                    )
                    .await?;
                let index_bytes = tokio::fs::read(&index_dest).await?;
                asset_index_id = Some(asset_index.id.clone());
                #[derive(Deserialize)]
                struct AssetObjects {
                    objects: std::collections::BTreeMap<String, AssetObject>,
                }
                #[derive(Deserialize)]
                struct AssetObject {
                    hash: String,
                    size: u64,
                }
                let assets: AssetObjects = serde_json::from_slice(&index_bytes)?;
                let objects = assets.objects;
                let total_assets = objects.len();
                tracing::info!(total_assets, "asset index loaded");
                for (name, obj) in objects {
                    if cancel.is_cancelled() {
                        return Err(OnyxError::Cancelled);
                    }
                    let hash = obj.hash.clone();
                    let prefix = &hash[..2];
                    let dest = self
                        .paths
                        .assets()
                        .join("objects")
                        .join(prefix)
                        .join(&hash);
                    if dest.exists() && onyx_core::util::sha1_file(&dest).ok() == Some(hash.clone()) {
                        // Also provide the "virtual legacy" name mapping for old versions.
                        let virtual_path = self.paths.assets().join("virtual").join("legacy").join(&name);
                        if !virtual_path.exists() {
                            if let Some(parent) = virtual_path.parent() {
                                let _ = tokio::fs::create_dir_all(parent).await;
                            }
                            if tokio::fs::hard_link(&dest, &virtual_path).await.is_err() {
                                let _ = tokio::fs::copy(&dest, &virtual_path).await;
                            }
                        }
                        continue;
                    }
                    jobs.push((
                        format!("https://resources.download.minecraft.net/{prefix}/{hash}"),
                        dest,
                        ExpectedHashes { sha1: Some(hash), size: Some(obj.size), ..Default::default() },
                    ));
                }
            }
        }

        // 7. Download everything (hash verified inside the engine).
        let failures = self.downloads.download_batch(jobs, progress, cancel).await;
        if let Some((url, err)) = failures.first() {
            if matches!(err, OnyxError::Cancelled) {
                return Err(OnyxError::Cancelled);
            }
            return Err(OnyxError::DownloadFailed {
                url: url.clone(),
                reason: err.to_string(),
            });
        }

        // 8. Extract natives for client installs.
        if side == InstallSide::Client {
            let natives_dir = self.paths.libraries().join("natives").join(id);
            tokio::fs::create_dir_all(&natives_dir).await?;
            for artifact in &artifacts {
                if artifact.path.contains("natives-") {
                    let jar = self.paths.libraries().join(&artifact.path);
                    if jar.exists() {
                        extract_natives(&jar, &natives_dir).await?;
                    }
                }
            }
        }

        // 9. Logging config.
        if side == InstallSide::Client {
            if let Some((_, section)) = effective.logging.iter().next() {
                if let Some(file) = &section.file {
                    let dest = self
                        .paths
                        .assets()
                        .join("log_configs")
                        .join(&file.id);
                    let _ = self
                        .downloads
                        .download(
                            &file.url,
                            &dest,
                            &ExpectedHashes { sha1: file.sha1.clone(), ..Default::default() },
                            None,
                            cancel,
                        )
                        .await;
                }
            }
        }

        Ok(InstalledVersion {
            id: id.to_string(),
            version_dir,
            client_jar,
            asset_index_id,
            java_major: effective.java_version.as_ref().map(|j| j.major_version),
        })
    }

    /// Check whether a version has been installed before.
    pub fn is_installed(&self, id: &str) -> bool {
        let dir = self.paths.versions().join(id);
        dir.join("onyx-profile.json").exists()
    }

    /// Deep integrity check: client jar, natives and every asset object present.
    fn install_is_complete(&self, id: &str, side: InstallSide, profile: &OnyxVersionProfile) -> bool {
        let dir = self.paths.versions().join(id);
        let client_jar = dir.join(format!("{id}.jar"));
        if side == InstallSide::Client && !client_jar.exists() {
            return false;
        }
        // Natives must be extracted at least once.
        if side == InstallSide::Client && !profile.natives.is_empty() {
            let natives_dir = self.paths.libraries().join("natives").join(id);
            let has_files = std::fs::read_dir(&natives_dir)
                .map(|mut it| it.next().is_some())
                .unwrap_or(false);
            if !has_files {
                return false;
            }
        }
        // Every asset object must exist (cheap metadata checks, hash-verified
        // lazily by a full reinstall if something is off).
        if side == InstallSide::Client {
            if let Some(index) = &profile.asset_index {
                let index_path = self.paths.assets().join("indexes").join(format!("{}.json", index.id));
                if let Some(bytes) = std::fs::read(&index_path).ok() {
                    #[derive(Deserialize)]
                    struct AssetObjects {
                        objects: std::collections::BTreeMap<String, AssetObject>,
                    }
                    #[derive(Deserialize)]
                    struct AssetObject {
                        hash: String,
                    }
                    if let Ok(assets) = serde_json::from_slice::<AssetObjects>(&bytes) {
                        for obj in assets.objects.values() {
                            let object_path = self
                                .paths
                                .assets()
                                .join("objects")
                                .join(&obj.hash[..2])
                                .join(&obj.hash);
                            if !object_path.exists() {
                                return false;
                            }
                        }
                    }
                }
            }
        }
        true
    }

    pub async fn ensure_installed(
        &self,
        id: &str,
        side: InstallSide,
        progress: Option<onyx_download::ProgressFn>,
        cancel: &CancelToken,
    ) -> OnyxResult<InstalledVersion> {
        if self.is_installed(id) {
            // Load profile, then verify the install is actually complete.
            let dir = self.paths.versions().join(id);
            let profile = OnyxVersionProfile::load(&dir.join("onyx-profile.json"))
                .ok_or_else(|| OnyxError::NotFound("profile missing".into()))?;
            if self.install_is_complete(id, side, &profile) {
                let client_jar = dir.join(format!("{id}.jar"));
                return Ok(InstalledVersion {
                    id: id.to_string(),
                    version_dir: dir,
                    client_jar: Some(client_jar),
                    asset_index_id: profile.asset_index.as_ref().map(|a| a.id.clone()),
                    java_major: profile.java_major,
                });
            }
            // Incomplete (interrupted install): redo it. Verified files are skipped,
            // so this only fetches what is actually missing.
            tracing::info!(version = %id, "re-running install to complete missing files");
        }
        self.install_version(id, side, progress, cancel).await
    }

    /// Ensure a Fabric loader profile is installed, fetching it from Fabric
    /// Meta when missing. ONYX Native remains the default loader; this path is
    /// only used by instances explicitly created with `loader = fabric`.
    pub async fn ensure_fabric_installed(
        &self,
        mc_version: &str,
        loader_version: &str,
        side: InstallSide,
        progress: Option<onyx_download::ProgressFn>,
        cancel: &CancelToken,
    ) -> OnyxResult<InstalledVersion> {
        let id = crate::fabric::version_id(mc_version, loader_version);
        if self.is_installed(&id) {
            let dir = self.paths.versions().join(&id);
            if let Some(profile) = OnyxVersionProfile::load(&dir.join("onyx-profile.json")) {
                if self.install_is_complete(&id, side, &profile) {
                    return Ok(InstalledVersion {
                        id: id.clone(),
                        version_dir: dir,
                        client_jar: Some(self.paths.versions().join(&id).join(format!("{id}.jar"))),
                        asset_index_id: profile.asset_index.as_ref().map(|a| a.id.clone()),
                        java_major: profile.java_major,
                    });
                }
            }
            tracing::info!(version = %id, "re-running Fabric install to complete missing files");
        }
        let json = crate::fabric::loader_profile(&self.http, mc_version, loader_version).await?;
        self.install_version_json(&id, json, side, progress, cancel).await
    }
}

fn build_profile(id: &str, json: &VersionJson, side: InstallSide) -> OnyxVersionProfile {
    let os = os_name();
    let arch = if cfg!(target_pointer_width = "64") { 64 } else { 32 };
    let mut profile = OnyxVersionProfile::new(id.to_string());
    profile.main_class = json.main_class.clone();
    profile.java_component = json.java_version.as_ref().map(|j| j.component.clone());
    profile.java_major = json.java_version.as_ref().map(|j| j.major_version);
    profile.asset_index = json.asset_index.as_ref().map(|a| crate::profile::AssetIndexRef {
        id: a.id.clone(),
        url: a.url.clone(),
        total_size: a.total_size,
        sha1: a.sha1.clone(),
    });
    if let Some(entry) = json.downloads.get("client") {
        profile.client = Some(ArtifactRef {
            url: entry.url.clone(),
            size: entry.size,
            sha1: entry.sha1.clone(),
            path: format!("{id}/{id}.jar"),
        });
    }
    if let Some(entry) = json.downloads.get("server") {
        profile.server = Some(ArtifactRef {
            url: entry.url.clone(),
            size: entry.size,
            sha1: entry.sha1.clone(),
            path: format!("{id}/{id}-server.jar"),
        });
    }
    for lib in &json.libraries {
        if let Some(entry) = lib.artifact_for(os, arch) {
            if entry.url.is_empty() {
                continue;
            }
            profile.libraries.push(ArtifactRef {
                url: entry.url.clone(),
                size: entry.size,
                sha1: entry.sha1.clone(),
                path: library_relative_path(&lib.name),
            });
        }
        if side == InstallSide::Client {
            if let Some(native) = lib.native_for(os, arch) {
                if !native.url.is_empty() {
                    profile.natives.push(ArtifactRef {
                        url: native.url.clone(),
                        size: native.size,
                        sha1: native.sha1.clone(),
                        path: native_relative_path(&lib.name),
                    });
                }
            }
        }
    }
    if let Some((_, section)) = json.logging.iter().next() {
        if let Some(file) = &section.file {
            profile.logging_config = Some(crate::profile::LoggingRef {
                id: file.id.clone(),
                url: file.url.clone(),
                sha1: file.sha1.clone(),
            });
        }
    }
    profile.game_args = json
        .arguments
        .game
        .iter()
        .flat_map(|a| a.expand(os, arch))
        .collect();
    profile.jvm_args = json
        .arguments
        .jvm
        .iter()
        .flat_map(|a| a.expand(os, arch))
        .collect();
    profile
}

pub fn os_name() -> &'static str {
    if cfg!(target_os = "windows") {
        "windows"
    } else if cfg!(target_os = "macos") {
        "macos"
    } else if cfg!(target_os = "linux") {
        "linux"
    } else {
        "unknown"
    }
}

fn library_relative_path(coordinates: &str) -> String {
    let parts: Vec<&str> = coordinates.split(':').collect();
    if parts.len() >= 3 {
        maven_to_path(coordinates, "")
    } else {
        format!("unresolved/{coordinates}.jar")
    }
}

fn native_relative_path(coordinates: &str) -> String {
    let parts: Vec<&str> = coordinates.split(':').collect();
    if parts.len() >= 3 {
        let (group, artifact, version) = (parts[0], parts[1], parts[2]);
        format!(
            "{}/{artifact}/{version}/{artifact}-{version}-natives-{os}.jar",
            group.replace('.', "/"),
            os = os_name()
        )
    } else {
        format!("unresolved/{coordinates}-natives.jar")
    }
}

async fn extract_natives(jar: &Path, natives_dir: &Path) -> OnyxResult<()> {
    let file = std::fs::File::open(jar)?;
    let mut archive = zip::ZipArchive::new(std::io::BufReader::new(file))?;
    let names: Vec<String> = (0..archive.len())
        .filter_map(|i| archive.by_index(i).ok().map(|f| f.name().to_string()))
        .collect();
    for name in names {
        let is_native = matches!(
            Path::new(&name)
                .extension()
                .and_then(|e| e.to_str())
                .map(|e| e.to_ascii_lowercase())
                .as_deref(),
            Some("dll") | Some("so") | Some("dylib")
        );
        if !is_native {
            continue;
        }
        let mut zf = archive.by_name(&name)?;
        let out_name = std::path::Path::new(&name)
            .file_name()
            .map(|n| n.to_string_lossy().into_owned())
            .unwrap_or_else(|| name.clone());
        let out = natives_dir.join(out_name);
        let mut buffer = Vec::new();
        std::io::Read::read_to_end(&mut zf, &mut buffer)?;
        let _ = onyx_core::util::atomic_write(&out, &buffer);
    }
    Ok(())
}

/// Extract natives from a jar synchronously (used by the CLI/tests).
pub fn extract_natives_sync(jar: &Path, natives_dir: &Path) -> OnyxResult<()> {
    futures_block_on(extract_natives(jar, natives_dir))
}

fn futures_block_on<F: std::future::Future>(fut: F) -> F::Output {
    let rt = tokio::runtime::Builder::new_current_thread()
        .enable_all()
        .build()
        .expect("runtime");
    rt.block_on(fut)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn relative_paths() {
        assert_eq!(
            library_relative_path("com.google.code.gson:gson:2.10.1"),
            "com/google/code/gson/gson/2.10.1/gson-2.10.1.jar"
        );
        assert_eq!(
            native_relative_path("org.lwjgl:lwjgl:3.3.3"),
            format!("org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3-natives-{}.jar", os_name())
        );
    }

    #[test]
    fn native_extraction() {
        // Build a jar containing a fake .dll and extract it.
        let dir = std::env::temp_dir().join(format!("onyx-nat-{}", uuid::Uuid::new_v4()));
        std::fs::create_dir_all(&dir).unwrap();
        let jar_path = dir.join("natives.jar");
        {
            let file = std::fs::File::create(&jar_path).unwrap();
            let mut zip = zip::ZipWriter::new(file);
            let options = zip::write::SimpleFileOptions::default();
            zip.start_file("bin/onyx-test.dll", options).unwrap();
            std::io::Write::write_all(&mut zip, b"NATIVE_BYTES").unwrap();
            zip.finish().unwrap();
        }
        let out = dir.join("natives-out");
        std::fs::create_dir_all(&out).unwrap();
        extract_natives_sync(&jar_path, &out).unwrap();
        let extracted = out.join("onyx-test.dll");
        assert_eq!(std::fs::read(&extracted).unwrap(), b"NATIVE_BYTES");
        let _ = std::fs::remove_dir_all(&dir);
    }
}
