/// Launch session: builds the full process command and runs the game, streaming logs.

use std::path::{Path, PathBuf};

use onyx_core::{OnyxError, OnyxResult};
use onyx_instances::{Instance, LoaderKind};
use onyx_javaruntime::{JavaRuntime, RuntimeManager};
use onyx_versions::profile::OnyxVersionProfile;
use onyx_versions::{GameStore, InstallSide};
use serde::{Deserialize, Serialize};
use tokio_util::sync::CancellationToken;
use tokio::sync::mpsc;

use crate::args::{build_game_arguments, build_jvm_arguments, ArgContext, GcPreset};

/// Account used for the launch (offline or a Microsoft session).
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LaunchAccount {
    pub name: String,
    pub uuid: String,
    /// Empty for offline mode.
    pub access_token: String,
    pub user_type: String, // "msa" | "legacy"
    pub online: bool,
    pub xuid: Option<String>,
    pub skin_url: Option<String>,
}

impl LaunchAccount {
    pub fn offline(name: &str) -> Self {
        Self {
            name: name.to_string(),
            uuid: onyx_core::util::offline_uuid(name).to_string(),
            access_token: String::new(),
            user_type: "legacy".into(),
            online: false,
            xuid: None,
            skin_url: None,
        }
    }
}

/// Everything needed to start the game.
#[derive(Debug, Clone)]
pub struct LaunchPlan {
    pub instance: Instance,
    pub account: LaunchAccount,
    pub version_id: String,
    /// Actual installed effective version (loader profile id when modded).
    pub effective_version_id: String,
    pub java: JavaRuntime,
    pub classpath: Vec<PathBuf>,
    pub natives_dir: PathBuf,
    pub assets_root: PathBuf,
    pub asset_index_name: String,
    pub logging_config: Option<PathBuf>,
    pub main_class: String,
    pub version_type: String,
    pub jvm_extra: Vec<String>,
    /// Where the instance directories live (carried so the command builder
    /// never re-detects global paths).
    pub instances_root: PathBuf,
    /// The version's OWN argument templates (from its official JSON), so every
    /// Minecraft version launches exactly the way it declares.
    pub game_args_template: onyx_versions::version::Arguments,
}

/// Events emitted while the game runs.
#[derive(Debug, Clone, Serialize)]
pub enum GameEvent {
    Started,
    Log { line: String },
    Exited { code: i32 },
    Crashed { reason: String },
}

