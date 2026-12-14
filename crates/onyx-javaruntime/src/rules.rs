//! Mapping of Minecraft versions to required Java majors.
//!
//! Data-driven: `java-rules.json` is loaded from disk (or the embedded default),
//! so future Minecraft versions can be supported without code changes.

use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct JavaRule {
    /// Applies to game versions strictly less than this (semver-ish compare).
    /// The last matching rule wins. Use "999" as the final fallback.
    pub max_game_version: String,
    pub java_major: u32,
}

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct JavaRules {
    pub rules: Vec<JavaRule>,
}

impl Default for JavaRules {
    fn default() -> Self {
        Self {
            rules: vec![
                JavaRule { max_game_version: "1.7.9".into(), java_major: 8 },
                JavaRule { max_game_version: "1.16.5".into(), java_major: 8 },
                JavaRule { max_game_version: "1.17.1".into(), java_major: 16 },
                JavaRule { max_game_version: "1.20.4".into(), java_major: 17 },
                JavaRule { max_game_version: "999".into(), java_major: 21 },
            ],
        }
    }
}

impl JavaRules {
    pub fn load(path: &std::path::Path) -> Self {
        onyx_core::util::read_json(path).unwrap_or_default()
    }

    /// Which Java major runs `game_version` (e.g. "1.21.6" → 21, "1.8.9" → 8).
    pub fn major_for(&self, game_version: &str) -> u32 {
        let version = VersionParts::parse(game_version);
        for rule in &self.rules {
            let max = VersionParts::parse(&rule.max_game_version);
            if version <= max {
                return rule.java_major;
            }
        }
        21
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
struct VersionParts {
    parts: Vec<u64>,
}

impl VersionParts {
    fn parse(v: &str) -> Self {
        let parts = v
            .split(|c: char| c == '.' || c == '-')
            .map(|p| p.trim().parse::<u64>().unwrap_or(0))
            .collect();
        Self { parts }
    }
}

impl PartialOrd for VersionParts {
    fn partial_cmp(&self, other: &Self) -> Option<std::cmp::Ordering> {
        Some(self.cmp(other))
    }
}

impl Ord for VersionParts {
    fn cmp(&self, other: &Self) -> std::cmp::Ordering {
        let len = self.parts.len().max(other.parts.len());
        for i in 0..len {
            let a = self.parts.get(i).copied().unwrap_or(0);
            let b = other.parts.get(i).copied().unwrap_or(0);
            if a != b {
                return a.cmp(&b);
            }
        }
        std::cmp::Ordering::Equal
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn java_requirements() {
        let rules = JavaRules::default();
        assert_eq!(rules.major_for("1.7.10"), 8);
        assert_eq!(rules.major_for("1.8.9"), 8);
        assert_eq!(rules.major_for("1.16.5"), 8);
        assert_eq!(rules.major_for("1.17"), 16);
        assert_eq!(rules.major_for("1.17.1"), 16);
        assert_eq!(rules.major_for("1.18.2"), 17);
        assert_eq!(rules.major_for("1.20.4"), 17);
        assert_eq!(rules.major_for("1.20.5"), 21);
        assert_eq!(rules.major_for("1.21.6"), 21);
        assert_eq!(rules.major_for("99.99.99"), 21);
    }

    #[test]
    fn custom_rules_file() {
        let dir = std::env::temp_dir().join(format!("onyx-jr-{}", uuid::Uuid::new_v4()));
        std::fs::create_dir_all(&dir).unwrap();
        let path = dir.join("rules.json");
        let rules = JavaRules {
            rules: vec![JavaRule { max_game_version: "999".into(), java_major: 25 }],
        };
        onyx_core::util::write_json(&path, &rules).unwrap();
        let loaded = JavaRules::load(&path);
        assert_eq!(loaded.major_for("1.21.6"), 25);
        let _ = std::fs::remove_dir_all(&dir);
    }
}
