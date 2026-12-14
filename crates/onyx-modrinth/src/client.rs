//! Modrinth API v2 client: search, project details, versions, files with SHA verification.

use std::path::{Path, PathBuf};

use onyx_core::OnyxResult;
use onyx_http::HttpClient;
use serde::{Deserialize, Serialize};

pub const API: &str = "https://api.modrinth.com/v2";

/// Search hit.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SearchHit {
    pub slug: String,
    pub title: String,
    pub description: String,
    pub downloads: u64,
    pub project_id: String,
    pub author: Option<String>,
    pub icon_url: Option<String>,
    pub categories: Vec<String>,
    pub follows: u64,
    pub date_modified: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SearchResponse {
    pub hits: Vec<SearchHit>,
    #[serde(default)]
    pub total_hits: u64,
}

/// A downloadable version of a project.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ProjectVersion {
    pub id: String,
    pub name: String,
    pub version_number: String,
    pub game_versions: Vec<String>,
    pub loaders: Vec<String>,
    pub version_type: String,
    pub date_published: String,
    pub dependencies: Vec<VersionDependency>,
    pub files: Vec<VersionFile>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct VersionFile {
    pub url: String,
    pub filename: String,
    pub primary: bool,
    pub size: u64,
    pub hashes: std::collections::BTreeMap<String, String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct VersionDependency {
    pub project_id: Option<String>,
    pub version_id: Option<String>,
    pub dependency_type: String, // required | optional | incompatible | embedded
}

/// Faceted search: loaders / game versions / categories.
#[derive(Debug, Clone, Default)]
pub struct SearchQuery {
    pub text: String,
    pub loaders: Vec<String>,
    pub game_versions: Vec<String>,
    pub categories: Vec<String>,
    pub project_type: String, // mod | modpack | resourcepack | shader
    pub limit: u32,
    pub offset: u32,
}

impl SearchQuery {
    fn facets(&self) -> String {
        let mut groups: Vec<String> = Vec::new();
        if !self.loaders.is_empty() {
            groups.push(format!(
                "[{}]",
                self.loaders
                    .iter()
                    .map(|l| format!("\"versions:{}\"", l))
                    .collect::<Vec<_>>()
                    .join(",")
            ));
        }
        if !self.game_versions.is_empty() {
            groups.push(format!(
                "[{}]",
                self.game_versions
                    .iter()
                    .map(|v| format!("\"versions:{}\"", v))
                    .collect::<Vec<_>>()
                    .join(",")
            ));
        }
        if !self.categories.is_empty() {
            groups.push(format!(
                "[{}]",
                self.categories
                    .iter()
                    .map(|c| format!("\"categories:{}\"", c))
                    .collect::<Vec<_>>()
                    .join(",")
            ));
        }
        if !self.project_type.is_empty() {
            groups.push(format!("[\"project_type:{}\"]", self.project_type));
        }
        if groups.is_empty() {
            "[]".into()
        } else {
            format!("[{}]", groups.join(","))
        }
    }
}

/// Modrinth client. User-Agent is required by Modrinth's terms — we send a proper one.
pub struct ModrinthClient {
    http: HttpClient,
    cache_dir: PathBuf,
}

impl ModrinthClient {
    pub fn new(http: HttpClient, cache_dir: PathBuf) -> Self {
        // Modrinth requests a sensible UA and rate limiting.
        http.rate_limiter().set_limit(
            "api.modrinth.com",
            std::time::Duration::from_millis(300),
        );
        Self { http, cache_dir }
    }

    /// Search projects.
    pub async fn search(&self, query: &SearchQuery) -> OnyxResult<SearchResponse> {
        let mut url = format!(
            "{API}/search?query={}&limit={}&offset={}&facets={}",
            urlencoded(&query.text),
            query.limit.max(1),
            query.offset,
            urlencoded(&query.facets())
        );
        let _ = &mut url;
        let cache_path = self.cache_file(&format!("search-{:x}", fnv(&url)));
        if let Some(cached) = self.read_cache::<SearchResponse>(&cache_path) {
            return Ok(cached);
        }
        let resp: SearchResponse = self.http.get_json(&url).await?;
        self.write_cache(&cache_path, &resp)?;
        Ok(resp)
    }

    /// Project by slug or id.
    pub async fn project(&self, slug_or_id: &str) -> OnyxResult<serde_json::Value> {
        self.http
            .get_json(&format!("{API}/project/{slug_or_id}"))
            .await
    }

    /// A single version by its id.
    pub async fn version_by_id(&self, version_id: &str) -> OnyxResult<ProjectVersion> {
        self.http
            .get_json(&format!("{API}/version/{version_id}"))
            .await
    }

    /// Versions compatible with a game version + loader.
    pub async fn versions(
        &self,
        project: &str,
        game_version: Option<&str>,
        loader: Option<&str>,
    ) -> OnyxResult<Vec<ProjectVersion>> {
        let mut url = format!("{API}/project/{project}/version");
        let mut params: Vec<String> = Vec::new();
        if let Some(gv) = game_version {
            params.push(format!("game_versions=[\"{gv}\"]"));
        }
        if let Some(ld) = loader {
            params.push(format!("loaders=[\"{ld}\"]"));
        }
        if !params.is_empty() {
            url.push('?');
            url.push_str(&params.join("&"));
        }
        let versions: Vec<ProjectVersion> = self.http.get_json(&url).await?;
        Ok(versions)
    }

    /// Pick the newest compatible version file (primary file first).
    pub fn primary_file<'a>(&self, version: &'a ProjectVersion) -> Option<&'a VersionFile> {
        version
            .files
            .iter()
            .find(|f| f.primary)
            .or_else(|| version.files.first())
    }

    /// Choose the version compatible with the given game version & loader, from newest.
    pub fn compatible_version<'a>(
        versions: &'a [ProjectVersion],
        game_version: &str,
        loader: &str,
    ) -> Option<&'a ProjectVersion> {
        versions
            .iter()
            .find(|v| {
                v.game_versions.iter().any(|g| g == game_version)
                    && v.loaders.iter().any(|l| l.eq_ignore_ascii_case(loader))
            })
            .or_else(|| {
                // Fall back to game-version-only match (loader-less artifacts exist for
                // resource packs and shaders).
                versions
                    .iter()
                    .find(|v| v.game_versions.iter().any(|g| g == game_version))
            })
    }

    /// Resolve required dependencies (one level, recursively optional depth).
    pub fn resolve_dependencies<'a>(
        &'a self,
        version: &'a ProjectVersion,
        game_version: &'a str,
        loader: &'a str,
        depth: u32,
    ) -> std::pin::Pin<Box<dyn std::future::Future<Output = OnyxResult<Vec<(ProjectVersion, VersionFile)>>> + Send + 'a>> {
        Box::pin(async move {
            let mut out = Vec::new();
            if depth == 0 {
                return Ok(out);
            }
            for dep in &version.dependencies {
                if dep.dependency_type != "required" {
                    continue;
                }
                let Some(project_id) = dep.project_id.as_deref() else {
                    continue;
                };
                let versions = self.versions(project_id, Some(game_version), Some(loader)).await?;
                if let Some(v) = Self::compatible_version(&versions, game_version, loader) {
                    if let Some(file) = self.primary_file(v).cloned() {
                        let sub = self
                            .resolve_dependencies(v, game_version, loader, depth - 1)
                            .await?;
                        out.push((v.clone(), file));
                        out.extend(sub);
                    }
                }
            }
            Ok(out)
        })
    }

    /// Download a version file into `dest`, verifying sha1 (and sha512 when present).
    pub async fn download_file(
        &self,
        file: &VersionFile,
        dest: &Path,
        engine: &onyx_download::DownloadEngine,
        cancel: &onyx_download::CancelToken,
    ) -> OnyxResult<()> {
        let expected = onyx_download::ExpectedHashes {
            sha1: file.hashes.get("sha1").cloned(),
            sha256: file.hashes.get("sha256").cloned(),
            sha512: file.hashes.get("sha512").cloned(),
            size: Some(file.size),
        };
        engine
            .download(&file.url, dest, &expected, None, cancel)
            .await
    }

    fn cache_file(&self, name: &str) -> PathBuf {
        self.cache_dir.join("modrinth").join(format!("{name}.json"))
    }

    fn read_cache<T: serde::de::DeserializeOwned>(&self, path: &Path) -> Option<T> {
        let meta = std::fs::metadata(path).ok()?;
        let age = meta
            .modified()
            .ok()?
            .elapsed()
            .ok()?;
        if age > std::time::Duration::from_secs(600) {
            return None;
        }
        onyx_core::util::read_json(path)
    }

    fn write_cache<T: Serialize>(&self, path: &Path, value: &T) -> OnyxResult<()> {
        let _ = onyx_core::util::write_json(path, value);
        Ok(())
    }
}

