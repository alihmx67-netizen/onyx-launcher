//! ONYX version profile — per-version normalized settings file saved on disk so
//! the launcher never re-derives parameters for a version it already prepared.

use serde::{Deserialize, Serialize};

/// Normalized, per-version profile ONYX stores under `versions/<id>/onyx-profile.json`.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct OnyxVersionProfile {
    pub game_version: String,
    /// Mojang component (java-runtime-gamma etc.) and required major version.
    pub java_component: Option<String>,
    pub java_major: Option<u32>,
    pub asset_index: Option<AssetIndexRef>,
    pub client: Option<ArtifactRef>,
    pub server: Option<ArtifactRef>,
    pub libraries: Vec<ArtifactRef>,
    pub natives: Vec<ArtifactRef>,
    pub logging_config: Option<LoggingRef>,
    pub game_args: Vec<String>,
    pub jvm_args: Vec<String>,
    pub main_class: String,
    /// Loaders ONYX can attach to this version.
    pub supported_loaders: Vec<String>,
    pub generated_at: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ArtifactRef {
    pub url: String,
    #[serde(default)]
    pub size: u64,
    #[serde(default)]
    pub sha1: Option<String>,
    /// Maven-style relative path used inside the shared libraries dir.
    pub path: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AssetIndexRef {
    pub id: String,
    pub url: String,
    #[serde(default)]
    pub total_size: u64,
    #[serde(default)]
    pub sha1: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LoggingRef {
    pub id: String,
    pub url: String,
    #[serde(default)]
    pub sha1: Option<String>,
}

impl OnyxVersionProfile {
    pub fn new(game_version: String) -> Self {
        Self {
            game_version,
            java_component: None,
            java_major: None,
            asset_index: None,
            client: None,
            server: None,
            libraries: Vec::new(),
            natives: Vec::new(),
            logging_config: None,
            game_args: Vec::new(),
            jvm_args: Vec::new(),
            main_class: String::new(),
            supported_loaders: vec!["vanilla".into(), "onyx".into()],
            generated_at: onyx_core::util::now_iso(),
        }
    }

    /// Load a profile from disk.
    pub fn load(path: &std::path::Path) -> Option<Self> {
        onyx_core::util::read_json(path)
    }

    /// Persist to disk.
    pub fn save(&self, path: &std::path::Path) -> std::io::Result<()> {
        onyx_core::util::write_json(path, self)
    }
}

/// Maven coordinates → storage path (e.g. `com/a/b/art/1.0/art-1.0.jar`).
pub fn maven_to_path(coordinates: &str, classifier_suffix: &str) -> String {
    let parts: Vec<&str> = coordinates.split(':').collect();
    let (group, artifact, version) = (
        parts.first().copied().unwrap_or(""),
        parts.get(1).copied().unwrap_or(""),
        parts.get(2).copied().unwrap_or(""),
    );
    let classifier = parts.get(3).copied().unwrap_or_default();
    let file = if classifier.is_empty() && classifier_suffix.is_empty() {
        format!("{artifact}-{version}.jar")
    } else if !classifier.is_empty() {
        format!("{artifact}-{version}-{classifier}.jar")
    } else if !classifier_suffix.is_empty() {
        format!("{artifact}-{version}-{classifier_suffix}.jar")
    } else {
        format!("{artifact}-{version}.jar")
    };
    format!(
        "{}/{artifact}/{version}/{file}",
        group.replace('.', "/")
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn maven_paths() {
        assert_eq!(
            maven_to_path("com.mojang:brigadier:1.2.9", ""),
            "com/mojang/brigadier/1.2.9/brigadier-1.2.9.jar"
        );
        assert_eq!(
            maven_to_path("org.lwjgl:lwjgl:3.3.3", "natives-windows"),
            "org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3-natives-windows.jar"
        );
    }

    #[test]
    fn profile_roundtrip() {
        let mut p = OnyxVersionProfile::new("1.21.6".into());
        p.java_major = Some(21);
        p.main_class = "net.minecraft.client.main.Main".into();
        let dir = std::env::temp_dir().join(format!("onyx-prof-{}", uuid::Uuid::new_v4()));
        std::fs::create_dir_all(&dir).unwrap();
        let path = dir.join("onyx-profile.json");
        p.save(&path).unwrap();
        let loaded = OnyxVersionProfile::load(&path).unwrap();
        assert_eq!(loaded.game_version, "1.21.6");
        assert_eq!(loaded.java_major, Some(21));
        let _ = std::fs::remove_dir_all(&dir);
    }
}
