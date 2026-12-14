//! Mod metadata: `onyx.mod.json` (native) + read-only recognition of other loaders.

use std::path::Path;

use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "lowercase")]
pub enum ModEnvironment {
    Client,
    Server,
    Both,
}

impl ModEnvironment {
    pub fn parse(s: &str) -> Self {
        match s.to_ascii_lowercase().as_str() {
            "client" => Self::Client,
            "server" => Self::Server,
            _ => Self::Both,
        }
    }
    pub fn as_str(self) -> &'static str {
        match self {
            Self::Client => "client",
            Self::Server => "server",
            Self::Both => "both",
        }
    }
}

impl Default for ModEnvironment {
    fn default() -> Self {
        Self::Both
    }
}

impl<'de> Deserialize<'de> for ModEnvironment {
    fn deserialize<D>(deserializer: D) -> Result<Self, D::Error>
    where
        D: serde::Deserializer<'de>,
    {
        let s = String::deserialize(deserializer)?;
        Ok(Self::parse(&s))
    }
}

/// Native ONYX mod metadata (spec: docs/ONYX-MOD-FORMAT.md).
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct OnyxModJson {
    pub id: String,
    pub name: String,
    pub version: String,
    #[serde(default)]
    pub description: String,
    #[serde(default)]
    pub authors: Vec<String>,
    #[serde(default)]
    pub website: Option<String>,
    #[serde(default)]
    pub minecraft_versions: serde_json::Value,
    #[serde(default)]
    pub loader_version: serde_json::Value,
    #[serde(default)]
    pub dependencies: OnyxDependencies,
    #[serde(default, rename = "environment")]
    pub environment: ModEnvironment,
    #[serde(default)]
    pub entrypoints: std::collections::BTreeMap<String, Vec<String>>,
    #[serde(default)]
    pub events: std::collections::BTreeMap<String, serde_json::Value>,
    #[serde(default)]
    pub transformations: serde_json::Value,
    #[serde(default)]
    pub permissions: Vec<String>,
    #[serde(default)]
    pub license: Option<String>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct OnyxDependencies {
    #[serde(default)]
    pub required: Vec<OnyxDependency>,
    #[serde(default)]
    pub optional: Vec<OnyxDependency>,
    #[serde(default)]
    pub incompatible: Vec<OnyxDependency>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct OnyxDependency {
    pub id: String,
    #[serde(default)]
    pub version: Option<String>,
}

/// Loader-agnostic mod metadata snapshot shown in the UI.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ModMetadata {
    pub mod_id: String,
    pub name: String,
    pub version: String,
    pub description: String,
    pub authors: Vec<String>,
    pub environment: ModEnvironment,
    pub loader: String, // onyx | fabric | quilt | forge | neoforge | unknown
    pub file_name: String,
    pub file_size: u64,
    pub dependencies_required: Vec<String>,
    pub conflicts: Vec<String>,
    pub valid: bool,
    pub validation_errors: Vec<String>,
}

/// Read metadata from a jar file (ONYX native first, then Fabric/Quilt for recognition).
pub fn read_metadata(jar_path: &Path) -> ModMetadata {
    let file_name = jar_path
        .file_name()
        .map(|n| n.to_string_lossy().into_owned())
        .unwrap_or_default();
    let file_size = std::fs::metadata(jar_path).map(|m| m.len()).unwrap_or(0);
    let fallback = ModMetadata {
        mod_id: file_name.trim_end_matches(".jar").to_string(),
        name: file_name.clone(),
        version: "unknown".into(),
        description: String::new(),
        authors: Vec::new(),
        environment: ModEnvironment::Both,
        loader: "unknown".into(),
        file_name: file_name.clone(),
        file_size,
        dependencies_required: Vec::new(),
        conflicts: Vec::new(),
        valid: false,
        validation_errors: vec!["no metadata file found".into()],
    };
    let file = match std::fs::File::open(jar_path) {
        Ok(f) => f,
        Err(e) => {
            return ModMetadata {
                validation_errors: vec![format!("cannot open jar: {e}")],
                ..fallback
            }
        }
    };
    let mut archive = match zip::ZipArchive::new(std::io::BufReader::new(file)) {
        Ok(a) => a,
        Err(e) => {
            return ModMetadata {
                validation_errors: vec![format!("corrupt jar: {e}")],
                ..fallback
            }
        }
    };

    // ONYX native
    if let Ok(mut entry) = archive.by_name("onyx.mod.json") {
        let mut bytes = Vec::new();
        use std::io::Read;
        let _ = entry.read_to_end(&mut bytes);
        return match serde_json::from_slice::<OnyxModJson>(&bytes) {
            Ok(json) => {
                let errors = validate_onyx(&json);
                ModMetadata {
                    mod_id: json.id,
                    name: json.name,
                    version: json.version,
                    description: json.description,
                    authors: json.authors,
                    environment: json.environment,
                    loader: "onyx".into(),
                    file_name,
                    file_size,
                    dependencies_required: json
                        .dependencies
                        .required
                        .iter()
                        .map(|d| d.id.clone())
                        .collect(),
                    conflicts: json.dependencies.incompatible.iter().map(|d| d.id.clone()).collect(),
                    valid: errors.is_empty(),
                    validation_errors: errors,
                }
            }
            Err(e) => ModMetadata {
                validation_errors: vec![format!("invalid onyx.mod.json: {e}")],
                ..fallback
            },
        };
    }

    // Fabric/Quilt (recognition only — these run under their official loaders).
    for (name, loader) in [("fabric.mod.json", "fabric"), ("quilt.mod.json", "quilt")] {
        if let Ok(mut entry) = archive.by_name(name) {
            let mut bytes = Vec::new();
            use std::io::Read;
            let _ = entry.read_to_end(&mut bytes);
            if let Ok(value) = serde_json::from_slice::<serde_json::Value>(&bytes) {
                let id = value
                    .get("id")
                    .and_then(|v| v.as_str())
                    .or_else(|| value.pointer("/quilt_loader/id").and_then(|v| v.as_str()))
                    .unwrap_or("unknown")
                    .to_string();
                let name_field = value
                    .get("name")
                    .and_then(|v| v.as_str())
                    .or_else(|| value.pointer("/quilt_loader/name").and_then(|v| v.as_str()))
                    .unwrap_or(&id)
                    .to_string();
                let version = value
                    .get("version")
                    .and_then(|v| v.as_str())
                    .or_else(|| value.pointer("/quilt_loader/version").and_then(|v| v.as_str()))
                    .unwrap_or("unknown")
                    .to_string();
                let deps = value
                    .get("depends")
                    .and_then(|v| v.as_object())
                    .map(|m| m.keys().cloned().collect())
                    .unwrap_or_default();
                return ModMetadata {
                    mod_id: id,
                    name: name_field,
                    version,
                    description: value
                        .get("description")
                        .and_then(|v| v.as_str())
                        .unwrap_or("")
                        .to_string(),
                    authors: Vec::new(),
                    environment: ModEnvironment::Both,
                    loader: loader.into(),
                    file_name,
                    file_size,
                    dependencies_required: deps,
                    conflicts: Vec::new(),
                    valid: true,
                    validation_errors: Vec::new(),
                };
            }
        }
    }

    fallback
}

/// Validation rules for native onyx.mod.json (mirrors the Java loader validator).
pub fn validate_onyx(json: &OnyxModJson) -> Vec<String> {
    let mut errors = Vec::new();
    if json.id.trim().is_empty() {
        errors.push("id is required".into());
    } else if json.id.len() > 64
        || !json.id.chars().next().map(|c| c.is_ascii_lowercase()).unwrap_or(false)
        || !json
            .id
            .chars()
            .all(|c| c.is_ascii_lowercase() || c.is_ascii_digit() || c == '_' || c == '-')
    {
        errors.push(format!("invalid id '{}': lowercase [a-z][a-z0-9_-] up to 64 chars", json.id));
    }
    if json.name.trim().is_empty() {
        errors.push("name is required".into());
    }
    if json.version.trim().is_empty() {
        errors.push("version is required".into());
    }
    for dep in &json.dependencies.required {
        if dep.id.trim().is_empty() {
            errors.push("required dependency with empty id".into());
        }
    }
    errors
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn validates_native_metadata() {
        let good: OnyxModJson = serde_json::from_str(
            r#"{
                "id": "onyx_first_mod",
                "name": "First ONYX Mod",
                "version": "1.0.0",
                "environment": "client",
                "entrypoints": {"main": ["com.example.Main"]}
            }"#,
        )
        .unwrap();
        assert!(validate_onyx(&good).is_empty());

        let bad: OnyxModJson = serde_json::from_str(
            r#"{
                "id": "Bad ID!",
                "name": "  ",
                "version": ""
            }"#,
        )
        .unwrap();
        let errors = validate_onyx(&bad);
        assert!(errors.len() >= 3, "id/name/version must all be validated: {errors:?}");
    }

    #[test]
    fn metadata_from_built_jar() {
        // Build a jar with onyx.mod.json inside.
        let dir = std::env::temp_dir().join(format!("onyx-mt-{}", uuid::Uuid::new_v4()));
        std::fs::create_dir_all(&dir).unwrap();
        let jar = dir.join("test.jar");
        {
            let file = std::fs::File::create(&jar).unwrap();
            let mut zip = zip::ZipWriter::new(file);
            zip.start_file("onyx.mod.json", zip::write::SimpleFileOptions::default()).unwrap();
            std::io::Write::write_all(&mut zip, br#"{"id":"test_mod","name":"Test Mod","version":"0.1","environment":"both"}"#).unwrap();
            zip.finish().unwrap();
        }
        let meta = read_metadata(&jar);
        assert!(meta.valid);
        assert_eq!(meta.mod_id, "test_mod");
        assert_eq!(meta.loader, "onyx");
        assert!(matches!(meta.environment, ModEnvironment::Both));
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn fabric_recognition() {
        let dir = std::env::temp_dir().join(format!("onyx-mt-{}", uuid::Uuid::new_v4()));
        std::fs::create_dir_all(&dir).unwrap();
        let jar = dir.join("fabric-ish.jar");
        {
            let file = std::fs::File::create(&jar).unwrap();
            let mut zip = zip::ZipWriter::new(file);
            zip.start_file("fabric.mod.json", zip::write::SimpleFileOptions::default()).unwrap();
            std::io::Write::write_all(
                &mut zip,
                br#"{"id":"fabricmod","name":"Fabric Mod","version":"1.2.3","depends":{"fabricloader":">=0.16"}}"#,
            )
            .unwrap();
            zip.finish().unwrap();
        }
        let meta = read_metadata(&jar);
        assert_eq!(meta.loader, "fabric");
        assert_eq!(meta.version, "1.2.3");
        assert!(meta.dependencies_required.contains(&"fabricloader".to_string()));
        let _ = std::fs::remove_dir_all(&dir);
    }
}
