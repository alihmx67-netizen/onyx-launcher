//! Parsing of Mojang version JSON — the single source of truth per game version.
//! Nothing is hardcoded: libraries, assets, java and arguments all come from here.

use serde::{Deserialize, Serialize};
use sha1::Digest as _;
use std::collections::BTreeMap;

#[derive(Debug, Clone, Default, Deserialize, Serialize)]
pub struct VersionJson {
    pub id: String,
    #[serde(rename = "type", default)]
    pub version_type: String,
    #[serde(default, rename = "mainClass")]
    pub main_class: String,
    #[serde(default)]
    pub assets: String,
    #[serde(default, rename = "assetIndex")]
    pub asset_index: Option<AssetIndex>,
    #[serde(default)]
    pub downloads: BTreeMap<String, DownloadEntry>,
    #[serde(default)]
    pub libraries: Vec<Library>,
    #[serde(default)]
    pub logging: BTreeMap<String, LoggingSection>,
    #[serde(default, rename = "javaVersion")]
    pub java_version: Option<JavaVersionSpec>,
    #[serde(default)]
    pub arguments: Arguments,
    /// Pre-1.13 format: a single space-separated argument string.
    #[serde(default, rename = "minecraftArguments")]
    pub minecraft_arguments: Option<String>,
    #[serde(default, rename = "inheritsFrom")]
    pub inherits_from: Option<String>,
    #[serde(rename = "releaseTime", default)]
    pub release_time: String,
    #[serde(default, rename = "minimumLauncherVersion")]
    pub minimum_launcher_version: Option<i32>,
}

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct AssetIndex {
    pub id: String,
    pub url: String,
    #[serde(default)]
    pub total_size: u64,
    #[serde(default)]
    pub sha1: Option<String>,
}

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct DownloadEntry {
    pub url: String,
    #[serde(default)]
    pub size: u64,
    #[serde(default)]
    pub sha1: Option<String>,
}

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct Library {
    pub name: String,
    #[serde(default)]
    pub downloads: LibraryDownloads,
    #[serde(default)]
    pub rules: Vec<Rule>,
    /// Fabric/Quilt loader profiles use a Maven repository base URL plus
    /// top-level sha1/size instead of `downloads.artifact`.
    #[serde(default)]
    pub url: Option<String>,
    #[serde(default)]
    pub sha1: Option<String>,
    #[serde(default)]
    pub size: u64,
}

impl Library {
    /// The artifact this library resolves to for the current OS (or None when skipped by rules).
    pub fn artifact_for(&self, os: &str, arch_bits: u32) -> Option<DownloadEntry> {
        if !rules_match(&self.rules, os, arch_bits) {
            return None;
        }
        if let Some(artifact) = self.downloads.artifact.clone() {
            return Some(artifact);
        }
        // Legacy libraries that ONLY carry native classifiers have no base jar
        // on libraries.minecraft.net — the natives are pulled via native_for().
        if !self.downloads.classifiers.is_empty() {
            return None;
        }
        // Pre-1.19 style: construct from maven coordinates without explicit downloads.
        let (group, art, version, classifier) = split_maven(&self.name);
        let cl = classifier.unwrap_or_default();
        let path = format!(
            "{}/{art}/{version}/{art}-{version}{}.jar",
            group.replace('.', "/"),
            if cl.is_empty() { String::new() } else { format!("-{cl}") }
        );
        // Fabric-style library entry: the repository base URL is on the library
        // itself (e.g. https://maven.fabricmc.net/), not in downloads.artifact.
        if let Some(base) = self.url.as_deref().filter(|u| !u.is_empty()) {
            let base = if base.ends_with('/') { base.to_string() } else { format!("{base}/") };
            return Some(DownloadEntry {
                url: format!("{base}{path}"),
                size: self.size,
                sha1: self.sha1.clone(),
            });
        }
        Some(DownloadEntry {
            url: format!("https://libraries.minecraft.net/{path}"),
            size: 0,
            sha1: None,
        })
    }

