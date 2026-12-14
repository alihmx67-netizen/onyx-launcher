//! `.mrpack` modpack installation — official Modrinth pack format, safe paths.

use std::path::{Path, PathBuf};

use onyx_core::{OnyxError, OnyxResult};
use serde::{Deserialize, Serialize};

/// Modrinth modpack index (`modrinth.index.json` inside .mrpack).
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MrpackIndex {
    #[serde(default = "default_format")]
    pub format_version: u32,
    pub game: String,
    #[serde(default)]
    pub version_id: String,
    #[serde(default)]
    pub name: String,
    #[serde(default)]
    pub summary: String,
    pub files: Vec<MrpackFile>,
    #[serde(default)]
    pub dependencies: std::collections::BTreeMap<String, String>,
}

fn default_format() -> u32 {
    1
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MrpackFile {
    pub path: String,
    pub hashes: MrpackHashes,
    pub env: MrpackEnv,
    pub downloads: Vec<String>,
    #[serde(rename = "fileSize")]
    pub file_size: u64,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MrpackHashes {
    pub sha1: String,
    #[serde(default)]
    pub sha512: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct MrpackEnv {
    pub client: String,  // required | optional | unsupported
    pub server: String,
}

/// A planned file to fetch into the instance.
#[derive(Debug, Clone)]
pub struct PackJob {
    pub url: String,
    pub dest: PathBuf,
    pub sha1: String,
    pub sha512: Option<String>,
    pub size: u64,
}

/// Parse the index from an .mrpack zip.
pub fn parse_index(zip_path: &Path) -> OnyxResult<MrpackIndex> {
    let file = std::fs::File::open(zip_path)?;
    let mut archive = zip::ZipArchive::new(std::io::BufReader::new(file))?;
    let mut bytes = Vec::new();
    {
        let mut entry = archive
            .by_name("modrinth.index.json")
            .map_err(|_| OnyxError::InvalidData("not a Modrinth modpack (modrinth.index.json missing)".into()))?;
        std::io::Read::read_to_end(&mut entry, &mut bytes)?;
    }
    let index: MrpackIndex = serde_json::from_slice(&bytes)?;
    validate(&index)?;
    Ok(index)
}

/// Reject unsupported/unsafe packs before touching disk.
pub fn validate(index: &MrpackIndex) -> OnyxResult<()> {
    if index.game != "minecraft" {
        return Err(OnyxError::UnsupportedVersion(format!(
            "modpack targets unknown game '{}'",
            index.game
        )));
    }
    for file in &index.files {
        validate_pack_path(&file.path)?;
        if file.downloads.is_empty() {
            return Err(OnyxError::InvalidData(format!(
                "pack file '{}' has no download source",
                file.path
            )));
        }
    }
    Ok(())
}

/// Paths must stay inside the instance (no traversal, no absolute, no UNC).
fn validate_pack_path(path: &str) -> OnyxResult<()> {
    if path.starts_with('/') || path.starts_with('\\') {
        return Err(OnyxError::InvalidData(format!("absolute path in pack: {path}")));
    }
    if path.contains("..") {
        return Err(OnyxError::InvalidData(format!("path traversal in pack: {path}")));
    }
    if path.contains(':') || path.contains("\\\\") {
        return Err(OnyxError::InvalidData(format!("unsafe path in pack: {path}")));
    }
    Ok(())
}

/// Build download jobs mapped onto the instance layout (mods/resourcepacks/shaderpacks/config…).
pub fn build_jobs(index: &MrpackIndex, instance_dir: &Path, env: &str) -> OnyxResult<Vec<PackJob>> {
    let mut jobs = Vec::new();
    for file in &index.files {
        // Env filtering: skip files marked unsupported for this side.
        let side = if env == "server" { &file.env.server } else { &file.env.client };
        if side == "unsupported" {
            continue;
        }
        let first_url = file
            .downloads
            .first()
            .ok_or_else(|| OnyxError::InvalidData(format!("no download for {}", file.path)))?;
        jobs.push(PackJob {
            url: first_url.clone(),
            dest: instance_dir.join(&file.path),
            sha1: file.hashes.sha1.clone(),
            sha512: file.hashes.sha512.clone(),
            size: file.file_size,
        });
    }
    Ok(jobs)
}

#[cfg(test)]
mod tests {
    use super::*;

    const SAMPLE: &str = r#"{
        "formatVersion": 1,
        "game": "minecraft",
        "versionId": "1.0",
        "name": "Test Pack",
        "summary": "pack",
        "files": [
            {
                "path": "mods/sodium.jar",
                "hashes": {"sha1": "abc"},
                "env": {"client": "required", "server": "unsupported"},
                "downloads": ["https://cdn.modrinth.com/sodium.jar"],
                "fileSize": 100
            },
            {
                "path": "../../evil.jar",
                "hashes": {"sha1": "x"},
                "env": {"client": "required", "server": "required"},
                "downloads": ["https://x/evil.jar"],
                "fileSize": 1
            }
        ],
        "dependencies": {"minecraft": "1.21.6"}
    }"#;

    #[test]
    fn path_traversal_rejected() {
        let index: MrpackIndex = serde_json::from_str(SAMPLE).unwrap();
        let err = validate(&index);
        assert!(err.is_err(), "traversal pack must be rejected");
        // And the good file alone validates fine.
        let mut safe = index.clone();
        safe.files.retain(|f| !f.path.contains(".."));
        assert!(validate(&safe).is_ok());
    }

    #[test]
    fn env_filtering() {
        let index: MrpackIndex = serde_json::from_str(SAMPLE).unwrap();
        let mut safe = index.clone();
        safe.files.retain(|f| !f.path.contains(".."));
        let instance = std::env::temp_dir().join("onyx-pack-test");
        let jobs = build_jobs(&safe, &instance, "client").unwrap();
        assert_eq!(jobs.len(), 1);
        assert!(jobs[0].dest.ends_with("mods/sodium.jar"));
        let server_jobs = build_jobs(&safe, &instance, "server").unwrap();
        assert!(server_jobs.is_empty(), "client-only mods are skipped for server env");
    }

    #[test]
    fn absolute_paths_rejected() {
        let mut index: MrpackIndex = serde_json::from_str(SAMPLE).unwrap();
        index.files.clear();
        index.files.push(MrpackFile {
            path: "C:/Windows/evil.jar".into(),
            hashes: MrpackHashes { sha1: "a".into(), sha512: None },
            env: MrpackEnv { client: "required".into(), server: "required".into() },
            downloads: vec!["https://x".into()],
            file_size: 1,
        });
        assert!(validate(&index).is_err());
    }
}