/// Build the LaunchPlan for an instance (installs the version when missing).
pub async fn prepare_launch(
    store: &GameStore,
    runtime_manager: &RuntimeManager,
    adoptium: &onyx_javaruntime::AdoptiumProvisioner,
    instance: &Instance,
    account: LaunchAccount,
    progress: Option<onyx_download::ProgressFn>,
    cancel: &onyx_download::CancelToken,
) -> OnyxResult<LaunchPlan> {
    // 1. Effective version id. Vanilla runs the official version directly.
    //    Fabric is the supported modded loader: resolve a loader build and
    //    install its profile on top of the same verified vanilla data.
    //    Legacy "onyx" instances are migrated to Fabric on launch.
    let fabric_loader = if matches!(instance.loader, LoaderKind::Fabric | LoaderKind::Onyx) {
        let pinned = instance
            .loader_version
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty());
        Some(match pinned {
            Some(v) => v.to_string(),
            None => {
                onyx_versions::fabric::latest_stable_loader(&store.http, &instance.mc_version).await?
            }
        })
    } else {
        None
    };
    let (effective_version_id, version_type) = match instance.loader {
        LoaderKind::Vanilla => (instance.mc_version.clone(), "release".to_string()),
        LoaderKind::Fabric | LoaderKind::Onyx => (
            onyx_versions::fabric::version_id(
                &instance.mc_version,
                fabric_loader.as_deref().unwrap_or_default(),
            ),
            "fabric".into(),
        ),
        LoaderKind::Quilt | LoaderKind::Forge | LoaderKind::NeoForge => {
            return Err(OnyxError::SetupNeeded(
                "Quilt/Forge/NeoForge غير مدعومة في ONYX — المدعوم: Fabric أو Vanilla".into(),
            ));
        }
    };

    // 2. Install the effective version (vanilla side; loader profiles install their own libs).
    let installed = match (instance.loader, fabric_loader.as_deref()) {
        (LoaderKind::Fabric | LoaderKind::Onyx, Some(loader)) => {
            store
                .ensure_fabric_installed(
                    &instance.mc_version,
                    loader,
                    InstallSide::Client,
                    progress,
                    cancel,
                )
                .await?
        }
        _ => {
            store
                .ensure_installed(&effective_version_id, InstallSide::Client, progress, cancel)
                .await?
        }
    };

    // 3. Load the profile for classpath building.
    let profile_path = installed
        .version_dir
        .join("onyx-profile.json");
    let profile = OnyxVersionProfile::load(&profile_path)
        .ok_or_else(|| OnyxError::NotFound(format!("profile missing for {effective_version_id}")))?;

    // 4. Java runtime: instance override → version JSON major → version rules → provision.
    //    (old version JSONs carry no javaVersion: fall back to the era rules, never a blind 21)
    let required_major = installed
        .java_major
        .or_else(|| Some(onyx_javaruntime::rules::JavaRules::default().major_for(&instance.mc_version)));
    let java = resolve_java(runtime_manager, adoptium, instance, required_major, cancel).await?;

    // 5. Classpath: libraries + client jar (+ ONYX loader bootstrap for onyx).
    let mut classpath: Vec<PathBuf> = profile
        .libraries
        .iter()
        .map(|a| store.paths.libraries().join(&a.path))
        .filter(|p| p.exists())
        .collect();
    if let Some(client_jar) = &installed.client_jar {
        classpath.push(client_jar.clone());
    }

    let natives_dir = store.paths.libraries().join("natives").join(&effective_version_id);
    let assets_root = store.paths.assets();

    let version_arguments = load_version_arguments(&installed.version_dir, &effective_version_id);

    Ok(LaunchPlan {
        instance: instance.clone(),
        account,
        version_id: instance.mc_version.clone(),
        effective_version_id: effective_version_id.clone(),
        java,
        classpath,
        natives_dir,
        assets_root,
        asset_index_name: installed.asset_index_id.unwrap_or_else(|| "legacy".into()),
        logging_config: profile
            .logging_config
            .as_ref()
            .map(|l| store.paths.assets().join("log_configs").join(&l.id))
            .filter(|p| p.exists()),
        main_class: profile.main_class.clone(),
        version_type,
        jvm_extra: Vec::new(),
        instances_root: store.paths.instances(),
        game_args_template: version_arguments,
    })
}

/// Read the version's own argument templates from its saved JSON.
fn load_version_arguments(
    version_dir: &std::path::Path,
    effective_version_id: &str,
) -> onyx_versions::version::Arguments {
    let path = version_dir.join(format!("{effective_version_id}.json"));
    if let Ok(text) = std::fs::read_to_string(&path) {
        if let Ok(json) = serde_json::from_str::<onyx_versions::version::VersionJson>(&text) {
            return onyx_versions::version::Arguments {
                game: json.arguments.game,
                jvm: json.arguments.jvm,
                minecraft_arguments: json.minecraft_arguments,
            };
        }
    }
    onyx_versions::version::Arguments::default()
}

async fn resolve_java(
    runtime_manager: &RuntimeManager,
    adoptium: &onyx_javaruntime::AdoptiumProvisioner,
    instance: &Instance,
    required_major: Option<u32>,
    cancel: &onyx_download::CancelToken,
) -> OnyxResult<JavaRuntime> {
    // Manual override always wins.
    if let Some(override_path) = &instance.java_override {
        let exe = PathBuf::from(override_path);
        if !exe.exists() {
            return Err(OnyxError::InvalidData(format!(
                "java override path does not exist: {}",
                exe.display()
            )));
        }
        return JavaRuntime::probe(exe)
            .await
            .ok_or_else(|| OnyxError::InvalidData("java override could not be probed".into()));
    }

    let major = required_major.unwrap_or_else(|| {
        onyx_javaruntime::rules::JavaRules::default().major_for(&instance.mc_version)
    });
    if let Some(rt) = runtime_manager.find_major(major).await {
        return Ok(rt);
    }
    // Provision via Adoptium.
    let exe = adoptium.ensure_runtime(major, None, cancel).await?;
    JavaRuntime::probe(exe)
        .await
        .ok_or_else(|| OnyxError::InvalidData("provisioned runtime failed to probe".into()))
}