    /// Native classifier entry (e.g. lwjgl natives) for the current OS.
    pub fn native_for(&self, os: &str, arch_bits: u32) -> Option<DownloadEntry> {
        if !rules_match(&self.rules, os, arch_bits) {
            return None;
        }
        let (group, art, version, _) = split_maven(&self.name);
        let natives_os = match os {
            "windows" => "natives-windows",
            "linux" => "natives-linux",
            "macos" => "natives-macos",
            _ => return None,
        };
        let cl = self.downloads.classifiers.get(natives_os)?;
        if cl.url.is_empty() {
            // Legacy style: build URL from classifier map key only when explicit URL missing.
            let path = format!(
                "{}/{art}/{version}/{art}-{version}-{natives_os}.jar",
                group.replace('.', "/")
            );
            Some(DownloadEntry { url: format!("https://libraries.minecraft.net/{path}"), size: 0, sha1: None })
        } else {
            Some(cl.clone())
        }
    }
}

#[derive(Debug, Clone, Default, Deserialize, Serialize)]
pub struct LibraryDownloads {
    #[serde(default)]
    pub artifact: Option<DownloadEntry>,
    #[serde(default)]
    pub classifiers: BTreeMap<String, DownloadEntry>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
pub enum RuleAction {
    Allow,
    Disallow,
}

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct Rule {
    #[serde(default)]
    pub action: String,
    #[serde(default)]
    pub os: Option<OsRule>,
}

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct OsRule {
    #[serde(default)]
    pub name: Option<String>,
    #[serde(default)]
    pub arch: Option<String>,
}

/// Evaluate a rules list (empty = allowed). Last matching rule wins, matching Mojang semantics.
pub fn rules_match(rules: &[Rule], os: &str, arch_bits: u32) -> bool {
    if rules.is_empty() {
        return true;
    }
    let mut allow = false;
    for rule in rules {
        let action = if rule.action == "allow" { RuleAction::Allow } else { RuleAction::Disallow };
        let mut applies = true;
        if let Some(os_rule) = &rule.os {
            if let Some(name) = &os_rule.name {
                if !os.eq_ignore_ascii_case(name) {
                    applies = false;
                }
            }
            if let Some(arch) = &os_rule.arch {
                match arch.as_str() {
                    "x86" => applies = applies && arch_bits == 32,
                    "x64" => applies = applies && arch_bits == 64,
                    _ => {}
                }
            }
        }
        if applies {
            allow = action == RuleAction::Allow;
        }
    }
    allow
}

fn split_maven(coord: &str) -> (String, String, String, Option<String>) {
    let parts: Vec<&str> = coord.split(':').collect();
    let group = parts.first().copied().unwrap_or("").to_string();
    let artifact = parts.get(1).copied().unwrap_or("").to_string();
    let version = parts.get(2).copied().unwrap_or("").to_string();
    let classifier = parts.get(3).map(|s| s.to_string());
    (group, artifact, version, classifier)
}

/// Dedupe key for inherited library lists: same Maven module (group:artifact
/// plus classifier) with identical rules. Rules are part of the key so an
/// OS-specific variant is never dropped by accident.
fn library_dedupe_key(lib: &Library) -> String {
    let (group, artifact, _version, classifier) = split_maven(&lib.name);
    let rules = serde_json::to_string(&lib.rules).unwrap_or_default();
    format!(
        "{group}:{artifact}:{}:{rules}",
        classifier.unwrap_or_default()
    )
}

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct LoggingSection {
    pub file: Option<LoggingFile>,
    #[serde(rename = "argument", default)]
    pub argument: String,
}

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct LoggingFile {
    pub id: String,
    pub url: String,
    #[serde(default)]
    pub sha1: Option<String>,
    #[serde(default)]
    pub size: u64,
}

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct JavaVersionSpec {
    pub component: String,
    #[serde(rename = "majorVersion")]
    pub major_version: u32,
}

#[derive(Debug, Clone, Default, Deserialize, Serialize)]
pub struct Arguments {
    #[serde(default)]
    pub game: Vec<ArgumentValue>,
    #[serde(default)]
    pub jvm: Vec<ArgumentValue>,
    /// Pre-1.13 "minecraftArguments" string, kept alongside for templates.
    #[serde(default, rename = "minecraftArguments")]
    pub minecraft_arguments: Option<String>,
}

/// Argument is either a plain string or a conditional object with rules.
#[derive(Debug, Clone, Deserialize, Serialize)]
#[serde(untagged)]
pub enum ArgumentValue {
    Text(String),
    Conditional {
        #[serde(default)]
        rules: Vec<Rule>,
        value: ArgPayload,
    },
}

#[derive(Debug, Clone, Deserialize, Serialize)]
#[serde(untagged)]
pub enum ArgPayload {
    One(String),
    Many(Vec<String>),
}

impl ArgumentValue {
    pub fn expand(&self, os: &str, arch_bits: u32) -> Vec<String> {
        match self {
            ArgumentValue::Text(s) => vec![s.clone()],
            ArgumentValue::Conditional { rules, value } => {
                if rules_match(rules, os, arch_bits) {
                    match value {
                        ArgPayload::One(s) => vec![s.clone()],
                        ArgPayload::Many(v) => v.clone(),
                    }
                } else {
                    vec![]
                }
            }
        }
    }
}

/// Fetch + parse a version JSON by URL (the manifest provides it).
pub async fn fetch_version_json(
    http: &onyx_http::HttpClient,
    url: &str,
    expected_sha1: Option<&str>,
) -> onyx_core::OnyxResult<VersionJson> {
    let bytes = http.get_bytes(url).await?;
    if let Some(expected) = expected_sha1 {
        let mut hasher = sha1::Sha1::new();
        hasher.update(&bytes);
        let actual = hex::encode(hasher.finalize());
        if !actual.eq_ignore_ascii_case(expected) {
            return Err(onyx_core::OnyxError::HashMismatch {
                path: url.to_string(),
                expected: expected.into(),
                actual,
            });
        }
    }
    let json: VersionJson = serde_json::from_slice(&bytes)?;
    Ok(json)
}

/// Merge `inheritsFrom` chains into one effective VersionJson (used by loader profiles).
pub fn resolve_inheritance(base: VersionJson, child: VersionJson) -> VersionJson {
    let mut merged = base.clone();
    merged.id = child.id.clone();
    merged.main_class = if child.main_class.is_empty() { base.main_class.clone() } else { child.main_class.clone() };
    merged.assets = if child.assets.is_empty() { base.assets.clone() } else { child.assets.clone() };
    merged.asset_index = child.asset_index.or(base.asset_index);
    for (k, v) in child.downloads {
        merged.downloads.insert(k, v);
    }
    let mut libs = merged.libraries;
    libs.extend(child.libraries);
    // Loader profiles override the same Maven module from the parent (Fabric
    // ships a newer ASM than vanilla, for example). Keep the LAST copy so the
    // classpath never contains duplicate classes — Fabric's verifier aborts on
    // duplicates. Entries with different rules/classifiers are kept separately.
    let mut kept: std::collections::HashSet<String> = std::collections::HashSet::new();
    let mut deduped: Vec<Library> = Vec::with_capacity(libs.len());
    for lib in libs.into_iter().rev() {
        if kept.insert(library_dedupe_key(&lib)) {
            deduped.push(lib);
        }
    }
    deduped.reverse();
    merged.libraries = deduped;
    if !child.arguments.game.is_empty() {
        merged.arguments.game.extend(child.arguments.game);
    }
    if !child.arguments.jvm.is_empty() {
        merged.arguments.jvm.extend(child.arguments.jvm);
    }
    merged.logging = if child.logging.is_empty() { base.logging } else { child.logging };
    merged.java_version = child.java_version.or(base.java_version);
    merged.inherits_from = None;
    merged
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn rules_os_matching() {
        let rules = serde_json::from_str::<Vec<Rule>>(
            r#"[{"action":"allow","os":{"name":"osx"}},{"action":"allow"},{"action":"disallow","os":{"name":"windows"}}]"#,
        )
        .unwrap();
        assert!(!rules_match(&rules, "windows", 64));
        assert!(rules_match(&rules, "linux", 64));

        let arch_rule = serde_json::from_str::<Vec<Rule>>(
            r#"[{"action":"allow","os":{"arch":"x86"}}]"#,
        )
        .unwrap();
        assert!(rules_match(&arch_rule, "windows", 32));
        assert!(!rules_match(&arch_rule, "windows", 64));

        assert!(rules_match(&[], "windows", 64));
    }

    #[test]
    fn legacy_library_url_construction() {
        let lib = Library {
            name: "com.google.code.gson:gson:2.10.1".into(),
            downloads: LibraryDownloads::default(),
            rules: vec![],
            url: None,
            sha1: None,
            size: 0,
        };
        let artifact = lib.artifact_for("windows", 64).unwrap();
        assert_eq!(
            artifact.url,
            "https://libraries.minecraft.net/com/google/code/gson/gson/2.10.1/gson-2.10.1.jar"
        );
    }

    #[test]
    fn argument_expansion() {
        let args = serde_json::from_str::<Arguments>(
            r#"{
              "game": ["--username", "${auth_player_name}",
                {"rules": [{"action": "allow", "os": {"name": "windows"}}], "value": "--win-flag"}],
              "jvm": ["-Xmx512m"]
            }"#,
        )
        .unwrap();
        let win = args.game.iter().flat_map(|a| a.expand("windows", 64)).collect::<Vec<_>>();
        assert!(win.contains(&"--win-flag".to_string()));
        let linux = args.game.iter().flat_map(|a| a.expand("linux", 64)).collect::<Vec<_>>();
        assert!(!linux.contains(&"--win-flag".to_string()));
        let jvm = args.jvm.iter().flat_map(|a| a.expand("windows", 64)).collect::<Vec<_>>();
        assert_eq!(jvm, vec!["-Xmx512m"]);
    }

