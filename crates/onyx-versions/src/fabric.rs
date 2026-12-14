//! Fabric Meta client — optional secondary loader support.
//!
//! ONYX Native stays the default. Fabric is offered to users who need the
//! Fabric ecosystem: loader profiles are fetched from Fabric Meta and installed
//! through the exact same verified pipeline as vanilla (inheritance merge plus
//! SHA-1 checks on every library).

use onyx_core::{OnyxError, OnyxResult};
use onyx_http::HttpClient;
use serde::Deserialize;

use crate::version::VersionJson;

pub const FABRIC_META: &str = "https://meta.fabricmc.net";

#[derive(Debug, Deserialize)]
struct LoaderEntry {
    loader: LoaderInfo,
}

#[derive(Debug, Deserialize)]
struct LoaderInfo {
    version: String,
    #[serde(default)]
    stable: bool,
}

/// Effective version id of a Fabric loader profile (same id Fabric Meta uses).
pub fn version_id(mc_version: &str, loader_version: &str) -> String {
    format!("fabric-loader-{loader_version}-{mc_version}")
}

/// Loader builds published for `mc_version`, newest first (`(version, stable)`).
pub async fn loader_versions(
    http: &HttpClient,
    mc_version: &str,
) -> OnyxResult<Vec<(String, bool)>> {
    let url = format!("{FABRIC_META}/v2/versions/loader/{mc_version}");
    let entries: Vec<LoaderEntry> = http.get_json(&url).await?;
    Ok(entries
        .into_iter()
        .map(|e| (e.loader.version, e.loader.stable))
        .collect())
}

/// Newest stable loader for `mc_version`; falls back to the newest build when
/// Fabric publishes no stable build for that game version.
pub async fn latest_stable_loader(http: &HttpClient, mc_version: &str) -> OnyxResult<String> {
    let versions = loader_versions(http, mc_version).await?;
    versions
        .iter()
        .find(|(_, stable)| *stable)
        .map(|(v, _)| v.clone())
        .or_else(|| versions.first().map(|(v, _)| v.clone()))
        .ok_or_else(|| {
            OnyxError::NotFound(format!(
                "Fabric loader غير متاح لـ Minecraft {mc_version}"
            ))
        })
}

/// The loader profile JSON (`inheritsFrom` points at the vanilla version).
pub async fn loader_profile(
    http: &HttpClient,
    mc_version: &str,
    loader_version: &str,
) -> OnyxResult<VersionJson> {
    let url = format!(
        "{FABRIC_META}/v2/versions/loader/{mc_version}/{loader_version}/profile/json"
    );
    http.get_json(&url).await
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ids_match_fabric_meta_format() {
        assert_eq!(
            version_id("1.21.4", "0.20.1"),
            "fabric-loader-0.20.1-1.21.4"
        );
    }
}