impl LaunchPlan {
    /// Full java command line for this plan.
    pub fn command_line(&self) -> OnyxResult<Vec<String>> {
        let classpath = join_classpath(&self.classpath);
        let version_json = self.version_json_for_args();
        let game_dir = self.instance.dir(&self.instances_root).join("game");
        let gc = gc_for(self.instance.ram_mb);
        let jvm = build_jvm_arguments(
            &version_json,
            onyx_versions::install::os_name(),
            if cfg!(target_pointer_width = "64") { 64 } else { 32 },
            &classpath,
            &self.natives_dir.to_string_lossy(),
            gc,
            self.java.major,
            self.instance.ram_mb,
            &self.jvm_extra,
        );

        let ctx = ArgContext {
            auth_player_name: self.account.name.clone(),
            version_name: self.version_id.clone(),
            game_directory: game_dir.to_string_lossy().into_owned(),
            assets_root: self.assets_root.to_string_lossy().into_owned(),
            assets_index_name: self.asset_index_name.clone(),
            auth_uuid: self.account.uuid.clone(),
            auth_access_token: if self.account.access_token.is_empty() {
                "0".to_string()
            } else {
                self.account.access_token.clone()
            },
            user_type: self.account.user_type.clone(),
            version_type: self.version_type.clone(),
            resolution_width: Some(self.instance.width),
            resolution_height: Some(self.instance.height),
            natives_directory: self.natives_dir.to_string_lossy().into_owned(),
            launcher_name: "ONYX".into(),
            launcher_version: onyx_core::APP_VERSION.into(),
            classpath: classpath.clone(),
            quick_play: None,
            auth_xuid: self.account.xuid.clone().unwrap_or_else(|| "0".into()),
            clientid: self.account.xuid.clone().unwrap_or_else(|| "0".into()),
            user_properties: "{}".into(),
            // Legacy "token:<access token>:<uuid>" session format (pre-1.6).
            auth_session: format!(
                "token:{}:{}",
                if self.account.access_token.is_empty() { "0" } else { &self.account.access_token },
                self.account.uuid
            ),
        };

        let game_args = build_game_arguments(
            &version_json,
            onyx_versions::install::os_name(),
            if cfg!(target_pointer_width = "64") { 64 } else { 32 },
            &ctx,
            &self.instance.extra_game_args,
        );

        let mut cmd = vec![self.java.java_exe.to_string_lossy().into_owned()];
        cmd.extend(jvm);
        if let Some(logging) = &self.logging_config {
            cmd.push(format!("-Dlog4j.configurationFile={}", logging.display()));
        }
        cmd.push(self.main_class_for_launch());
        cmd.extend(game_args);
        Ok(cmd)
    }

    pub fn main_class_for_launch(&self) -> String {
        self.main_class.clone()
    }

