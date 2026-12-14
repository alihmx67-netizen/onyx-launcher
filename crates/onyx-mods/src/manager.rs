//! Mod manager: scan, toggle, conflict detection, removal to trash (never destroys).

use std::path::{Path, PathBuf};

use serde::Serialize;

use onyx_core::{OnyxError, OnyxResult};
use onyx_instances::Instance;

use crate::metadata::{read_metadata, ModEnvironment, ModMetadata};

#[derive(Debug, Clone, Serialize)]
pub struct ModEntry {
    pub metadata: ModMetadata,
    pub enabled: bool,
    /// Populated when validation/conflicts flag a problem.
    pub issues: Vec<String>,
}

#[derive(Debug, Clone, Serialize)]
pub struct ConflictReport {
    pub kind: String, // missing-dependency | incompatible | duplicate | side-mismatch
    pub message: String,
    pub mods: Vec<String>,
}

pub struct ModManager {
    mods_dir: PathBuf,
}

impl ModManager {
    pub fn for_instance(instance: &Instance, instances_root: &Path) -> Self {
        Self {
            mods_dir: instance.dir(instances_root).join("mods"),
        }
    }

    pub fn mods_dir(&self) -> &Path {
        &self.mods_dir
    }

    /// Scan the folder. `environment` filters side mismatches.
    pub fn scan(&self, environment: ModEnvironment) -> OnyxResult<Vec<ModEntry>> {
        std::fs::create_dir_all(&self.mods_dir)?;
        let mut entries = Vec::new();
        for entry in std::fs::read_dir(&self.mods_dir)?.flatten() {
            let path = entry.path();
            let is_jar = path
                .extension()
                .map(|e| e.eq_ignore_ascii_case("jar"))
                .unwrap_or(false);
            let disabled = path
                .extension()
                .map(|e| e.eq_ignore_ascii_case("disabled"))
                .unwrap_or(false);
            if !is_jar && !disabled {
                continue;
            }
            // Normalized name: disabled jars keep their logical name.
            let raw_name = path
                .file_name()
                .map(|n| n.to_string_lossy().into_owned())
                .unwrap_or_default();
            let logical_name = if disabled {
                raw_name
                    .trim_end_matches(".disabled")
                    .to_string()
            } else {
                raw_name.clone()
            };
            let mut metadata = read_metadata(&path);
            metadata.file_name = logical_name;
            let mut issues = Vec::new();
            if !metadata.valid {
                issues.extend(metadata.validation_errors.clone());
            }
            if matches!(metadata.environment, ModEnvironment::Client) && environment == ModEnvironment::Server {
                issues.push("client-only mod in a server environment".into());
            }
            if matches!(metadata.environment, ModEnvironment::Server) && environment == ModEnvironment::Client {
                issues.push("server-only mod in a client environment".into());
            }
            entries.push(ModEntry {
                metadata,
                enabled: !disabled,
                issues,
            });
        }
        Ok(entries)
    }

    /// Full conflict analysis across installed mods.
    pub fn conflicts(&self, entries: &[ModEntry]) -> Vec<ConflictReport> {
        let mut reports = Vec::new();
        // Duplicate ids.
        let mut seen = std::collections::HashMap::new();
        for e in entries {
            seen.entry(e.metadata.mod_id.clone())
                .and_modify(|v: &mut Vec<String>| v.push(e.metadata.file_name.clone()))
                .or_insert_with(|| vec![e.metadata.file_name.clone()]);
        }
        for (id, files) in seen {
            if files.len() > 1 {
                reports.push(ConflictReport {
                    kind: "duplicate".into(),
                    message: format!("mod id '{id}' installed {n} times", n = files.len()),
                    mods: files,
                });
            }
        }
        // Missing required dependencies.
        let installed_ids: std::collections::HashSet<String> =
            entries.iter().map(|e| e.metadata.mod_id.clone()).collect();
        for e in entries {
            for dep in &e.metadata.dependencies_required {
                if !installed_ids.contains(dep) {
                    reports.push(ConflictReport {
                        kind: "missing-dependency".into(),
                        message: format!(
                            "'{name}' requires dependency '{dep}' which is not installed",
                            name = e.metadata.name
                        ),
                        mods: vec![e.metadata.file_name.clone()],
                    });
                }
            }
        }
        // Declared incompatibilities.
        for e in entries {
            for conflict in &e.metadata.conflicts {
                if installed_ids.contains(conflict) {
                    reports.push(ConflictReport {
                        kind: "incompatible".into(),
                        message: format!(
                            "'{name}' declares '{conflict}' incompatible and both are installed",
                            name = e.metadata.name
                        ),
                        mods: vec![e.metadata.file_name.clone(), conflict.clone()],
                    });
                }
            }
        }
        reports
    }

    /// Enable a disabled mod.
    pub fn enable(&self, file_name: &str) -> OnyxResult<()> {
        rename(&self.mods_dir, file_name, |s| s.trim_end_matches(".disabled").to_string())
    }