    #[test]
    fn inheritance_merge() {
        let base = VersionJson {
            id: "1.0".into(),
            version_type: "release".into(),
            main_class: "net.minecraft.client.main.Main".into(),
            assets: "legacy".into(),
            asset_index: None,
            downloads: Default::default(),
            libraries: vec![],
            logging: Default::default(),
            java_version: None,
            minecraft_arguments: None,
            arguments: Default::default(),
            inherits_from: None,
            release_time: String::new(),
            minimum_launcher_version: None,
        };
        let child_json = r#"{
            "id": "fabric-1.0", "mainClass": "net.fabricmc.loader.impl.launch.knot.KnotClient",
            "libraries": [{"name": "net.fabricmc:fabric-loader:1.0"}],
            "arguments": {"game": ["--fabric-flag"]}
        }"#;
        let child: VersionJson = serde_json::from_str(child_json).unwrap();
        let merged = resolve_inheritance(base, child);
        assert_eq!(merged.main_class, "net.fabricmc.loader.impl.launch.knot.KnotClient");
        assert_eq!(merged.assets, "legacy");
        assert_eq!(merged.libraries.len(), 1);
        assert!(merged
            .arguments
            .game
            .iter()
            .flat_map(|a| a.expand("windows", 64))
            .any(|s| s == "--fabric-flag"));
    }

    #[test]
    fn fabric_style_maven_library() {
        let lib: Library = serde_json::from_str(
            r#"{"name":"org.ow2.asm:asm:9.10.1","url":"https://maven.fabricmc.net/","sha1":"abc","size":123}"#,
        )
        .unwrap();
        let artifact = lib.artifact_for("windows", 64).unwrap();
        assert_eq!(
            artifact.url,
            "https://maven.fabricmc.net/org/ow2/asm/asm/9.10.1/asm-9.10.1.jar"
        );
        assert_eq!(artifact.sha1.as_deref(), Some("abc"));
        assert_eq!(artifact.size, 123);
    }

    #[test]
    fn loader_library_overrides_parent_copy() {
        let base: VersionJson = serde_json::from_str(
            r#"{"id":"1.21.4","libraries":[
                {"name":"org.ow2.asm:asm:9.6"},
                {"name":"com.google.code.gson:gson:2.11.0"}
            ]}"#,
        )
        .unwrap();
        let child: VersionJson = serde_json::from_str(
            r#"{"id":"fabric-loader-0.20.1-1.21.4","inheritsFrom":"1.21.4","libraries":[
                {"name":"org.ow2.asm:asm:9.10.1","url":"https://maven.fabricmc.net/"}
            ]}"#,
        )
        .unwrap();
        let merged = resolve_inheritance(base, child);
        let asm: Vec<_> = merged
            .libraries
            .iter()
            .filter(|l| l.name.starts_with("org.ow2.asm:asm:"))
            .collect();
        assert_eq!(asm.len(), 1, "duplicate ASM copies must be removed");
        assert_eq!(asm[0].name, "org.ow2.asm:asm:9.10.1");
        assert!(merged
            .libraries
            .iter()
            .any(|l| l.name == "com.google.code.gson:gson:2.11.0"));
    }
}