    /// Run the game and stream events until exit.
    pub async fn run(
        &self,
        working_dir: &Path,
        events: mpsc::Sender<GameEvent>,
        cancel: CancellationToken,
    ) -> OnyxResult<()> {
        let cmd = self.command_line()?;
        let (program, args) = cmd.split_first().ok_or_else(|| OnyxError::Launch("empty command".into()))?;

        // Spawn with std::process (the most reliable child-stdio path on Windows).
        // The child is waited on in a blocking thread; killing happens via PID.
        let mut child = {
            let mut command = std::process::Command::new(program);
            command
                .args(args)
                .current_dir(working_dir)
                .stdout(std::process::Stdio::piped())
                .stderr(std::process::Stdio::piped())
                .stdin(std::process::Stdio::null());
            #[cfg(windows)]
            {
                // CREATE_NO_WINDOW keeps the game console hidden while ONYX owns IO.
                use std::os::windows::process::CommandExt;
                command.creation_flags(0x0800_0000);
            }
            command
                .spawn()
                .map_err(|e| OnyxError::Launch(e.to_string()))?
        };

        let _ = events.send(GameEvent::Started).await;
        // Log file for diagnostics (stdout + stderr both land here).
        let log_path = working_dir.join("logs").join("onyx-game.log");
        let _ = tokio::fs::create_dir_all(working_dir.join("logs")).await;

        // Read the child's pipes with dedicated BLOCKING threads + a std channel:
        // the most reliable path on Windows (async child-pipe reads can stall with
        // game processes that take over their own stdout).
        let (line_tx, line_rx) = std::sync::mpsc::channel::<String>();
        let mut reader_threads = Vec::new();
        if let Some(out) = child.stdout.take() {
            let tx = line_tx.clone();
            reader_threads.push(std::thread::spawn(move || {
                use std::io::BufRead;
                let reader = std::io::BufReader::new(out);
                for line in reader.lines() {
                    match line {
                        Ok(l) => {
                            if tx.send(l).is_err() {
                                break;
                            }
                        }
                        Err(_) => break,
                    }
                }
            }));
        }
        if let Some(err) = child.stderr.take() {
            let tx = line_tx.clone();
            reader_threads.push(std::thread::spawn(move || {
                use std::io::BufRead;
                let reader = std::io::BufReader::new(err);
                for line in reader.lines() {
                    match line {
                        Ok(l) => {
                            if tx.send(l).is_err() {
                                break;
                            }
                        }
                        Err(_) => break,
                    }
                }
            }));
        }
        drop(line_tx);

        // Forward lines to the event channel + log file from an async task.
        let forward_events = events.clone();
        let mut tasks: Vec<tokio::task::JoinHandle<()>> = Vec::new();
        tasks.push(tokio::spawn(async move {
            use tokio::io::AsyncWriteExt;
            let mut log = tokio::fs::OpenOptions::new()
                .create(true)
                .append(true)
                .open(&log_path)
                .await
                .ok();
            for line in line_rx {
                if let Some(f) = log.as_mut() {
                    let _ = f.write_all(line.as_bytes()).await;
                    let _ = f.write_all(b"\n").await;
                }
                if forward_events.send(GameEvent::Log { line }).await.is_err() {
                    break;
                }
            }
        }));

        // Kill on external cancellation.
        let pid = child.id();
        let killer = tokio::spawn(async move {
            cancel.cancelled().await;
            {
                #[cfg(windows)]
                let _ = tokio::process::Command::new("taskkill")
                    .args(["/PID", &pid.to_string(), "/F", "/T"])
                    .output()
                    .await;
                #[cfg(not(windows))]
                {
                    let _ = tokio::process::Command::new("kill")
                        .arg(pid.to_string())
                        .output()
                        .await;
                }
            }
        });

        // Blocking wait on a dedicated thread (std child); readers keep draining.
        let wait_handle = tokio::task::spawn_blocking(move || child.wait());
        let status = wait_handle
            .await
            .map_err(|e| OnyxError::Launch(e.to_string()))?
            .map_err(|e| OnyxError::Launch(e.to_string()))?;
        for t in tasks {
            let _ = t.await;
        }
        let _ = killer.abort();

        let code = status.code().unwrap_or(-1);
        if code != 0 {
            let _ = events
                .send(GameEvent::Crashed {
                    reason: format!("process exited with code {code}"),
                })
                .await;
        }
        let _ = events.send(GameEvent::Exited { code }).await;
        Ok(())
    }
}

fn join_classpath(paths: &[PathBuf]) -> String {
    // Java's classpath separator: ';' on Windows, ':' elsewhere.
    let sep = if cfg!(windows) { ";" } else { ":" };
    paths
        .iter()
        .map(|p| p.to_string_lossy())
        .collect::<Vec<_>>()
        .join(sep)
}

fn gc_for(ram_mb: u32) -> GcPreset {
    match ram_mb {
        0..=2048 => GcPreset::Potato,
        2049..=4096 => GcPreset::Low,
        4097..=8192 => GcPreset::Balanced,
        8193..=16384 => GcPreset::High,
        _ => GcPreset::Ultra,
    }
}

impl LaunchPlan {
    fn version_json_for_args(&self) -> onyx_versions::version::VersionJson {
        onyx_versions::version::VersionJson {
            id: self.version_id.clone(),
            version_type: self.version_type.clone(),
            main_class: self.main_class.clone(),
            arguments: self.game_args_template.clone(),
            minecraft_arguments: self.game_args_template.minecraft_arguments.clone(),
            ..Default::default()
        }
    }
}

/// GameSession convenience wrapper.
pub struct GameSession {
    pub plan: LaunchPlan,
    cancel: CancellationToken,
}

impl GameSession {
    /// Wrap a prepared plan in a controllable session.
    pub fn new(plan: LaunchPlan) -> Self {
        Self {
            plan,
            cancel: CancellationToken::new(),
        }
    }

    /// Start the game; returns a receiver of live events (logs, exit, crash).
    pub async fn start(&self, working_dir: &Path) -> OnyxResult<mpsc::Receiver<GameEvent>> {
        let (tx, rx) = mpsc::channel(512);
        let workdir = working_dir.to_path_buf();
        let cancel = self.cancel.clone();
        let plan = self.plan.clone();
        tokio::spawn(async move {
            if let Err(e) = plan.run(&workdir, tx, cancel).await {
                tracing::error!("game session error: {e}");
            }
        });
        Ok(rx)
    }

    /// Kill the game process.
    pub fn kill(&self) {
        self.cancel.cancel();
    }
}
