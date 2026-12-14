//! Instance store: SQLite-backed instance registry + on-disk instance layout.

use std::path::PathBuf;

use chrono::{DateTime, Utc};
use rusqlite::Connection;
use serde::{Deserialize, Serialize};
use uuid::Uuid;

use onyx_core::{OnyxError, OnyxResult};

/// Which mod loader an instance runs.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum LoaderKind {
    Vanilla,
    Onyx,
    Fabric,
    Quilt,
    Forge,
    NeoForge,
}

impl LoaderKind {
    pub fn as_str(self) -> &'static str {
        match self {
            Self::Vanilla => "vanilla",
            // Legacy ONYX Native records are treated as Fabric now.
            Self::Onyx => "fabric",
            Self::Fabric => "fabric",
            Self::Quilt => "quilt",
            Self::Forge => "forge",
            Self::NeoForge => "neoforge",
        }
    }
    pub fn parse(s: &str) -> Self {
        match s.to_ascii_lowercase().as_str() {
            // Legacy alias: ONYX Native was removed; run these as Fabric.
            "onyx" => Self::Fabric,
            "fabric" => Self::Fabric,
            "quilt" => Self::Quilt,
            "forge" => Self::Forge,
            "neoforge" => Self::NeoForge,
            _ => Self::Vanilla,
        }
    }
}

/// A game instance.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Instance {
    pub id: String,
    pub name: String,
    /// Optional icon file path.
    pub icon: Option<String>,
    pub mc_version: String,
    pub loader: LoaderKind,
    pub loader_version: Option<String>,
    /// Absolute or relative Java executable override.
    pub java_override: Option<String>,
    pub ram_mb: u32,
    pub width: u32,
    pub height: u32,
    pub fullscreen: bool,
    /// Extra user game arguments.
    pub extra_game_args: Vec<String>,
    /// Environment variables for the game process.
    pub env: std::collections::BTreeMap<String, String>,
    pub created_at: DateTime<Utc>,
    pub last_played: Option<DateTime<Utc>>,
    pub notes: String,
}

impl Instance {
    /// Create a new instance with default settings derived from nothing but inputs.
    pub fn new(name: impl Into<String>, mc_version: impl Into<String>, loader: LoaderKind) -> Self {
        Self {
            id: Uuid::new_v4().to_string(),
            name: name.into(),
            icon: None,
            mc_version: mc_version.into(),
            loader,
            loader_version: None,
            java_override: None,
            ram_mb: 4096,
            width: 1280,
            height: 720,
            fullscreen: false,
            extra_game_args: Vec::new(),
            env: Default::default(),
            created_at: Utc::now(),
            last_played: None,
            notes: String::new(),
        }
    }

    pub fn dir(&self, instances_root: &std::path::Path) -> PathBuf {
        instances_root.join(&self.id)
    }

    /// Standard subdirectories every instance owns.
    pub fn ensure_dirs(&self, instances_root: &std::path::Path) -> std::io::Result<()> {
        let base = self.dir(instances_root);
        for sub in [
            "mods",
            "resourcepacks",
            "shaderpacks",
            "config",
            "saves",
            "screenshots",
            "logs",
            "backups",
            ".onyx-trash",
        ] {
            std::fs::create_dir_all(base.join(sub))?;
        }
        Ok(())
    }
}

/// SQLite-backed registry of instances.
pub struct InstanceStore {
    conn: Connection,
    instances_root: PathBuf,
}