fn urlencoded(s: &str) -> String {
    let mut out = String::new();
    for byte in s.bytes() {
        match byte {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' | b':' | b',' | b'[' | b']' | b'"' => {
                out.push(byte as char)
            }
            b' ' => out.push_str("%20"),
            _ => out.push_str(&format!("%{:02X}", byte)),
        }
    }
    out
}

fn fnv(s: &str) -> u64 {
    let mut hash: u64 = 0xcbf29ce484222325;
    for b in s.as_bytes() {
        hash ^= *b as u64;
        hash = hash.wrapping_mul(0x100000001b3);
    }
    hash
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample_version(json: &str) -> ProjectVersion {
        serde_json::from_str(json).unwrap()
    }

    #[test]
    fn compatible_version_selection() {
        let versions: Vec<ProjectVersion> = vec![
            sample_version(
                r#"{
                    "id":"v2","name":"Mod v2","version_number":"2.0.0","version_type":"release",
                    "game_versions":["1.21.6"],"loaders":["fabric"],"date_published":"2026-01-02",
                    "dependencies":[],
                    "files":[{"url":"https://x/mod2.jar","filename":"mod2.jar","primary":true,"size":10,
                        "hashes":{"sha1":"aaa"}}]
                }"#,
            ),
            sample_version(
                r#"{
                    "id":"v1","name":"Mod v1","version_number":"1.0.0","version_type":"release",
                    "game_versions":["1.21.4"],"loaders":["fabric"],"date_published":"2025-01-02",
                    "dependencies":[],
                    "files":[{"url":"https://x/mod1.jar","filename":"mod1.jar","primary":true,"size":10,
                        "hashes":{"sha1":"bbb"}}]
                }"#,
            ),
        ];
        let picked = ModrinthClient::compatible_version(&versions, "1.21.6", "fabric");
        assert_eq!(picked.unwrap().id, "v2");
        let none = ModrinthClient::compatible_version(&versions, "1.12.2", "fabric");
        assert!(none.is_none());
    }

    #[test]
    fn dependency_type_filtering() {
        let version = sample_version(
            r#"{
                "id":"v","name":"V","version_number":"1","version_type":"release",
                "game_versions":["1.21.6"],"loaders":["fabric"],"date_published":"2026",
                "dependencies":[
                    {"project_id":"req-id","version_id":null,"dependency_type":"required"},
                    {"project_id":"opt-id","version_id":null,"dependency_type":"optional"},
                    {"project_id":"incomp-id","version_id":null,"dependency_type":"incompatible"}
                ],
                "files":[]
            }"#,
        );
        let required: Vec<_> = version
            .dependencies
            .iter()
            .filter(|d| d.dependency_type == "required")
            .collect();
        assert_eq!(required.len(), 1);
        assert_eq!(required[0].project_id.as_deref(), Some("req-id"));
    }

    #[test]
    fn facets_building() {
        let q = SearchQuery {
            text: "sodium".into(),
            loaders: vec!["fabric".into()],
            game_versions: vec!["1.21.6".into()],
            categories: vec!["performance".into()],
            project_type: "mod".into(),
            ..Default::default()
        };
        let facets = q.facets();
        assert!(facets.contains("versions:fabric"));
        assert!(facets.contains("versions:1.21.6"));
        assert!(facets.contains("project_type:mod"));
        let empty = SearchQuery::default();
        assert_eq!(empty.facets(), "[]");
    }
}
