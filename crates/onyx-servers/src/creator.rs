//! Server creation: Vanilla/Paper/Fabric — real downloads, EULA gate, console control.

use std::path::{Path, PathBuf};
use std::sync::Arc;

use serde::{Deserialize, Serialize};
use tokio::io::AsyncWriteExt;
use tokio::sync::Mutex;

use onyx_core::{OnyxError, OnyxResult};
use onyx_download::{CancelToken, DownloadEngine, ExpectedHashes};
use onyx_http::HttpClient;
use onyx_versions::GameStore;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum ServerType {
    Vanilla,
    Paper,
    Fabric,
    Forge,
    NeoForge,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ServerSpec {
    pub id: String,
    pub name: String,
    pub mc_version: String,
    pub server_type: ServerType,
    pub loader_version: Option<String>,
    pub ram_mb: u32,
    pub max_players: u32,
    pub port: u16,
    pub eula_accepted: bool,
    pub java_override: Option<String>,
}

#[derive(Debug, Clone, Serialize)]
pub struct ServerStatus {
    pub spec: ServerSpec,
    pub running: bool,
    pub pid: Option<u32>,
}

pub struct ServerManager {
    servers_root: PathBuf,
    store: Arc<GameStore>,
    http: HttpClient,
    running: Arc<Mutex<std::collections::HashMap<String, RunningServer>>>,
}

struct RunningServer {
    child: tokio::process::Child,
    stdin: tokio::process::ChildStdin,
    pid: u32,
    // Kept alive for the lifetime of the server so the log pump keeps draining.
    #[allow(dead_code)]
    log_task: Option<tokio::task::JoinHandle<()>>,
}

impl ServerManager {
    pub fn new(servers_root: PathBuf, store: Arc<GameStore>) -> Self {
        let http = store.http.clone();
        Self {
            servers_root,
            store,
            http,
            running: Arc::new(Mutex::new(Default::default())),
        }
    }

    fn dir_for(&self, id: &str) -> PathBuf {
        self.servers_root.join(id)
    }

    fn spec_path(&self, id: &str) -> PathBuf {
        self.dir_for(id).join("onyx-server.json")
    }

    /// Create the server files. Does NOT start the server and does NOT touch the EULA:
    /// first start requires explicit EULA acceptance (Minecraft EULA requirement).
    pub async fn create(
        &self,
        mut spec: ServerSpec,
        progress: Option<onyx_download::ProgressFn>,
        cancel: &CancelToken,
    ) -> OnyxResult<ServerSpec> {
        spec.id = spec.id.trim().to_string();
        if spec.id.is_empty() {
            return Err(OnyxError::InvalidData("server id required".into()));
        }
        let dir = self.dir_for(&spec.id);
        if dir.exists() {
            return Err(OnyxError::Conflict(format!("server '{}' already exists", spec.id)));
        }
        tokio::fs::create_dir_all(&dir).await?;

        let engine = DownloadEngine::new(self.http.clone());
        let jar_path = dir.join("server.jar");
        match spec.server_type {
            ServerType::Vanilla => {
                // The official server download comes from the version manifest.
                let (json_url, _json_sha1) = self.store.manifest.version_json_url(&spec.mc_version).await?;
                let json: onyx_versions::version::VersionJson = self.http.get_json(&json_url).await?;
                let entry = json
                    .downloads
                    .get("server")
                    .ok_or_else(|| OnyxError::NotFound("server jar missing in version manifest".into()))?;
                engine
                    .download(
                        &entry.url,
                        &jar_path,
                        &ExpectedHashes { sha1: entry.sha1.clone(), ..Default::default() },
                        progress,
                        cancel,
                    )
                    .await?;
            }
            ServerType::Paper => {
                let jar_url = paper_jar_url(&self.http, &spec.mc_version, spec.loader_version.as_deref()).await?;
                engine
                    .download(&jar_url, &jar_path, &ExpectedHashes::empty(), progress, cancel)
                    .await?;
            }
            ServerType::Fabric => {
                let loader = spec.loader_version.clone().unwrap_or_else(|| "latest".into());
                let url = format!(
                    "https://meta.fabricmc.net/v2/versions/loader/{}/{}/server/jar",
                    spec.mc_version, loader
                );
                engine
                    .download(&url, &jar_path, &ExpectedHashes::empty(), progress, cancel)
                    .await?;
            }
            ServerType::Forge | ServerType::NeoForge => {
                return Err(OnyxError::SetupNeeded(
                    "Forge/NeoForge server installer integration pending — use Vanilla, Paper or Fabric (documented in docs/COMPATIBILITY.md)".into(),
                ));
            }
        }

        spec.eula_accepted = false;
        onyx_core::util::write_json(&self.spec_path(&spec.id), &spec)?;
        Ok(spec)
    }

    /// Accept the EULA (writes eula.txt). Requires explicit user action.
    pub async fn accept_eula(&self, id: &str) -> OnyxResult<()> {
        let mut spec = self.load_spec(id)?;
        spec.eula_accepted = true;
        let dir = self.dir_for(id);
        tokio::fs::write(dir.join("eula.txt"), "eula=true\n").await?;
        onyx_core::util::write_json(&self.spec_path(id), &spec)?;
        Ok(())
    }

    pub fn load_spec(&self, id: &str) -> OnyxResult<ServerSpec> {
        onyx_core::util::read_json::<ServerSpec>(&self.spec_path(id))
            .ok_or_else(|| OnyxError::NotFound(format!("server {id}")))
    }

    pub fn list(&self) -> Vec<ServerSpec> {
        let mut out = Vec::new();
        if let Ok(entries) = std::fs::read_dir(&self.servers_root) {
            for entry in entries.flatten() {
                if entry.path().is_dir() {
                    if let Some(spec) =
                        onyx_core::util::read_json::<ServerSpec>(&entry.path().join("onyx-server.json"))
                    {
                        out.push(spec);
                    }
                }
            }
        }
        out
    }

    /// Start the server. Refuses when the EULA was not accepted yet.
    pub async fn start(&self, id: &str, java_exe: &Path) -> OnyxResult<ServerStatus> {
        self.start_with_logger(id, java_exe, None).await
    }

    /// Start with a live log callback (used by the launcher console).
    pub async fn start_with_logger(
        &self,
        id: &str,
        java_exe: &Path,
        on_log: Option<std::sync::Arc<dyn Fn(String) + Send + Sync>>,
    ) -> OnyxResult<ServerStatus> {
        let spec = self.load_spec(id)?;
        if !spec.eula_accepted {
            return Err(OnyxError::SetupNeeded(
                "قبل تشغيل السيرفر يجب الموافقة على Minecraft EULA (راجع شروط Mojang ثم اضغط Accept EULA)".into(),
            ));
        }
        let mut running = self.running.lock().await;
        if let Some(existing) = running.get(id) {
            let _ = existing;
            return Ok(ServerStatus { spec, running: true, pid: Some(existing.pid) });
        }
        let dir = self.dir_for(id);
        let mut child = tokio::process::Command::new(java_exe)
            .args([
                format!("-Xmx{}m", spec.ram_mb.max(512)),
                format!("-Xms{}m", (spec.ram_mb / 2).max(512)),
                "-jar".into(),
                "server.jar".into(),
                "nogui".into(),
            ])
            .current_dir(&dir)
            .stdin(std::process::Stdio::piped())
            .stdout(std::process::Stdio::piped())
            .stderr(std::process::Stdio::piped())
            .spawn()
            .map_err(|e| OnyxError::Server(format!("failed to start server: {e}")))?;
        let stdin = child.stdin.take().ok_or_else(|| OnyxError::Server("no stdin".into()))?;
        let pid = child.id().unwrap_or(0);

        // Stream stdout+stderr to the optional logger callback.
        let mut log_task = None;
        if let Some(cb) = on_log {
            if let (Some(stdout), Some(stderr)) = (child.stdout.take(), child.stderr.take()) {
                let cb = cb.clone();
                log_task = Some(tokio::spawn(async move {
                    use tokio::io::{AsyncBufReadExt, BufReader};
                    let mut out_reader = BufReader::new(stdout);
                    let mut err_reader = BufReader::new(stderr);
                    let mut line = String::new();
                    loop {
                        line.clear();
                        match out_reader.read_line(&mut line).await {
                            Ok(0) | Err(_) => break,
                            Ok(_) => cb(line.trim_end().to_string()),
                        }
                        if !line.is_empty() {
                            continue;
                        }
                        let mut eline = String::new();
                        match err_reader.read_line(&mut eline).await {
                            Ok(0) | Err(_) => break,
                            Ok(_) => cb(eline.trim_end().to_string()),
                        }
                    }
                }));
            }
        }

        running.insert(
            id.to_string(),
            RunningServer { child, stdin, pid, log_task },
        );
        Ok(ServerStatus { spec, running: true, pid: Some(pid) })
    }

    /// Send a console command (stop, whitelist add X, op X, …).
    pub async fn send_command(&self, id: &str, command: &str) -> OnyxResult<()> {
        let mut running = self.running.lock().await;
        let server = running
            .get_mut(id)
            .ok_or_else(|| OnyxError::Server("server is not running".into()))?;
        server
            .stdin
            .write_all(format!("{command}\n").as_bytes())
            .await
            .map_err(|e| OnyxError::Server(e.to_string()))
    }

    /// Stop the server gracefully via console "stop".
    pub async fn stop(&self, id: &str) -> OnyxResult<()> {
        let result = self.send_command(id, "stop").await;
        // Give the server a moment, then drop the process handle.
        tokio::time::sleep(std::time::Duration::from_millis(1500)).await;
        let mut running = self.running.lock().await;
        if let Some(mut server) = running.remove(id) {
            // If it's still alive after stop, force kill.
            let _ = server.child.start_kill();
        }
        result
    }

    pub async fn is_running(&self, id: &str) -> bool {
        self.running.lock().await.contains_key(id)
    }

    /// Simple backup of world + config + plugins into backups/.
    pub async fn backup(&self, id: &str, note: &str) -> OnyxResult<PathBuf> {
        let dir = self.dir_for(id);
        let backup_dir = dir.join("backups");
        tokio::fs::create_dir_all(&backup_dir).await?;
        let stamp = chrono::Utc::now().format("%Y%m%d-%H%M%S");
        let out = backup_dir.join(format!("backup-{stamp}.zip"));
        let file = std::fs::File::create(&out)?;
        let mut zip = zip::ZipWriter::new(file);
        let options: zip::write::FileOptions<'_, ()> = zip::write::FileOptions::default();
        zip.start_file("backup-note.txt", options.clone())?;
        std::io::Write::write_all(&mut zip, note.as_bytes())?;
        for sub in ["world", "world_nether", "world_the_end", "plugins", "config", "server.properties"] {
            let path = dir.join(sub);
            if !path.exists() {
                continue;
            }
            if path.is_file() {
                zip.start_file(sub, options.clone())?;
                std::io::Write::write_all(&mut zip, &std::fs::read(&path)?)?;
            } else {
                let mut stack = vec![path.clone()];
                while let Some(current) = stack.pop() {
                    for entry in std::fs::read_dir(&current)?.flatten() {
                        let p = entry.path();
                        if p.is_dir() {
                            stack.push(p);
                        } else {
                            let rel = p
                                .strip_prefix(&dir)
                                .unwrap_or(&p)
                                .to_string_lossy()
                                .replace('\\', "/");
                            zip.start_file(rel, options.clone())?;
                            std::io::Write::write_all(&mut zip, &std::fs::read(&p)?)?;
                        }
                    }
                }
            }
        }
        zip.finish()?;
        Ok(out)
    }
}

/// PaperMC official API v2: latest build for a version.
async fn paper_jar_url(http: &HttpClient, version: &str, build: Option<&str>) -> OnyxResult<String> {
    http.rate_limiter().set_limit("api.papermc.io", std::time::Duration::from_millis(250));
    #[derive(Deserialize)]
    struct Project {
        #[serde(default)]
        versions: Vec<String>,
    }
    #[derive(Deserialize)]
    struct Builds {
        builds: Vec<u32>,
    }
    let project: Project = http
        .get_json("https://api.papermc.io/v2/projects/paper")
        .await?;
    let matching = project
        .versions
        .iter()
        .rev()
        .find(|v| v.as_str() == version)
        .cloned()
        .ok_or_else(|| OnyxError::NotFound(format!("paper does not list version {version}")))?;
    let builds: Builds = http
        .get_json(&format!("https://api.papermc.io/v2/projects/paper/versions/{matching}/builds"))
        .await?;
    let latest_build = match build {
        Some(b) => b
            .parse()
            .unwrap_or_else(|_| *builds.builds.last().unwrap_or(&1)),
        None => *builds.builds.last().unwrap_or(&1),
    };
    Ok(format!(
        "https://api.papermc.io/v2/projects/paper/versions/{matching}/builds/{latest_build}/downloads/paper-{matching}-{latest_build}.jar"
    ))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn server_spec_serde() {
        let spec = ServerSpec {
            id: "s1".into(),
            name: "My Server".into(),
            mc_version: "1.21.6".into(),
            server_type: ServerType::Paper,
            loader_version: None,
            ram_mb: 2048,
            max_players: 20,
            port: 25565,
            eula_accepted: false,
            java_override: None,
        };
        let json = serde_json::to_string(&spec).unwrap();
        let back: ServerSpec = serde_json::from_str(&json).unwrap();
        assert_eq!(back.server_type, ServerType::Paper);
        assert!(!back.eula_accepted);
    }

    #[tokio::test]
    async fn eula_gate_blocks_start() {
        let root = std::env::temp_dir().join(format!("onyx-srv-{}", uuid::Uuid::new_v4()));
        std::fs::create_dir_all(root.join("servers")).unwrap();
        let store = std::sync::Arc::new(onyx_versions::GameStore::new(onyx_core::OnyxPaths::new(
            root.join("data"),
        )));
        let mgr = ServerManager::new(root.join("servers"), store);
        let spec = ServerSpec {
            id: "t1".into(),
            name: "T".into(),
            mc_version: "1.21.6".into(),
            server_type: ServerType::Vanilla,
            loader_version: None,
            ram_mb: 1024,
            max_players: 20,
            port: 25565,
            eula_accepted: false,
            java_override: None,
        };
        onyx_core::util::write_json(&mgr.spec_path("t1"), &spec).unwrap();
        let err = mgr.start("t1", std::path::Path::new("java.exe")).await;
        assert!(err.is_err(), "EULA gate must block start before acceptance");
        let _ = std::fs::remove_dir_all(&root);
    }
}