    /// Disable a mod without deleting it.
    pub fn disable(&self, file_name: &str) -> OnyxResult<()> {
        rename(&self.mods_dir, file_name, |s| {
            if s.ends_with(".disabled") {
                s.to_string()
            } else {
                format!("{s}.disabled")
            }
        })
    }

    /// Move a mod into the instance trash — never destroys user data.
    pub fn remove(&self, file_name: &str) -> OnyxResult<PathBuf> {
        let mut src = self.mods_dir.join(file_name);
        if !src.exists() {
            // Disabled mods are stored as `<logical name>.disabled`, while the
            // UI and catalog refer to the logical file name.
            let disabled = self.mods_dir.join(format!("{file_name}.disabled"));
            if disabled.exists() {
                src = disabled;
            }
        }
        if !src.exists() {
            return Err(OnyxError::NotFound(format!("mod {file_name}")));
        }
        let trash = self.mods_dir.join(".onyx-trash");
        onyx_core::util::move_to_trash(&src, &trash).map_err(OnyxError::from)
    }
}

fn rename(dir: &Path, file_name: &str, transform: impl Fn(&str) -> String) -> OnyxResult<()> {
    let from = dir.join(file_name);
    if !from.exists() {
        return Err(OnyxError::NotFound(format!("{file_name}")));
    }
    let to = dir.join(transform(file_name));
    if from != to {
        std::fs::rename(from, to)?;
    }
    Ok(())
}

#[cfg(test)]
mod tests {
    use super::*;
    use onyx_instances::{Instance, LoaderKind};

    fn write_onyx_jar(dir: &Path, name: &str, id: &str, deps: &str, conflicts: &str) -> PathBuf {
        let jar = dir.join(name);
        let file = std::fs::File::create(&jar).unwrap();
        let mut zip = zip::ZipWriter::new(file);
        zip.start_file("onyx.mod.json", zip::write::SimpleFileOptions::default()).unwrap();
        let json = format!(
            r#"{{"id":"{id}","name":"{id}","version":"1.0.0","environment":"both",
                "dependencies":{{"required":{deps},"incompatible":{conflicts}}}}}"#
        );
        std::io::Write::write_all(&mut zip, json.as_bytes()).unwrap();
        zip.finish().unwrap();
        jar
    }

    #[test]
    fn scan_conflicts_toggle() {
        let root = std::env::temp_dir().join(format!("onyx-mm-{}", uuid::Uuid::new_v4()));
        std::fs::create_dir_all(&root).unwrap();
        let instance = Instance::new("MM", "1.21.6", LoaderKind::Onyx);
        instance.ensure_dirs(&root).unwrap();
        let mgr = ModManager::for_instance(&instance, &root);
        let mods = mgr.mods_dir().to_path_buf();

        write_onyx_jar(&mods, "a.jar", "mod_a", "[]", "[]");
        write_onyx_jar(&mods, "b.jar", "mod_b", "[]", "[]");
        // conflict.jar declares mod_a incompatible.
        write_onyx_jar(&mods, "conflict.jar", "conflict_mod", "[]", r#"[{"id":"mod_a","version":"*"}]"#);
        // dangling.jar requires a mod that is NOT installed.
        write_onyx_jar(&mods, "dangling.jar", "dangling_mod", r#"[{"id":"mod_ghost","version":"*"}]"#, "[]");

        let entries = mgr.scan(ModEnvironment::Both).unwrap();
        assert_eq!(entries.len(), 4);
        let conflicts = mgr.conflicts(&entries);
        assert!(
            conflicts.iter().any(|c| c.kind == "missing-dependency" && c.message.contains("mod_ghost")),
            "dangling_mod requires mod_ghost which is not installed: {conflicts:?}"
        );
        assert!(conflicts.iter().any(|c| c.kind == "incompatible"));

        // Toggle disable/enable.
        mgr.disable("a.jar").unwrap();
        let entries2 = mgr.scan(ModEnvironment::Both).unwrap();
        assert_eq!(entries2.len(), 4, "disabled mod stays visible");
        assert!(!entries2.iter().find(|e| e.metadata.file_name == "a.jar").unwrap().enabled);
        mgr.enable("a.jar.disabled").unwrap();
        let entries3 = mgr.scan(ModEnvironment::Both).unwrap();
        assert!(entries3.iter().find(|e| e.metadata.file_name == "a.jar").unwrap().enabled);

        // Removing a disabled mod works with its logical name too.
        mgr.disable("b.jar").unwrap();
        let disabled_target = mgr.remove("b.jar").unwrap();
        assert!(disabled_target.to_string_lossy().contains(".onyx-trash"));
        assert!(!mods.join("b.jar.disabled").exists());

        // Remove → trash, not destruction.
        let target = mgr.remove("conflict.jar").unwrap();
        assert!(target.to_string_lossy().contains(".onyx-trash"));
        let _ = std::fs::remove_dir_all(&root);
    }
}
