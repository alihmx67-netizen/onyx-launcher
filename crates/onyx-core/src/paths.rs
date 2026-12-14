//! Filesystem layout of the ONYX platform. All locations are overridable with `ONYX_HOME`.

use std::path::PathBuf;

use serde::{Deserialize, Serialize};

/// Root directories used by every subsystem.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct OnyxPaths {
    /// Root of all ONYX data.
    pub home: PathBuf,
    /// Optional custom game working dir (defaults to `home/game`).
    pub game_dir: Option<PathBuf>,
}

impl OnyxPaths {
    /// Detect default paths. `ONYX_HOME` env overrides the base directory.
    pub fn detect() -> Self {
        let home = std::env::var("ONYX_HOME")
            .map(PathBuf::from)
            .unwrap_or_else(|_| {
                dirs::data_dir()
                    .unwrap_or_else(|| PathBuf::from("."))
                    .join("onyx")
            });
        Self { home, game_dir: None }
    }

    pub fn new(home: PathBuf) -> Self {
        Self { home, game_dir: None }
    }

    pub fn data(&self) -> PathBuf { self.home.join("data") }
    pub fn cache(&self) -> PathBuf { self.home.join("cache") }
    pub fn logs(&self) -> PathBuf { self.home.join("logs") }
    pub fn runtimes(&self) -> PathBuf { self.home.join("runtimes") }
    pub fn instances(&self) -> PathBuf { self.home.join("instances") }
    pub fn servers(&self) -> PathBuf { self.home.join("servers") }
    pub fn assets(&self) -> PathBuf { self.home.join("assets") }
    pub fn libraries(&self) -> PathBuf { self.home.join("libraries") }
    pub fn versions(&self) -> PathBuf { self.home.join("versions") }
    pub fn launcher_cache(&self) -> PathBuf { self.cache().join("launcher") }

    /// The directory Minecraft itself runs in for the shared (non-instance) install.
    pub fn game_root(&self) -> PathBuf {
        self.game_dir.clone().unwrap_or_else(|| self.home.join("game"))
    }

    /// Ensure every directory exists on disk.
    pub fn ensure_all(&self) -> std::io::Result<()> {
        for dir in [
            self.home.clone(),
            self.data(),
            self.cache(),
            self.logs(),
            self.runtimes(),
            self.instances(),
            self.servers(),
            self.assets(),
            self.libraries(),
            self.versions(),
            self.game_root(),
        ] {
            std::fs::create_dir_all(dir)?;
        }
        Ok(())
    }

    /// Path of the latest launcher log.
    pub fn latest_log(&self) -> PathBuf { self.logs().join("onyx-latest.log") }
}