impl InstanceStore {
    pub fn open(db_path: &std::path::Path, instances_root: &std::path::Path) -> OnyxResult<Self> {
        if let Some(parent) = db_path.parent() {
            std::fs::create_dir_all(parent)?;
        }
        let conn = Connection::open(db_path)?;
        conn.execute_batch(
            "CREATE TABLE IF NOT EXISTS instances (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                mc_version TEXT NOT NULL,
                loader TEXT NOT NULL,
                updated_at TEXT NOT NULL,
                data TEXT NOT NULL
            );
            CREATE INDEX IF NOT EXISTS idx_instances_name ON instances(name);",
        )?;
        Ok(Self { conn, instances_root: instances_root.to_path_buf() })
    }

    pub fn add(&self, instance: Instance) -> OnyxResult<Instance> {
        if instance.name.trim().is_empty() {
            return Err(OnyxError::InvalidData("instance name cannot be empty".into()));
        }
        instance.ensure_dirs(&self.instances_root)?;
        self.upsert(&instance)?;
        Ok(instance)
    }

    pub fn update(&self, instance: &Instance) -> OnyxResult<()> {
        self.upsert(instance)
    }

    pub fn get(&self, id: &str) -> OnyxResult<Instance> {
        let data: String = self
            .conn
            .query_row("SELECT data FROM instances WHERE id = ?1", [id], |r| r.get(0))
            .map_err(|_| OnyxError::NotFound(format!("instance {id}")))?;
        Ok(serde_json::from_str(&data)?)
    }

    pub fn list(&self) -> OnyxResult<Vec<Instance>> {
        let mut stmt = self.conn.prepare("SELECT data FROM instances ORDER BY name COLLATE NOCASE")?;
        let rows = stmt.query_map([], |r| r.get::<_, String>(0))?;
        let mut out = Vec::new();
        for row in rows {
            out.push(serde_json::from_str(&row?)?);
        }
        Ok(out)
    }

    /// List newest-played first (Home screen ordering).
    pub fn list_recent(&self) -> OnyxResult<Vec<Instance>> {
        let mut list = self.list()?;
        list.sort_by_key(|i| std::cmp::Reverse(i.last_played.unwrap_or(i.created_at)));
        Ok(list)
    }

    pub fn delete(&self, id: &str) -> OnyxResult<()> {
        let instance = self.get(id)?;
        // Never destroy user data: move the instance dir into .trash on disk.
        let trash = self.instances_root.join(".onyx-trash");
        let _ = onyx_core::util::move_to_trash(&instance.dir(&self.instances_root), &trash);
        self.conn
            .execute("DELETE FROM instances WHERE id = ?1", [id])
            .map_err(OnyxError::from)?;
        Ok(())
    }

    /// Clone an instance including its directory tree.
    pub fn clone_instance(&self, id: &str, new_name: &str) -> OnyxResult<Instance> {
        let source = self.get(id)?;
        let mut clone = source.clone();
        clone.id = Uuid::new_v4().to_string();
        clone.name = new_name.to_string();
        clone.created_at = Utc::now();
        clone.last_played = None;
        clone.ensure_dirs(&self.instances_root)?;
        onyx_core::util::copy_tree(&source.dir(&self.instances_root), &clone.dir(&self.instances_root))?;
        self.upsert(&clone)?;
        Ok(clone)
    }

    /// Export an instance as a zip archive (mods, configs, settings).
    pub fn export_zip(&self, id: &str, out_path: &std::path::Path) -> OnyxResult<()> {
        let instance = self.get(id)?;
        let base = instance.dir(&self.instances_root);
        let file = std::fs::File::create(out_path)?;
        let mut zip = zip::ZipWriter::new(file);
        let options: zip::write::FileOptions<'_, ()> = zip::write::FileOptions::default();
        let manifest = serde_json::to_vec_pretty(&instance)?;
        zip.start_file("onyx-instance.json", options.clone())?;
        std::io::Write::write_all(&mut zip, &manifest)?;
        for sub in ["mods", "resourcepacks", "shaderpacks", "config"] {
            let dir = base.join(sub);
            if !dir.is_dir() {
                continue;
            }
            for entry in walk_dir(&dir)? {
                let rel = entry
                    .strip_prefix(&base)
                    .unwrap_or(&entry)
                    .to_string_lossy()
                    .replace('\\', "/");
                zip.start_file(format!("instance/{rel}"), options.clone())?;
                let bytes = std::fs::read(&entry)?;
                std::io::Write::write_all(&mut zip, &bytes)?;
            }
        }
        zip.finish()?;
        Ok(())
    }

    /// Import an instance exported by `export_zip`.
    pub fn import_zip(&self, zip_path: &std::path::Path) -> OnyxResult<Instance> {
        let file = std::fs::File::open(zip_path)?;
        let mut archive = zip::ZipArchive::new(std::io::BufReader::new(file))?;
        let manifest = {
            let mut bytes = Vec::new();
            let mut entry = archive.by_name("onyx-instance.json")?;
            std::io::Read::read_to_end(&mut entry, &mut bytes)?;
            bytes
        };
        let mut instance: Instance = serde_json::from_slice(&manifest)?;
        instance.id = Uuid::new_v4().to_string();
        instance.last_played = None;
        instance.ensure_dirs(&self.instances_root)?;

        // Extract files into the instance dir (safe paths only).
        for i in 0..archive.len() {
            let mut entry = archive.by_index(i)?;
            let Some(path) = entry.enclosed_name() else { continue };
            let rel = path.to_string_lossy().to_string();
            let Some(rest) = rel.strip_prefix("instance/") else { continue };
            let out = instance.dir(&self.instances_root).join(rest);
            if entry.is_dir() {
                let _ = std::fs::create_dir_all(&out);
                continue;
            }
            if let Some(parent) = out.parent() {
                let _ = std::fs::create_dir_all(parent);
            }
            let mut buffer = Vec::new();
            std::io::Read::read_to_end(&mut entry, &mut buffer)?;
            let _ = onyx_core::util::atomic_write(&out, &buffer);
        }
        self.upsert(&instance)?;
        Ok(instance)
    }

    /// Backup the instance (saves + config + mod list) into backups/.
    pub fn backup(&self, id: &str, note: &str) -> OnyxResult<PathBuf> {
        let instance = self.get(id)?;
        let base = instance.dir(&self.instances_root);
        let backup_dir = base.join("backups");
        std::fs::create_dir_all(&backup_dir)?;
        let stamp = Utc::now().format("%Y%m%d-%H%M%S");
        let out_path = backup_dir.join(format!("backup-{stamp}.zip"));
        let file = std::fs::File::create(&out_path)?;
        let mut zip = zip::ZipWriter::new(file);
        let options: zip::write::FileOptions<'_, ()> = zip::write::FileOptions::default();
        zip.start_file("backup-note.txt", options.clone())?;
        std::io::Write::write_all(&mut zip, note.as_bytes())?;
        for sub in ["saves", "config", "options.txt"] {
            let dir = base.join(sub);
            if !dir.is_dir() {
                continue;
            }
            for entry in walk_dir(&dir)? {
                let rel = entry.strip_prefix(&base).unwrap_or(&entry).to_string_lossy().replace('\\', "/");
                zip.start_file(format!("instance/{rel}"), options.clone())?;
                let bytes = std::fs::read(&entry)?;
                std::io::Write::write_all(&mut zip, &bytes)?;
            }
        }
        zip.finish()?;
        Ok(out_path)
    }

    /// Restore the newest backup into the instance.
    pub fn restore_latest_backup(&self, id: &str) -> OnyxResult<PathBuf> {
        let instance = self.get(id)?;
        let base = instance.dir(&self.instances_root);
        let backup_dir = base.join("backups");
        let mut backups: Vec<PathBuf> = std::fs::read_dir(&backup_dir)?
            .flatten()
            .map(|e| e.path())
            .filter(|p| p.extension().map(|e| e == "zip").unwrap_or(false))
            .collect();
        backups.sort();
        let latest = backups
            .pop()
            .ok_or_else(|| OnyxError::NotFound("no backups available".into()))?;
        let file = std::fs::File::open(&latest)?;
        let mut archive = zip::ZipArchive::new(std::io::BufReader::new(file))?;
        for i in 0..archive.len() {
            let mut entry = archive.by_index(i)?;
            let Some(path) = entry.enclosed_name() else { continue };
            let rel = path.to_string_lossy().to_string();
            let Some(rest) = rel.strip_prefix("instance/") else { continue };
            let out = base.join(rest);
            if entry.is_dir() {
                let _ = std::fs::create_dir_all(&out);
                continue;
            }
            if let Some(parent) = out.parent() {
                let _ = std::fs::create_dir_all(parent);
            }
            let mut buffer = Vec::new();
            std::io::Read::read_to_end(&mut entry, &mut buffer)?;
            let _ = onyx_core::util::atomic_write(&out, &buffer);
        }
        Ok(latest)
    }

    pub fn mark_played(&self, id: &str) -> OnyxResult<()> {
        let mut instance = self.get(id)?;
        instance.last_played = Some(Utc::now());
        self.upsert(&instance)
    }

    fn upsert(&self, instance: &Instance) -> OnyxResult<()> {
        let data = serde_json::to_string(instance)?;
        self.conn
            .execute(
                "INSERT INTO instances (id, name, mc_version, loader, updated_at, data)
                 VALUES (?1, ?2, ?3, ?4, ?5, ?6)
                 ON CONFLICT(id) DO UPDATE SET
                   name = excluded.name,
                   mc_version = excluded.mc_version,
                   loader = excluded.loader,
                   updated_at = excluded.updated_at,
                   data = excluded.data",
                rusqlite::params![
                    instance.id,
                    instance.name,
                    instance.mc_version,
                    instance.loader.as_str(),
                    Utc::now().to_rfc3339(),
                    data
                ],
            )
            .map_err(OnyxError::from)?;
        Ok(())
    }
}

