//! Official Minecraft version manifest (piston-meta v2) with disk caching.

use std::path::PathBuf;
use std::time::{Duration, SystemTime};

use onyx_core::{OnyxError, OnyxResult};
use serde::{Deserialize, Serialize};

pub const MANIFEST_URL: &str = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json";
/// How long a cached manifest stays valid.
pub const MANIFEST_TTL: Duration = Duration::from_secs(600);

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct VersionManifestV2 {
    pub latest: LatestVersions,
    pub versions: Vec<ManifestVersion>,
}

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct LatestVersions {
    pub release: String,
    pub snapshot: String,
}

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct ManifestVersion {
    pub id: String,
    #[serde(rename = "type")]
    pub version_type: String,
    pub url: String,
    pub time: String,
    #[serde(rename = "releaseTime")]
    pub release_time: String,
    pub sha1: Option<String>,
    #[serde(rename = "complianceLevel")]
    pub compliance_level: Option<i32>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, serde::Serialize)]
#[serde(rename_all = "lowercase")]
pub enum VersionType {
    Release,
    Snapshot,
    OldBeta,
    OldAlpha,
    Unknown,
}

impl VersionType {
    pub fn parse(s: &str) -> Self {
        match s {
            "release" => Self::Release,
            "snapshot" => Self::Snapshot,
            "old_beta" => Self::OldBeta,
            "old_alpha" => Self::OldAlpha,
            _ => Self::Unknown,
        }
    }
    pub fn as_str(self) -> &'static str {
        match self {
            Self::Release => "release",
            Self::Snapshot => "snapshot",
            Self::OldBeta => "old_beta",
            Self::OldAlpha => "old_alpha",
            Self::Unknown => "unknown",
        }
    }
}

/// Manifest fetcher with on-disk cache (TTL) so the launcher stays light on network use.
pub struct ManifestService {
    http: onyx_http::HttpClient,
    cache_path: PathBuf,
}

impl ManifestService {
    pub fn new(http: onyx_http::HttpClient, cache_dir: &std::path::Path) -> Self {
        Self { http, cache_path: cache_dir.join("version_manifest_v2.json") }
    }

    /// Fetch the manifest (cached). `force_refresh` bypasses the TTL.
    pub async fn fetch(&self, force_refresh: bool) -> OnyxResult<VersionManifestV2> {
        if !force_refresh && self.cached_is_fresh() {
            if let Ok(bytes) = tokio::fs::read(&self.cache_path).await {
                if let Ok(manifest) = serde_json::from_slice::<VersionManifestV2>(&bytes) {
                    return Ok(manifest);
                }
            }
        }
        let manifest: VersionManifestV2 = self.http.get_json(MANIFEST_URL).await?;
        if let Some(parent) = self.cache_path.parent() {
            let _ = tokio::fs::create_dir_all(parent).await;
        }
        let _ = onyx_core::util::atomic_write(
            &self.cache_path,
            &serde_json::to_vec_pretty(&manifest).unwrap_or_default(),
        );
        Ok(manifest)
    }

    /// A specific version entry by id.
    pub async fn version_entry(&self, id: &str) -> OnyxResult<ManifestVersion> {
        let manifest = self.fetch(false).await?;
        manifest
            .versions
            .iter()
            .find(|v| v.id == id)
            .cloned()
            .ok_or_else(|| OnyxError::NotFound(format!("version {id} not in official manifest")))
    }

    /// Raw version JSON url for `id`.
    pub async fn version_json_url(&self, id: &str) -> OnyxResult<(String, Option<String>)> {
        let entry = self.version_entry(id).await?;
        Ok((entry.url, entry.sha1))
    }

    fn cached_is_fresh(&self) -> bool {
        match std::fs::metadata(&self.cache_path) {
            Ok(meta) => meta
                .modified()
                .map(|t| SystemTime::now().duration_since(t).unwrap_or_default() < MANIFEST_TTL)
                .unwrap_or(false),
            Err(_) => false,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn manifest_types() {
        let json = r#"{
            "latest": {"release": "1.21.6", "snapshot": "25w47f"},
            "versions": [{"id":"1.21.6","type":"release","url":"https://x","time":"t","releaseTime":"t"}]
        }"#;
        let manifest: VersionManifestV2 = serde_json::from_str(json).unwrap();
        assert_eq!(manifest.latest.release, "1.21.6");
        assert_eq!(manifest.versions[0].id, "1.21.6");
        assert_eq!(VersionType::parse("release"), VersionType::Release);
        assert_eq!(VersionType::parse("old_alpha"), VersionType::OldAlpha);
    }
}