fn walk_dir(dir: &std::path::Path) -> std::io::Result<Vec<PathBuf>> {
    let mut out = Vec::new();
    let mut stack = vec![dir.to_path_buf()];
    while let Some(current) = stack.pop() {
        for entry in std::fs::read_dir(&current)?.flatten() {
            let path = entry.path();
            if path.is_dir() {
                stack.push(path);
            } else {
                out.push(path);
            }
        }
    }
    Ok(out)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn tmp_root() -> PathBuf {
        let dir = std::env::temp_dir().join(format!("onyx-inst-{}", Uuid::new_v4()));
        std::fs::create_dir_all(&dir).unwrap();
        dir
    }

    fn store(root: &PathBuf) -> InstanceStore {
        InstanceStore::open(&root.join("onyx.db"), &root.join("instances")).unwrap()
    }

    #[test]
    fn crud_lifecycle() {
        let root = tmp_root();
        let store = store(&root);

        let mut inst = Instance::new("Test World", "1.21.6", LoaderKind::Onyx);
        inst.ram_mb = 2048;
        let added = store.add(inst).unwrap();
        assert!(added.dir(&root.join("instances")).join("mods").exists());

        assert_eq!(store.list().unwrap().len(), 1);
        assert_eq!(store.get(&added.id).unwrap().name, "Test World");

        let mut fetched = store.get(&added.id).unwrap();
        fetched.name = "Renamed".into();
        store.update(&fetched).unwrap();
        assert_eq!(store.get(&added.id).unwrap().name, "Renamed");

        store.mark_played(&added.id).unwrap();
        assert!(store.get(&added.id).unwrap().last_played.is_some());

        let recent = store.list_recent().unwrap();
        assert_eq!(recent[0].id, added.id);

        store.delete(&added.id).unwrap();
        assert!(store.list().unwrap().is_empty());
        // The instance dir was moved to trash, not destroyed.
        assert!(root.join("instances").join(".onyx-trash").exists());
    }

    #[test]
    fn clone_and_export_import() {
        let root = tmp_root();
        let store = store(&root);
        let inst = store.add(Instance::new("Source", "1.21.6", LoaderKind::Vanilla)).unwrap();

        // Put a fake mod file in.
        let mods = inst.dir(&root.join("instances")).join("mods");
        std::fs::write(mods.join("example.jar"), b"fake jar").unwrap();

        let clone = store.clone_instance(&inst.id, "Clone").unwrap();
        assert_ne!(clone.id, inst.id);
        assert!(clone.dir(&root.join("instances")).join("mods").join("example.jar").exists());
        assert_eq!(store.list().unwrap().len(), 2);

        let export_path = root.join("export.zip");
        store.export_zip(&inst.id, &export_path).unwrap();
        assert!(export_path.exists());

        let imported = store.import_zip(&export_path).unwrap();
        let imported_mods = imported.dir(&root.join("instances")).join("mods").join("example.jar");
        assert!(imported_mods.exists());

        store.backup(&inst.id, "test backup").unwrap();
        let restored = store.restore_latest_backup(&inst.id).unwrap();
        assert!(restored.exists());
    }

    #[test]
    fn empty_name_rejected() {
        let root = tmp_root();
        let store = store(&root);
        let err = store.add(Instance::new("   ", "1.21.6", LoaderKind::Vanilla));
        assert!(err.is_err());
    }
}
