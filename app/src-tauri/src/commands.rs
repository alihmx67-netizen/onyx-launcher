//! ONYX Tauri command surface — every command maps to a real core function.

use std::path::PathBuf;
use std::sync::Arc;

use serde::{Deserialize, Serialize};
use tauri::{AppHandle, Emitter, State};
use tauri_plugin_updater::UpdaterExt;
use tokio::sync::Mutex;

use onyx_auth::microsoft::AuthClient;
use onyx_auth::session_store::{Account, AccountKind, SessionStore};
use onyx_auth::xbox;
use onyx_core::{OnyxError, OnyxPaths};
use onyx_diagnostics::CrashAnalyzer;
use onyx_download::{CancelToken, ExpectedHashes};
use onyx_instances::{Instance, InstanceStore, LoaderKind};
use onyx_javaruntime::{AdoptiumProvisioner, RuntimeManager};
use onyx_launch::pipeline::{self, GameEvent, GameSession, LaunchAccount};
use onyx_modrinth::ModrinthClient;
use onyx_mods::manager::ModManager;
use onyx_mods::metadata::{read_metadata, ModEnvironment};
use onyx_performance::{HardwareInfo, PerfMode, PerfPreset};
use onyx_servers::{ServerManager, ServerSpec, ServerType};
use onyx_store::{StoreClient, DEFAULT_BASE_URL};
use onyx_versions::{GameStore, InstallSide};

/// Shared launcher state.
pub struct AppState {
    pub paths: OnyxPaths,
    pub store: Arc<GameStore>,
    pub runtimes: RuntimeManager,
    #[allow(dead_code)]
    pub adoptium: AdoptiumProvisioner,
    pub instances: Mutex<InstanceStore>,
    pub accounts: SessionStore,
    pub servers: ServerManager,
    pub modrinth: ModrinthClient,
    pub settings: Mutex<Settings>,
    /// Serializes Microsoft token refreshes: rotation invalidates the previous
    /// refresh token, so the Play-page check and the launch path must never
    /// refresh the same account concurrently.
    pub auth_lock: Mutex<()>,
    pub session: Mutex<Option<Arc<GameSession>>>,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct Settings {
    #[serde(default)]
    pub values: std::collections::BTreeMap<String, serde_json::Value>,
}

impl Settings {
    pub fn load(path: &std::path::Path) -> Self {
        onyx_core::util::read_json::<Settings>(path).unwrap_or_default()
    }
    pub fn save(&self, path: &std::path::Path) {
        let _ = onyx_core::util::write_json(path, self);
    }
}

pub fn init_state() -> AppState {
    let paths = OnyxPaths::detect();
    let _ = paths.ensure_all();
    let store = Arc::new(GameStore::new(paths.clone()));
    let runtimes = RuntimeManager::new(paths.runtimes());
    let adoptium = AdoptiumProvisioner::new(paths.runtimes(), store.http.clone());
    let instances = InstanceStore::open(&paths.data().join("instances.db"), &paths.instances())
        .expect("instances db");
    let accounts = SessionStore::new(paths.data().join("accounts.json"));
    let servers = ServerManager::new(paths.servers(), store.clone());
    let modrinth = ModrinthClient::new(store.http.clone(), paths.launcher_cache());
    let settings = Settings::load(&paths.data().join("settings.json"));
    let _ = instances.list();
    AppState {
        paths,
        store,
        runtimes,
        adoptium,
        instances: Mutex::new(instances),
        accounts,
        servers,
        modrinth,
        settings: Mutex::new(settings),
        auth_lock: Mutex::new(()),
        session: Mutex::new(None),
    }
}

type OnyxResult<T> = Result<T, String>;

fn err_string<E: std::fmt::Display>(e: E) -> String {
    e.to_string()
}

// ---------- app / settings ----------

#[tauri::command(rename_all = "snake_case")]
pub async fn app_info(state: State<'_, AppState>) -> OnyxResult<serde_json::Value> {
    Ok(serde_json::json!({
        "version": onyx_core::APP_VERSION,
        "os": std::env::consts::OS,
        "data_dir": state.paths.home.display().to_string(),
    }))
}

#[tauri::command(rename_all = "snake_case")]
pub async fn settings_get(state: State<'_, AppState>) -> OnyxResult<serde_json::Value> {
    let settings = state.settings.lock().await;
    // The UI reads settings as a flat map (lang, theme, ui_scale, ...).
    Ok(serde_json::to_value(&settings.values).unwrap_or_default())
}

#[tauri::command(rename_all = "snake_case")]
pub async fn settings_set(
    state: State<'_, AppState>,
    updates: std::collections::BTreeMap<String, serde_json::Value>,
) -> OnyxResult<serde_json::Value> {
    for (key, value) in &updates {
        if matches!(
            key.as_str(),
            "update_feed_url" | "mods_catalog_url" | "onyx_api_url"
        ) {
            if let Some(raw) = value.as_str().map(str::trim).filter(|v| !v.is_empty()) {
                check_remote_url(raw, key)?;
            }
        }
        if key == "onyx_api_key" {
            if value.as_str().map(str::len).unwrap_or(0) > 512 {
                return Err("مفتاح ONYX API أطول من المسموح".into());
            }
        }
    }
    let mut settings = state.settings.lock().await;
    for (k, v) in updates {
        settings.values.insert(k, v);
    }
    let path = state.paths.data().join("settings.json");
    settings.save(&path);
    Ok(serde_json::json!({ "ok": true }))
}

// ---------- auto-update (Tauri updater, signed feed) ----------

const UPDATE_FEED_SETTING: &str = "update_feed_url";

/// Resolve the update feed. Priority: ONYX_UPDATE_URL (env) → user setting →
/// compile-time ONYX_UPDATE_URL. An empty value means "this build has no feed
/// configured yet", and the launcher stays silent instead of showing a fake
/// update prompt.
async fn update_feed_url(state: &AppState) -> String {
    if let Ok(value) = std::env::var("ONYX_UPDATE_URL") {
        let value = value.trim().to_string();
        if !value.is_empty() {
            return value;
        }
    }
    let from_settings = {
        let settings = state.settings.lock().await;
        settings
            .values
            .get(UPDATE_FEED_SETTING)
            .and_then(|v| v.as_str())
            .map(str::trim)
            .filter(|v| !v.is_empty())
            .map(String::from)
    };
    if let Some(value) = from_settings {
        return value;
    }
    option_env!("ONYX_UPDATE_URL")
        .unwrap_or_default()
        .trim()
        .to_string()
}

fn build_updater(app: &AppHandle, feed: &str) -> OnyxResult<tauri_plugin_updater::Updater> {
    let endpoint = url::Url::parse(feed)
        .map_err(|e| format!("رابط تحديث غير صالح ({feed}): {e}"))?;
    app.updater_builder()
        .endpoints(vec![endpoint])
        .map_err(err_string)?
        .timeout(std::time::Duration::from_secs(30))
        .build()
        .map_err(err_string)
}

/// Owner-only: point this installation at a signed update feed.
#[tauri::command(rename_all = "snake_case")]
pub async fn update_feed_set(
    state: State<'_, AppState>,
    feed_url: String,
) -> OnyxResult<serde_json::Value> {
    let feed = feed_url.trim().to_string();
    if !feed.is_empty() {
        let parsed = url::Url::parse(&feed)
            .map_err(|e| format!("رابط تحديث غير صالح: {e}"))?;
        match parsed.scheme() {
            "https" | "http" => {}
            other => return Err(format!("بروتوكول غير مدعوم: {other}")),
        }
    }
    let mut settings = state.settings.lock().await;
    settings.values.insert(
        UPDATE_FEED_SETTING.into(),
        serde_json::Value::String(feed.clone()),
    );
    settings.save(&state.paths.data().join("settings.json"));
    Ok(serde_json::json!({ "ok": true, "feed_url": feed }))
}

/// Is a signed update published for this build? Never returns an error just
/// because no feed is configured — that is a normal state, not a failure.
#[tauri::command(rename_all = "snake_case")]
pub async fn update_check(
    app: AppHandle,
    state: State<'_, AppState>,
) -> OnyxResult<serde_json::Value> {
    let current_version = app.package_info().version.to_string();
    let feed = update_feed_url(&state).await;
    if feed.is_empty() {
        return Ok(serde_json::json!({
            "configured": false,
            "available": false,
            "current_version": current_version,
        }));
    }
    tracing::info!("update check: feed={feed}");
    let updater = build_updater(&app, &feed)?;
    let check = tokio::time::timeout(
        std::time::Duration::from_secs(45),
        updater.check(),
    )
    .await;
    match check {
        Err(_) => {
            tracing::warn!("update check timed out after 45s");
            Err("انتهت مهلة فحص التحديث — تحقق من اتصالك ثم أعد المحاولة".into())
        }
        Ok(Ok(Some(update))) => {
            tracing::info!(
                "update available: {} -> {} ({})",
                update.current_version,
                update.version,
                update.target
            );
            Ok(serde_json::json!({
                "configured": true,
                "available": true,
                "current_version": update.current_version,
                "version": update.version,
                "notes": update.body,
                "date": update.date.map(|d| d.unix_timestamp()),
            }))
        }
        Ok(Ok(None)) => {
            tracing::info!("no update available (current {current_version})");
            Ok(serde_json::json!({
                "configured": true,
                "available": false,
                "current_version": current_version,
            }))
        }
        Ok(Err(e)) => {
            tracing::warn!("update check failed: {e}");
            Err(err_string(e))
        }
    }
}

/// Download the signed update, verify it, launch the NSIS installer and exit
/// so the installer can replace this executable. The installer relaunches the
/// new build when it finishes.
#[tauri::command(rename_all = "snake_case")]
pub async fn update_install(
    app: AppHandle,
    state: State<'_, AppState>,
) -> OnyxResult<serde_json::Value> {
    let feed = update_feed_url(&state).await;
    if feed.is_empty() {
        return Err("لم يُضبط رابط التحديث في هذا الإصدار".into());
    }
    let updater = build_updater(&app, &feed)?;
    let update = updater
        .check()
        .await
        .map_err(err_string)?
        .ok_or_else(|| "لا يوجد تحديث أحدث من النسخة الحالية".to_string())?;

    let handle = app.clone();
    let mut downloaded: u64 = 0;
    let mut last_emit = std::time::Instant::now();
    tracing::info!("update install: downloading {}", update.version);
    let install_result = update
        .download_and_install(
            move |chunk_length, content_length| {
                downloaded = downloaded.saturating_add(chunk_length as u64);
                if last_emit.elapsed().as_millis() >= 120 {
                    last_emit = std::time::Instant::now();
                    let _ = handle.emit(
                        "update-progress",
                        serde_json::json!({
                            "downloaded": downloaded,
                            "total": content_length,
                        }),
                    );
                }
            },
            || {},
        )
        .await;
    if let Err(e) = install_result {
        tracing::warn!("update install failed: {e}");
        return Err(err_string(e));
    }
    tracing::info!("update installed; exiting for installer relaunch");

    let _ = app.emit("update-installed", serde_json::json!({}));
    // Let the frontend paint the final state, then release the exe lock.
    tokio::time::sleep(std::time::Duration::from_millis(700)).await;
    app.exit(0);
    Ok(serde_json::json!({ "ok": true }))
}

// ---------- versions ----------

#[tauri::command(rename_all = "snake_case")]
pub async fn versions_list(state: State<'_, AppState>, force: bool) -> OnyxResult<Vec<serde_json::Value>> {
    let manifest = state
        .store
        .manifest(force)
        .await
        .map_err(err_string)?;
    Ok(manifest
        .versions
        .iter()
        .map(|v| {
            serde_json::json!({
                "id": v.id,
                "type": v.version_type,
                "release_time": v.release_time,
            })
        })
        .collect())
}

#[tauri::command(rename_all = "snake_case")]
pub async fn versions_installed(state: State<'_, AppState>) -> OnyxResult<Vec<serde_json::Value>> {
    let mut out = Vec::new();
    let dir = state.paths.versions();
    if let Ok(entries) = std::fs::read_dir(&dir) {
        for entry in entries.flatten() {
            let profile = entry.path().join("onyx-profile.json");
            if profile.exists() {
                let java_major = onyx_versions::profile::OnyxVersionProfile::load(&profile)
                    .and_then(|p| p.java_major);
                out.push(serde_json::json!({
                    "id": entry.file_name().to_string_lossy(),
                    "java_major": java_major,
                }));
            }
        }
    }
    Ok(out)
}

#[tauri::command(rename_all = "snake_case")]
pub async fn versions_install(app: AppHandle, state: State<'_, AppState>, id: String) -> OnyxResult<serde_json::Value> {
    let store = state.store.clone();
    let cancel = onyx_download::CancelToken::new();
    let handle = app.clone();
    let progress: onyx_download::ProgressFn = Arc::new(move |p| {
        let _ = handle.emit("download-progress", p);
    });
    tokio::task::spawn_blocking(move || {
        let rt = tokio::runtime::Builder::new_current_thread().enable_all().build().unwrap();
        rt.block_on(store.install_version(&id, InstallSide::Client, Some(progress), &cancel))
            .map_err(err_string)?;
        Ok::<(), String>(())
    })
    .await
    .map_err(|e| err_string(e))??;
    Ok(serde_json::json!({ "ok": true }))
}

// ---------- java ----------

#[tauri::command(rename_all = "snake_case")]
pub async fn java_list(state: State<'_, AppState>) -> OnyxResult<Vec<serde_json::Value>> {
    let runtimes = state.runtimes.detect_all().await;
    let runtimes_dir = state.paths.runtimes();
    Ok(runtimes
        .iter()
        .map(|rt| {
            let managed = rt.java_exe.starts_with(&runtimes_dir);
            serde_json::json!({
                "java_exe": rt.java_exe.display().to_string(),
                "home": rt.home.display().to_string(),
                "major": rt.major,
                "full_version": rt.full_version,
                "vendor": rt.vendor,
                "managed": managed,
            })
        })
        .collect())
}

#[tauri::command(rename_all = "snake_case")]
pub async fn java_install(app: AppHandle, state: State<'_, AppState>, major: u32) -> OnyxResult<serde_json::Value> {
    let adoptium = AdoptiumProvisioner::new(state.paths.runtimes(), state.store.http.clone());
    let handle = app.clone();
    let progress: onyx_download::ProgressFn = Arc::new(move |p| {
        let _ = handle.emit("download-progress", p);
    });
    let cancel = onyx_download::CancelToken::new();
    adoptium
        .ensure_runtime(major, Some(progress), &cancel)
        .await
        .map_err(err_string)?;
    Ok(serde_json::json!({ "ok": true }))
}

// ---------- instances ----------

fn instance_json(instance: &Instance) -> serde_json::Value {
    serde_json::to_value(instance).unwrap_or_default()
}

#[tauri::command(rename_all = "snake_case")]
pub async fn instances_list(state: State<'_, AppState>) -> OnyxResult<Vec<serde_json::Value>> {
    let store = state.instances.lock().await;
    let mut list = store.list_recent().map_err(err_string)?;
    // ONYX Native was removed. Existing records are migrated to Fabric and
    // the old client jar is retired so Fabric never tries to load it.
    for instance in &mut list {
        if instance.loader == LoaderKind::Onyx {
            instance.loader = LoaderKind::Fabric;
            if instance
                .loader_version
                .as_deref()
                .map(str::trim)
                .filter(|v| !v.is_empty())
                .is_none()
            {
                instance.loader_version = None;
            }
            if let Err(e) = store.update(instance) {
                tracing::warn!("failed to migrate instance {} to Fabric: {e}", instance.id);
            }
            let root = instance.dir(&state.paths.instances());
            for name in ["onyx-client.jar", "onyx-client.jar.disabled"] {
                let stale = root.join("mods").join(name);
                if stale.exists() {
                    let trash = root.join(".onyx-trash");
                    match onyx_core::util::move_to_trash(&stale, &trash) {
                        Ok(_) => tracing::info!("retired legacy {name} from {}", instance.name),
                        Err(e) => tracing::warn!("could not retire {name}: {e}"),
                    }
                }
            }
        }
    }
    Ok(list.iter().map(instance_json).collect())
}

#[tauri::command(rename_all = "snake_case")]
pub async fn instances_create(
    state: State<'_, AppState>,
    name: String,
    mc_version: String,
    loader: String,
    loader_version: Option<String>,
) -> OnyxResult<serde_json::Value> {
    // Fabric is the supported modded loader (and the default). Vanilla stays
    // available for unmodded play. Legacy "onyx" values are accepted as Fabric
    // so old instances/automation keep working without the removed loader.
    let normalized = loader.to_ascii_lowercase();
    let kind = match normalized.as_str() {
        "" | "fabric" | "onyx" | "onyx native" | "onyx_native" => LoaderKind::Fabric,
        "vanilla" => LoaderKind::Vanilla,
        other => {
            return Err(format!(
                "محمّل '{other}' غير مدعوم — المتاح: Fabric (افتراضي) أو Vanilla"
            ));
        }
    };
    let mut instance = Instance::new(name, mc_version, kind);
    if kind == LoaderKind::Fabric {
        // Resolve/pin the loader build now so the instance is reproducible and
        // the UI can show exactly which Fabric version it runs.
        let pinned = loader_version
            .as_deref()
            .map(str::trim)
            .filter(|s| !s.is_empty());
        let resolved = match pinned {
            Some(v) => {
                let available = onyx_versions::fabric::loader_versions(
                    &state.store.http,
                    &instance.mc_version,
                )
                .await
                .map_err(err_string)?;
                if !available.iter().any(|(version, _)| version == v) {
                    return Err(format!(
                        "إصدار Fabric {v} غير متاح لـ Minecraft {}",
                        instance.mc_version
                    ));
                }
                v.to_string()
            }
            None => onyx_versions::fabric::latest_stable_loader(
                &state.store.http,
                &instance.mc_version,
            )
            .await
            .map_err(err_string)?,
        };
        instance.loader_version = Some(resolved);
    } else {
        instance.loader_version = loader_version;
    }
    let store = state.instances.lock().await;
    let created = store.add(instance).map_err(err_string)?;
    Ok(instance_json(&created))
}

/// Available Fabric loader builds for a Minecraft version (optional loader UI).
#[tauri::command(rename_all = "snake_case")]
pub async fn fabric_versions_list(
    state: State<'_, AppState>,
    mc_version: String,
) -> OnyxResult<Vec<serde_json::Value>> {
    let versions = onyx_versions::fabric::loader_versions(&state.store.http, &mc_version)
        .await
        .map_err(err_string)?;
    Ok(versions
        .into_iter()
        .map(|(version, stable)| serde_json::json!({ "version": version, "stable": stable }))
        .collect())
}

#[tauri::command(rename_all = "snake_case")]
pub async fn instances_delete(state: State<'_, AppState>, id: String) -> OnyxResult<()> {
    let store = state.instances.lock().await;
    store.delete(&id).map_err(err_string)
}

#[tauri::command(rename_all = "snake_case")]
pub async fn instances_clone(
    state: State<'_, AppState>,
    id: String,
    new_name: String,
) -> OnyxResult<serde_json::Value> {
    let store = state.instances.lock().await;
    let cloned = store.clone_instance(&id, &new_name).map_err(err_string)?;
    Ok(instance_json(&cloned))
}

#[tauri::command(rename_all = "snake_case")]
pub async fn instances_update(state: State<'_, AppState>, instance: Instance) -> OnyxResult<()> {
    let store = state.instances.lock().await;
    store.update(&instance).map_err(err_string)
}

#[tauri::command(rename_all = "snake_case")]
pub async fn instances_export(state: State<'_, AppState>, id: String) -> OnyxResult<serde_json::Value> {
    let store = state.instances.lock().await;
    let dir = state.paths.data();
    let _ = std::fs::create_dir_all(dir.join("exports"));
    let out = dir.join("exports").join(format!("{id}-export.zip"));
    store.export_zip(&id, &out).map_err(err_string)?;
    Ok(serde_json::json!({ "path": out.display().to_string() }))
}

#[tauri::command(rename_all = "snake_case")]
pub async fn instances_import(state: State<'_, AppState>, path: String) -> OnyxResult<serde_json::Value> {
    let store = state.instances.lock().await;
    let imported = store.import_zip(&PathBuf::from(path)).map_err(err_string)?;
    Ok(instance_json(&imported))
}

#[tauri::command(rename_all = "snake_case")]
pub async fn instances_backup(
    state: State<'_, AppState>,
    id: String,
    note: String,
) -> OnyxResult<serde_json::Value> {
    let store = state.instances.lock().await;
    let path = store.backup(&id, &note).map_err(err_string)?;
    Ok(serde_json::json!({ "path": path.display().to_string() }))
}

#[tauri::command(rename_all = "snake_case")]
pub async fn instances_restore(state: State<'_, AppState>, id: String) -> OnyxResult<serde_json::Value> {
    let store = state.instances.lock().await;
    let path = store.restore_latest_backup(&id).map_err(err_string)?;
    Ok(serde_json::json!({ "path": path.display().to_string() }))
}

// ---------- launch ----------

#[tauri::command(rename_all = "snake_case")]
pub async fn launch_instance(
    app: AppHandle,
    state: State<'_, AppState>,
    id: String,
    account_name: Option<String>,
) -> OnyxResult<bool> {
    // Active account or offline fallback.
    let account = match &account_name {
        Some(name) => LaunchAccount::offline(name),
        None => match state.accounts.active() {
            Some(active) => ensure_account_session(&state, active).await?.launch,
            None => LaunchAccount::offline("Player"),
        },
    };

    let instance = {
        let instances = state.instances.lock().await;
        instances.get(&id).map_err(err_string)?
    };
    state
        .instances
        .lock()
        .await
        .mark_played(&id)
        .map_err(err_string)?;

    let runtime_mgr = RuntimeManager::new(state.paths.runtimes());
    let adoptium = AdoptiumProvisioner::new(state.paths.runtimes(), state.store.http.clone());
    let game_dir = instance.dir(&state.paths.instances()).join("game");
    let _ = std::fs::create_dir_all(&game_dir);

    let handle = app.clone();
    let progress: onyx_download::ProgressFn = Arc::new(move |p| {
        let _ = handle.emit("download-progress", p);
    });
    let cancel = onyx_download::CancelToken::new();

    let plan = pipeline::prepare_launch(
        &state.store,
        &runtime_mgr,
        &adoptium,
        &instance,
        account,
        Some(progress),
        &cancel,
    )
    .await
    .map_err(err_string)?;

    let session = Arc::new(GameSession::new(plan));
    let mut events = session.start(&game_dir).await.map_err(err_string)?;

    let emitter = app.clone();
    tokio::spawn(async move {
        while let Some(event) = events.recv().await {
            let payload = match &event {
                GameEvent::Started => serde_json::json!({"type": "started"}),
                GameEvent::Log { line } => serde_json::json!({"type": "log", "line": line}),
                GameEvent::Exited { code } => serde_json::json!({"type": "exited", "code": code}),
                GameEvent::Crashed { reason } => serde_json::json!({"type": "crashed", "reason": reason}),
            };
            let _ = emitter.emit("game-event", payload);
        }
    });

    *state.session.lock().await = Some(session);
    Ok(true)
}

#[tauri::command(rename_all = "snake_case")]
pub async fn launch_cancel(state: State<'_, AppState>) -> OnyxResult<()> {
    if let Some(session) = state.session.lock().await.as_ref() {
        session.kill();
    }
    Ok(())
}

struct AccountSession {
    launch: LaunchAccount,
    /// False only when Microsoft could not be reached to verify the session.
    verified: bool,
    warning: Option<String>,
}

fn active_skin(profile: &onyx_auth::xbox::McProfile) -> Option<String> {
    profile
        .skins
        .iter()
        .find(|s| s.state == "ACTIVE")
        .map(|s| s.url.replacen("http://", "https://", 1))
}

/// True when Microsoft explicitly rejected the stored grant (expired/revoked
/// refresh token, expired Minecraft token, consent withdrawn, …). Transient
/// network failures are *not* treated as a rejection.
fn auth_rejected(err: &OnyxError) -> bool {
    match err {
        OnyxError::HttpStatus { status, .. } => matches!(status, 401 | 403),
        OnyxError::Auth(message) => {
            let lower = message.to_ascii_lowercase();
            lower.contains("invalid_grant")
                || lower.contains("interaction_required")
                || lower.contains("consent_required")
                || lower.contains("invalid_client")
                || lower.contains("unauthorized")
        }
        _ => false,
    }
}

/// Validate a Microsoft account right before launch.
///
/// * refresh token → fresh Microsoft + Xbox + Minecraft tokens (best path),
/// * otherwise verify the cached Minecraft token against Mojang,
/// * if Microsoft rejected the grant, return a clear "sign in again" error,
/// * if the network is down, launch with the cached token (singleplayer keeps
///   working) and report that verification was not possible.
async fn ensure_account_session(
    state: &State<'_, AppState>,
    account: Account,
) -> OnyxResult<AccountSession> {
    // Hold the refresh lock until the new tokens are persisted.
    let _refresh_guard = state.auth_lock.lock().await;
    match account.kind {
        AccountKind::Offline => Ok(AccountSession {
            launch: LaunchAccount::offline(&account.name),
            verified: true,
            warning: None,
        }),
        AccountKind::Microsoft => {
            let tokens_json = state
                .accounts
                .load_tokens(&account.id)
                .map_err(err_string)?
                .ok_or_else(|| {
                    "جلسة Microsoft غير محفوظة على هذا الجهاز — سجّل الدخول من صفحة الحساب.".to_string()
                })?;
            #[derive(Deserialize)]
            struct Tokens {
                #[serde(default)]
                mc_access_token: String,
                #[serde(default)]
                refresh_token: String,
            }
            let tokens: Tokens =
                serde_json::from_str(&tokens_json).map_err(|e| e.to_string())?;
            let mut refresh_err: Option<OnyxError> = None;

            // Fast path: exchange the long-lived refresh token for a fresh
            // Minecraft session. Microsoft rotates the refresh token, so the
            // new one is persisted immediately.
            if !tokens.refresh_token.trim().is_empty() {
                match onyx_auth::live::refresh(&state.store.http, &tokens.refresh_token).await {
                    Ok(fresh) => match onyx_auth::live::complete(&state.store.http, &fresh).await {
                        Ok(profile) => {
                            let skin = profile.skin_url.clone();
                            let updated = serde_json::json!({
                                "mc_access_token": profile.mc_access_token,
                                "refresh_token": profile.refresh_token,
                            });
                            if let Err(e) =
                                state.accounts.store_tokens(&account.id, &updated.to_string())
                            {
                                tracing::warn!("could not persist refreshed tokens: {e}");
                            }
                            let expires_at =
                                chrono::Utc::now() + chrono::Duration::hours(24);
                            let _ = state.accounts.update_profile(
                                &account.id,
                                &profile.name,
                                &profile.uuid,
                                skin.clone(),
                                Some(expires_at),
                            );
                            return Ok(AccountSession {
                                launch: LaunchAccount {
                                    name: profile.name,
                                    uuid: profile.uuid,
                                    access_token: profile.mc_access_token,
                                    user_type: "msa".into(),
                                    online: true,
                                    xuid: None,
                                    skin_url: skin,
                                },
                                verified: true,
                                warning: None,
                            });
                        }
                        Err(e) => refresh_err = Some(e),
                    },
                    Err(e) => refresh_err = Some(e),
                }
            }

            // Fallback: the cached Minecraft token can still be valid even if
            // the refresh token is missing or Microsoft had a hiccup. Verify it
            // with the profile endpoint instead of trusting it blindly.
            if !tokens.mc_access_token.trim().is_empty() {
                match onyx_auth::xbox::profile(&state.store.http, &tokens.mc_access_token).await {
                    Ok(profile) => {
                        let skin = active_skin(&profile);
                        let _ = state.accounts.update_profile(
                            &account.id,
                            &profile.name,
                            &profile.id,
                            skin.clone(),
                            account.mc_token_expires_at,
                        );
                        return Ok(AccountSession {
                            launch: LaunchAccount {
                                name: profile.name,
                                uuid: profile.id,
                                access_token: tokens.mc_access_token,
                                user_type: "msa".into(),
                                online: true,
                                xuid: None,
                                skin_url: skin,
                            },
                            verified: true,
                            warning: None,
                        });
                    }
                    Err(profile_err) => {
                        let refresh_rejected =
                            refresh_err.as_ref().map(auth_rejected).unwrap_or(false);
                        if !auth_rejected(&profile_err) && !refresh_rejected {
                            let refresh_transient = refresh_err
                                .as_ref()
                                .map(|e| e.is_transient())
                                .unwrap_or(false);
                            if refresh_transient || profile_err.is_transient() {
                                return Ok(AccountSession {
                                    launch: LaunchAccount {
                                        name: account.name,
                                        uuid: account.uuid,
                                        access_token: tokens.mc_access_token,
                                        user_type: "msa".into(),
                                        online: true,
                                        xuid: None,
                                        skin_url: account.skin_url,
                                    },
                                    verified: false,
                                    warning: Some(
                                        "تعذر التحقق من الحساب الآن (لا يوجد اتصال بـ Microsoft). سيُستخدم الرمز المحفوظ."
                                            .into(),
                                    ),
                                });
                            }
                        }
                        let reason = refresh_err
                            .map(|e| e.to_string())
                            .unwrap_or_else(|| profile_err.to_string());
                        return Err(format!(
                            "انتهت صلاحية جلسة Microsoft — سجّل الدخول من جديد. ({reason})"
                        ));
                    }
                }
            }

            let reason = refresh_err
                .map(|e| e.to_string())
                .unwrap_or_else(|| "لم يعد رمز الدخول صالحاً".into());
            Err(format!(
                "انتهت صلاحية جلسة Microsoft — سجّل الدخول من جديد. ({reason})"
            ))
        }
    }
}

// ---------- accounts ----------

#[tauri::command(rename_all = "snake_case")]
pub async fn accounts_list(state: State<'_, AppState>) -> OnyxResult<Vec<serde_json::Value>> {
    Ok(state
        .accounts
        .list()
        .iter()
        .map(|a| {
            serde_json::json!({
                "id": a.id,
                "name": a.name,
                "kind": if a.kind == AccountKind::Microsoft { "microsoft" } else { "offline" },
                "skin_url": a.skin_url,
                "active": a.active,
            })
        })
        .collect())
}

/// Validate/refresh a Microsoft account without launching. Called when the
/// Play page opens and when the player switches accounts, so an expired
/// session is surfaced *before* the launch button is pressed.
#[tauri::command(rename_all = "snake_case")]
pub async fn accounts_refresh(
    state: State<'_, AppState>,
    id: Option<String>,
) -> OnyxResult<serde_json::Value> {
    let account = match id.as_deref() {
        Some(id) => state.accounts.get(id),
        None => state.accounts.active(),
    }
    .ok_or_else(|| "لا يوجد حساب لتحديثه".to_string())?;

    if account.kind == AccountKind::Offline {
        return Ok(serde_json::json!({
            "ok": true,
            "kind": "offline",
            "name": account.name,
            "verified": true,
        }));
    }

    match ensure_account_session(&state, account.clone()).await {
        Ok(session) => Ok(serde_json::json!({
            "ok": true,
            "kind": "microsoft",
            "name": session.launch.name,
            "uuid": session.launch.uuid,
            "skin_url": session.launch.skin_url,
            "verified": session.verified,
            "warning": session.warning,
        })),
        Err(error) => Ok(serde_json::json!({
            "ok": false,
            "kind": "microsoft",
            "needs_login": true,
            "name": account.name,
            "error": error,
        })),
    }
}

#[tauri::command(rename_all = "snake_case")]
pub async fn accounts_offline_add(state: State<'_, AppState>, name: String) -> OnyxResult<()> {
    if name.trim().is_empty() {
        return Err("الاسم لا يمكن أن يكون فارغاً".into());
    }
    let account_name = name.clone();
    let account = Account {
        id: onyx_core::util::offline_uuid(&account_name).to_string(),
        name,
        uuid: onyx_core::util::offline_uuid(&account_name).to_string(),
        kind: AccountKind::Offline,
        skin_url: None,
        added_at: chrono::Utc::now(),
        last_used: chrono::Utc::now(),
        ms_refresh_token: None,
        mc_token_expires_at: None,
        active: false,
    };
    state.accounts.add_or_replace(account).map_err(err_string)?;
    Ok(())
}

#[tauri::command(rename_all = "snake_case")]
pub async fn accounts_switch(state: State<'_, AppState>, id: String) -> OnyxResult<()> {
    state.accounts.switch(&id).map_err(err_string)?;
    Ok(())
}

#[tauri::command(rename_all = "snake_case")]
pub async fn accounts_remove(state: State<'_, AppState>, id: String) -> OnyxResult<()> {
    state.accounts.remove(&id).map_err(err_string)
}

#[tauri::command(rename_all = "snake_case")]
pub async fn ms_auth_status() -> OnyxResult<serde_json::Value> {
    // The official Minecraft launcher client id is embedded in ONYX; the
    // device-code flow is no longer needed and must never ask for registration.
    Ok(serde_json::json!({
        "configured": true,
        "method": "launcher",
        "client_id": onyx_auth::live::MOJANG_LAUNCHER_CLIENT_ID,
        "instructions": null
    }))
}

#[tauri::command(rename_all = "snake_case")]
pub async fn ms_auth_start() -> OnyxResult<serde_json::Value> {
    Err("تسجيل الدخول صار عبر طريقة اللانشر الرسمي المدمجة (client id 00000000402b5328) — استخدم زر تسجيل الدخول في صفحة الحساب.".into())
}

#[tauri::command(rename_all = "snake_case")]
pub async fn ms_auth_poll(
    state: State<'_, AppState>,
    device_code: String,
) -> OnyxResult<serde_json::Value> {
    let client_id = resolve_client_id(&state).await;
    if client_id.trim().is_empty() {
        return Err("لم يُضبط معرّف تطبيق Microsoft بعد".into());
    }
    let client = AuthClient::new(state.store.http.clone(), client_id);
    match client.poll_device_code(&device_code, std::time::Duration::from_secs(5)).await {
        Ok(tokens) => {
            // XBL → XSTS → MC services → profile.
            let xbl = xbox::xbl_user_token(&state.store.http, &tokens.access_token)
                .await
                .map_err(err_string)?;
            let xsts = xbox::xsts_token(&state.store.http, &xbl).await.map_err(err_string)?;
            let mc = xbox::minecraft_token(&state.store.http, &xsts)
                .await
                .map_err(err_string)?;
            let profile = xbox::profile(&state.store.http, &mc.access_token)
                .await
                .map_err(err_string)?;

            let account = Account {
                id: profile.id.clone(),
                name: profile.name.clone(),
                uuid: profile.id.clone(),
                kind: AccountKind::Microsoft,
                skin_url: profile
                    .skins
                    .iter()
                    .find(|s| s.state == "ACTIVE")
                    .map(|s| s.url.clone()),
                added_at: chrono::Utc::now(),
                last_used: chrono::Utc::now(),
                ms_refresh_token: Some(tokens.refresh_token.clone()),
                mc_token_expires_at: Some(chrono::Utc::now() + chrono::Duration::seconds(mc.expires_in as i64)),
                active: false,
            };
            // Tokens go to the OS keyring, never to disk.
            let tokens_json = serde_json::json!({
                "mc_access_token": mc.access_token,
                "refresh_token": tokens.refresh_token,
                "xuid": xsts.uhs,
            });
            state
                .accounts
                .store_tokens(&account.id, &tokens_json.to_string())
                .map_err(err_string)?;
            state.accounts.add_or_replace(account).map_err(err_string)?;
            Ok(serde_json::json!({ "ok": true }))
        }
        Err(onyx_auth::microsoft::AuthError::Pending) => {
            Ok(serde_json::json!({ "ok": false, "pending": true }))
        }
        Err(onyx_auth::microsoft::AuthError::Fatal(e)) => {
            Ok(serde_json::json!({ "ok": false, "error": e }))
        }
    }
}

// ---------- mods ----------

#[tauri::command(rename_all = "snake_case")]
pub async fn mods_list(state: State<'_, AppState>, instance_id: String) -> OnyxResult<Vec<serde_json::Value>> {
    let instance = {
        let store = state.instances.lock().await;
        store.get(&instance_id).map_err(err_string)?
    };
    let manager = onyx_mods::manager::ModManager::for_instance(&instance, &state.paths.instances());
    let entries = manager.scan(onyx_mods::metadata::ModEnvironment::Both).map_err(err_string)?;
    Ok(entries
        .iter()
        .map(|e| serde_json::to_value(e).unwrap_or_default())
        .collect())
}

#[tauri::command(rename_all = "snake_case")]
pub async fn mods_toggle(
    state: State<'_, AppState>,
    instance_id: String,
    file_name: String,
    enable: bool,
) -> OnyxResult<()> {
    let instance = {
        let store = state.instances.lock().await;
        store.get(&instance_id).map_err(err_string)?
    };
    let manager = onyx_mods::manager::ModManager::for_instance(&instance, &state.paths.instances());
    if enable {
        manager.enable(&file_name).map_err(err_string)
    } else {
        manager.disable(&file_name).map_err(err_string)
    }
}

#[tauri::command(rename_all = "snake_case")]
pub async fn mods_remove(
    state: State<'_, AppState>,
    instance_id: String,
    file_name: String,
) -> OnyxResult<String> {
    let instance = {
        let store = state.instances.lock().await;
        store.get(&instance_id).map_err(err_string)?
    };
    let manager = onyx_mods::manager::ModManager::for_instance(&instance, &state.paths.instances());
    let moved = manager.remove(&file_name).map_err(err_string)?;
    Ok(moved.display().to_string())
}

#[tauri::command(rename_all = "snake_case")]
pub async fn mods_conflicts(
    state: State<'_, AppState>,
    instance_id: String,
) -> OnyxResult<Vec<serde_json::Value>> {
    let instance = {
        let store = state.instances.lock().await;
        store.get(&instance_id).map_err(err_string)?
    };
    let manager = onyx_mods::manager::ModManager::for_instance(&instance, &state.paths.instances());
    let entries = manager.scan(onyx_mods::metadata::ModEnvironment::Both).map_err(err_string)?;
    let conflicts = manager.conflicts(&entries);
    Ok(conflicts
        .iter()
        .map(|c| serde_json::to_value(c).unwrap_or_default())
        .collect())
}

/// Install a local `.jar` mod (drag/drop or file picker). The jar is validated
/// before replacing anything, and an older copy is moved to the instance trash.
#[tauri::command(rename_all = "snake_case")]
pub async fn mods_install_file(
    state: State<'_, AppState>,
    instance_id: String,
    file_name: String,
    data: Vec<u8>,
) -> OnyxResult<serde_json::Value> {
    let name = file_name.trim();
    if name.is_empty()
        || name.len() > 160
        || !name.to_ascii_lowercase().ends_with(".jar")
        || name.contains('/')
        || name.contains('\\')
        || name.contains("..")
    {
        return Err("اسم ملف المود غير صالح (يجب أن ينتهي بـ .jar)".into());
    }
    if data.is_empty() {
        return Err("الملف فارغ".into());
    }
    if data.len() > 128 * 1024 * 1024 {
        return Err("حجم الملف يتجاوز 128 ميغابايت".into());
    }
    let instance = {
        let store = state.instances.lock().await;
        store.get(&instance_id).map_err(err_string)?
    };
    if instance.loader == LoaderKind::Vanilla {
        return Err("حزمة Vanilla لا تحمّل المودات — أنشئ حزمة Fabric ثم ثبّت المود فيها".into());
    }
    let mods_dir = instance.dir(&state.paths.instances()).join("mods");
    std::fs::create_dir_all(&mods_dir).map_err(err_string)?;
    let staging = mods_dir.join(format!(".{name}.onyx-upload"));
    std::fs::write(&staging, &data).map_err(err_string)?;
    let mut metadata = read_metadata(&staging);
    if !metadata.valid {
        let _ = std::fs::remove_file(&staging);
        return Err(format!(
            "الملف ليس موداً صالحاً: {}",
            metadata.validation_errors.join("؛ ")
        ));
    }
    let manager = ModManager::for_instance(&instance, &state.paths.instances());
    if mods_dir.join(name).exists() {
        manager.remove(name).map_err(err_string)?;
    }
    let dest = mods_dir.join(name);
    std::fs::rename(&staging, &dest).map_err(err_string)?;
    metadata.file_name = name.to_string();
    tracing::info!("installed local mod {name} into {}", instance.name);
    Ok(serde_json::json!({ "ok": true, "file_name": name, "metadata": metadata }))
}

// ---------- curated mod catalog ----------

const MODS_CATALOG_SETTING: &str = "mods_catalog_url";

#[derive(Debug, Clone, serde::Serialize, serde::Deserialize)]
struct CatalogMod {
    id: String,
    name: String,
    version: String,
    #[serde(default)]
    summary: String,
    #[serde(default)]
    description: String,
    #[serde(default)]
    authors: Vec<String>,
    #[serde(default)]
    categories: Vec<String>,
    #[serde(default)]
    loaders: Vec<String>,
    #[serde(default)]
    game_versions: Vec<String>,
    #[serde(default)]
    icon_url: Option<String>,
    #[serde(default)]
    homepage: Option<String>,
    file_name: String,
    download_url: String,
    sha256: String,
    #[serde(default)]
    size: Option<u64>,
}

#[derive(Debug, serde::Deserialize)]
struct ModCatalog {
    #[serde(default)]
    version: u32,
    #[serde(default)]
    mods: Vec<CatalogMod>,
}

#[derive(Debug, serde::Serialize)]
struct CatalogModView {
    #[serde(flatten)]
    item: CatalogMod,
    installed: bool,
    installed_file: Option<String>,
    installed_version: Option<String>,
    /// The same mod id is installed, but at a different version than the catalog.
    update_available: bool,
    compatible: bool,
    incompatibility: Option<String>,
}

fn is_local_host(url: &url::Url) -> bool {
    matches!(url.host_str(), Some("localhost") | Some("127.0.0.1") | Some("::1"))
}

fn check_remote_url(raw: &str, label: &str) -> OnyxResult<()> {
    let parsed = url::Url::parse(raw).map_err(|e| format!("{label} URL is invalid: {e}"))?;
    match parsed.scheme() {
        "https" => Ok(()),
        "http" if is_local_host(&parsed) => Ok(()),
        other => Err(format!(
            "{label} URL must use HTTPS (HTTP is allowed only for localhost), got {other}"
        )),
    }
}

/// Where the curated catalog JSON lives. Priority: env → setting → compile time.
async fn mods_catalog_url(state: &AppState) -> String {
    if let Ok(value) = std::env::var("ONYX_MODS_CATALOG_URL") {
        let value = value.trim().to_string();
        if !value.is_empty() {
            return value;
        }
    }
    let from_settings = {
        let settings = state.settings.lock().await;
        settings
            .values
            .get(MODS_CATALOG_SETTING)
            .and_then(|v| v.as_str())
            .map(str::trim)
            .filter(|v| !v.is_empty())
            .map(String::from)
    };
    if let Some(value) = from_settings {
        return value;
    }
    option_env!("ONYX_MODS_CATALOG_URL")
        .unwrap_or_default()
        .trim()
        .to_string()
}

fn validate_catalog_mod(item: &CatalogMod) -> OnyxResult<()> {
    if item.id.len() > 64
        || !item.id.chars().next().map(|c| c.is_ascii_lowercase()).unwrap_or(false)
        || !item
            .id
            .chars()
            .all(|c| c.is_ascii_lowercase() || c.is_ascii_digit() || c == '_' || c == '-')
    {
        return Err(format!(
            "Catalog mod id '{}' is invalid (lowercase [a-z][a-z0-9_-], max 64 chars)",
            item.id
        ));
    }
    if item.name.trim().is_empty() || item.version.trim().is_empty() {
        return Err(format!("Catalog mod '{}' needs a name and version", item.id));
    }
    if !item.file_name.to_ascii_lowercase().ends_with(".jar")
        || item.file_name.contains('/')
        || item.file_name.contains('\\')
        || item.file_name.contains("..")
        || item.file_name.len() > 160
    {
        return Err(format!("Catalog mod '{}' has an unsafe file name", item.id));
    }
    if item.sha256.len() != 64 || !item.sha256.chars().all(|c| c.is_ascii_hexdigit()) {
        return Err(format!("Catalog mod '{}' needs a full SHA-256 hash", item.id));
    }
    if let Some(size) = item.size {
        if size > 256 * 1024 * 1024 {
            return Err(format!("Catalog mod '{}' exceeds the 256 MB limit", item.id));
        }
    }
    check_remote_url(&item.download_url, "Mod download")
}

async fn load_mod_catalog(state: &AppState) -> OnyxResult<Option<(String, ModCatalog)>> {
    let url = mods_catalog_url(state).await;
    if url.is_empty() {
        return Ok(None);
    }
    check_remote_url(&url, "Catalog")?;
    let catalog: ModCatalog = state.store.http.get_json(&url).await.map_err(err_string)?;
    if catalog.version > 1 {
        return Err(format!(
            "Unsupported mod catalog version {} (this build understands version 1)",
            catalog.version
        ));
    }
    if catalog.mods.len() > 500 {
        return Err("The catalog lists more than 500 mods".into());
    }
    let mut ids = std::collections::HashSet::new();
    let mut files = std::collections::HashSet::new();
    for item in &catalog.mods {
        validate_catalog_mod(item)?;
        if !ids.insert(item.id.clone()) {
            return Err(format!("The catalog contains duplicate mod id '{}'", item.id));
        }
        if !files.insert(item.file_name.to_ascii_lowercase()) {
            return Err(format!(
                "The catalog contains duplicate file name '{}'",
                item.file_name
            ));
        }
    }
    tracing::info!("mod catalog: {} mods from {url}", catalog.mods.len());
    Ok(Some((url, catalog)))
}

fn catalog_compatibility(item: &CatalogMod, instance: &Instance) -> (bool, Option<String>) {
    if matches!(instance.loader, LoaderKind::Vanilla) {
        return (false, Some("Vanilla instances cannot load mods".into()));
    }
    if !item.loaders.is_empty()
        && !item
            .loaders
            .iter()
            .any(|l| l == "*" || l.eq_ignore_ascii_case(instance.loader.as_str()))
    {
        return (
            false,
            Some(format!("Requires loader: {}", item.loaders.join(", "))),
        );
    }
    if !item.game_versions.is_empty()
        && !item
            .game_versions
            .iter()
            .any(|v| v == "*" || v == &instance.mc_version)
    {
        return (
            false,
            Some(format!("Requires Minecraft {}", item.game_versions.join(", "))),
        );
    }
    (true, None)
}

/// Curated catalog for the UI. Never invents mods: no URL means `configured: false`.
#[tauri::command(rename_all = "snake_case")]
pub async fn mods_catalog(
    state: State<'_, AppState>,
    instance_id: Option<String>,
) -> OnyxResult<serde_json::Value> {
    let Some((url, catalog)) = load_mod_catalog(&state).await? else {
        return Ok(serde_json::json!({ "configured": false, "mods": [] }));
    };
    let instance = match instance_id.as_deref().filter(|s| !s.is_empty()) {
        Some(id) => {
            let store = state.instances.lock().await;
            Some(store.get(id).map_err(err_string)?)
        }
        None => None,
    };
    let mut installed_by_id: std::collections::HashMap<String, (String, String)> = Default::default();
    let mut installed_names: std::collections::HashMap<String, (String, String)> = Default::default();
    if let Some(instance) = &instance {
        let manager = ModManager::for_instance(instance, &state.paths.instances());
        for entry in manager.scan(ModEnvironment::Both).map_err(err_string)? {
            let info = (entry.metadata.file_name.clone(), entry.metadata.version.clone());
            installed_by_id.insert(entry.metadata.mod_id.clone(), info.clone());
            installed_names.insert(entry.metadata.file_name.to_ascii_lowercase(), info);
        }
    }
    let mods: Vec<CatalogModView> = catalog
        .mods
        .into_iter()
        .map(|item| {
            let (compatible, incompatibility) = instance
                .as_ref()
                .map(|i| catalog_compatibility(&item, i))
                .unwrap_or((true, None));
            let installed_info = installed_by_id.get(&item.id).cloned().or_else(|| {
                installed_names
                    .get(&item.file_name.to_ascii_lowercase())
                    .cloned()
            });
            let (installed_file, installed_version) = match installed_info {
                Some((file, version)) => (Some(file), Some(version)),
                None => (None, None),
            };
            let update_available = installed_version
                .as_deref()
                .map(|v| v != item.version)
                .unwrap_or(false);
            CatalogModView {
                installed: installed_file.is_some(),
                installed_file,
                installed_version,
                update_available,
                compatible,
                incompatibility,
                item,
            }
        })
        .collect();
    Ok(serde_json::json!({ "configured": true, "url": url, "mods": mods }))
}

/// Download a curated mod, verify its SHA-256, validate its jar metadata, then
/// place it in the selected instance. Old versions of the same mod are moved to
/// the instance trash (never destroyed).
#[tauri::command(rename_all = "snake_case")]
pub async fn mods_catalog_install(
    state: State<'_, AppState>,
    instance_id: String,
    mod_id: String,
) -> OnyxResult<serde_json::Value> {
    let Some((_url, catalog)) = load_mod_catalog(&state).await? else {
        return Err("The mod catalog is not configured".into());
    };
    let item = catalog
        .mods
        .into_iter()
        .find(|m| m.id == mod_id)
        .ok_or_else(|| format!("Mod '{mod_id}' is not in the catalog"))?;
    let instance = {
        let store = state.instances.lock().await;
        store.get(&instance_id).map_err(err_string)?
    };
    let (compatible, reason) = catalog_compatibility(&item, &instance);
    if !compatible {
        return Err(reason.unwrap_or_else(|| "Mod is not compatible with this instance".into()));
    }

    let mods_dir = instance.dir(&state.paths.instances()).join("mods");
    std::fs::create_dir_all(&mods_dir).map_err(err_string)?;
    let manager = ModManager::for_instance(&instance, &state.paths.instances());
    let installed = manager.scan(ModEnvironment::Both).map_err(err_string)?;
    if let Some(existing) = installed.iter().find(|entry| {
        entry.metadata.file_name.eq_ignore_ascii_case(&item.file_name)
            && entry.metadata.mod_id != item.id
    }) {
        return Err(format!(
            "The catalog file '{}' would overwrite installed mod '{}'",
            item.file_name, existing.metadata.mod_id
        ));
    }

    let dest = mods_dir.join(&item.file_name);
    // Stage next to the final file, verify it, and only then retire the older
    // version. A failed download/validation never costs the user a working mod.
    let staging = mods_dir.join(format!(".{}.onyx-download", item.file_name));
    let expected = ExpectedHashes {
        sha256: Some(item.sha256.clone()),
        size: item.size,
        ..Default::default()
    };
    state
        .store
        .downloads
        .download(
            &item.download_url,
            &staging,
            &expected,
            None,
            &CancelToken::new(),
        )
        .await
        .map_err(err_string)?;

    let mut metadata = read_metadata(&staging);
    if !metadata.valid {
        let _ = std::fs::remove_file(&staging);
        return Err(format!(
            "Downloaded mod failed validation: {}",
            metadata.validation_errors.join("; ")
        ));
    }
    if metadata.mod_id != item.id {
        let _ = std::fs::remove_file(&staging);
        return Err(format!(
            "The downloaded jar declares mod id '{}', expected '{}'",
            metadata.mod_id, item.id
        ));
    }
    if metadata.loader != instance.loader.as_str() {
        let _ = std::fs::remove_file(&staging);
        return Err(format!(
            "The downloaded jar is for '{}', but this instance uses '{}'",
            metadata.loader,
            instance.loader.as_str()
        ));
    }

    for entry in installed {
        if entry.metadata.mod_id == item.id && entry.metadata.file_name != item.file_name {
            manager.remove(&entry.metadata.file_name).map_err(err_string)?;
        }
    }
    if dest.exists() {
        // Same file name as the catalog entry: keep the old bytes in trash like
        // any other replacement instead of deleting them.
        manager.remove(&item.file_name).map_err(err_string)?;
    }
    std::fs::rename(&staging, &dest).map_err(err_string)?;
    metadata.file_name = item.file_name.clone();
    tracing::info!(
        "mod catalog: installed {} {} into {}",
        item.id,
        item.version,
        instance.name
    );
    Ok(serde_json::json!({
        "ok": true,
        "file_name": item.file_name,
        "path": dest.display().to_string(),
        "metadata": metadata,
    }))
}

// ---------- modrinth ----------

#[tauri::command(rename_all = "snake_case")]
pub async fn modrinth_search(
    state: State<'_, AppState>,
    query: String,
    loaders: Vec<String>,
    game_versions: Vec<String>,
    categories: Vec<String>,
    project_type: String,
    limit: u32,
    offset: u32,
) -> OnyxResult<serde_json::Value> {
    let q = onyx_modrinth::client::SearchQuery {
        text: query,
        loaders,
        game_versions,
        categories,
        project_type,
        limit,
        offset,
    };
    let resp = state.modrinth.search(&q).await.map_err(err_string)?;
    Ok(serde_json::to_value(resp).unwrap_or_default())
}

#[tauri::command(rename_all = "snake_case")]
pub async fn modrinth_project(state: State<'_, AppState>, slug: String) -> OnyxResult<serde_json::Value> {
    state.modrinth.project(&slug).await.map_err(err_string)
}

#[tauri::command(rename_all = "snake_case")]
pub async fn modrinth_versions(
    state: State<'_, AppState>,
    project: String,
    game_version: String,
    loader: String,
) -> OnyxResult<serde_json::Value> {
    // Empty strings mean "no filter". Passing `game_versions=[""]` to
    // Modrinth returns zero rows, which previously left the install button
    // permanently disabled when no search filter was selected.
    let game_version = game_version.trim();
    let loader = loader.trim();
    let versions = state
        .modrinth
        .versions(
            &project,
            if game_version.is_empty() { None } else { Some(game_version) },
            if loader.is_empty() { None } else { Some(loader) },
        )
        .await
        .map_err(err_string)?;
    Ok(serde_json::to_value(versions).unwrap_or_default())
}

#[tauri::command(rename_all = "snake_case")]
pub async fn modrinth_install(
    app: AppHandle,
    state: State<'_, AppState>,
    instance_id: String,
    _project_id: String,
    version_id: String,
    project_type: Option<String>,
) -> OnyxResult<Vec<String>> {
    let instance = {
        let store = state.instances.lock().await;
        store.get(&instance_id).map_err(err_string)?
    };
    let kind = project_type
        .as_deref()
        .unwrap_or("mod")
        .trim()
        .to_ascii_lowercase();
    let (folder, is_mod) = match kind.as_str() {
        "resourcepack" | "resource_pack" | "resource-pack" => ("resourcepacks", false),
        "shader" | "shaders" => ("shaderpacks", false),
        _ => ("mods", true),
    };
    if is_mod && instance.loader == LoaderKind::Vanilla {
        return Err(
            "هذه المثيلة Vanilla ولا تحمّل المودات — أنشئ مثيلة Fabric ثم ثبّت المود فيها.".into(),
        );
    }
    let target_dir = instance.dir(&state.paths.instances()).join(folder);
    std::fs::create_dir_all(&target_dir).map_err(err_string)?;

    let version = state
        .modrinth
        .version_by_id(&version_id)
        .await
        .map_err(err_string)?;

    // Refuse to install a build that cannot run in the selected instance.
    if !version
        .game_versions
        .iter()
        .any(|g| g == &instance.mc_version)
    {
        return Err(format!(
            "الإصدار {} غير متوافق مع Minecraft {} — اختر إصداراً آخر من القائمة.",
            version.version_number, instance.mc_version
        ));
    }
    if is_mod
        && !version
            .loaders
            .iter()
            .any(|l| l.eq_ignore_ascii_case(loader_of(&instance)))
    {
        return Err(format!(
            "الإصدار {} غير مخصص للودر {} — اختر إصداراً متوافقاً.",
            version.version_number,
            loader_of(&instance)
        ));
    }

    let engine = onyx_download::DownloadEngine::new(state.store.http.clone());
    let cancel = onyx_download::CancelToken::new();
    let handle = app.clone();
    let progress: onyx_download::ProgressFn = Arc::new(move |p| {
        let _ = handle.emit("download-progress", p);
    });

    let mut installed = Vec::new();
    // Required dependencies first (documented resolver behaviour). Resource
    // packs and shaders have no loader dependencies.
    if is_mod {
        let deps = state
            .modrinth
            .resolve_dependencies(&version, &instance.mc_version, loader_of(&instance), 2)
            .await
            .map_err(err_string)?;
        for (_dep_version, dep_file) in deps {
            let dest = target_dir.join(&dep_file.filename);
            state
                .modrinth
                .download_file(&dep_file, &dest, &engine, &cancel)
                .await
                .map_err(err_string)?;
            installed.push(dep_file.filename);
        }
    }

    let file = state
        .modrinth
        .primary_file(&version)
        .cloned()
        .ok_or_else(|| "الإصدار لا يحتوي ملفات قابلة للتنزيل".to_string())?;
    let dest = target_dir.join(&file.filename);
    state
        .modrinth
        .download_file(&file, &dest, &engine, &cancel)
        .await
        .map_err(err_string)?;
    installed.push(file.filename);
    let _ = progress;
    Ok(installed)
}

#[tauri::command(rename_all = "snake_case")]
pub async fn modrinth_modpack_install(
    app: AppHandle,
    state: State<'_, AppState>,
    instance_id: String,
    mrpack_path: String,
) -> OnyxResult<u32> {
    let instance = {
        let store = state.instances.lock().await;
        store.get(&instance_id).map_err(err_string)?
    };
    let instance_dir = instance.dir(&state.paths.instances());
    let index = onyx_modrinth::mrpack::parse_index(&PathBuf::from(mrpack_path)).map_err(err_string)?;
    let jobs = onyx_modrinth::mrpack::build_jobs(&index, &instance_dir, "client").map_err(err_string)?;
    let engine = onyx_download::DownloadEngine::new(state.store.http.clone()).with_concurrency(6);
    let cancel = onyx_download::CancelToken::new();
    let handle = app.clone();
    let progress: onyx_download::ProgressFn = Arc::new(move |p| {
        let _ = handle.emit("download-progress", p);
    });
    let batch: Vec<(String, PathBuf, onyx_download::ExpectedHashes)> = jobs
        .into_iter()
        .map(|j| {
            (
                j.url,
                j.dest,
                onyx_download::ExpectedHashes {
                    sha1: Some(j.sha1),
                    sha512: j.sha512,
                    sha256: None,
                    size: Some(j.size),
                },
            )
        })
        .collect();
    let failures = engine.download_batch(batch, Some(progress), &cancel).await;
    if let Some((url, err)) = failures.first() {
        return Err(format!("تنزيل ملف الحزمة فشل: {url} — {err}"));
    }
    // The pack declares its Minecraft version — apply it to the instance.
    if let Some(mc) = index.dependencies.get("minecraft") {
        let mut updated = instance;
        updated.mc_version = mc.clone();
        let store = state.instances.lock().await;
        store.update(&updated).map_err(err_string)?;
    }
    Ok(index.files.len() as u32)
}

fn loader_of(instance: &Instance) -> &'static str {
    instance.loader.as_str()
}

// ---------- servers ----------

#[tauri::command(rename_all = "snake_case")]
pub async fn servers_list(state: State<'_, AppState>) -> OnyxResult<Vec<serde_json::Value>> {
    Ok(state
        .servers
        .list()
        .iter()
        .map(|s| serde_json::to_value(s).unwrap_or_default())
        .collect())
}

#[tauri::command(rename_all = "snake_case")]
pub async fn servers_create(
    state: State<'_, AppState>,
    app: AppHandle,
    name: String,
    mc_version: String,
    server_type: String,
    ram_mb: u32,
    max_players: u32,
) -> OnyxResult<serde_json::Value> {
    let spec = ServerSpec {
        id: uuid::Uuid::new_v4().to_string(),
        name,
        mc_version,
        server_type: ServerType::Vanilla,
        loader_version: None,
        ram_mb,
        max_players,
        port: 25565,
        eula_accepted: false,
        java_override: None,
    };
    let spec = match server_type.as_str() {
        "paper" => ServerSpec { server_type: ServerType::Paper, ..spec },
        "fabric" => ServerSpec { server_type: ServerType::Fabric, ..spec },
        "vanilla" => spec,
        other => {
            return Err(format!(
                "نوع السيرفر '{other}' غير مدعوم بعد — Vanilla وPaper وFabric متاحة الآن (موثق في docs/COMPATIBILITY.md)"
            ));
        }
    };
    let handle = app.clone();
    let progress: onyx_download::ProgressFn = Arc::new(move |p| {
        let _ = handle.emit("download-progress", p);
    });
    let cancel = onyx_download::CancelToken::new();
    let created = state
        .servers
        .create(spec, Some(progress), &cancel)
        .await
        .map_err(err_string)?;
    Ok(serde_json::to_value(&created).unwrap_or_default())
}

#[tauri::command(rename_all = "snake_case")]
pub async fn servers_accept_eula(state: State<'_, AppState>, id: String) -> OnyxResult<()> {
    state.servers.accept_eula(&id).await.map_err(err_string)
}

#[tauri::command(rename_all = "snake_case")]
pub async fn servers_start(app: AppHandle, state: State<'_, AppState>, id: String) -> OnyxResult<u32> {
    // Use a detected java (first available with major >= 17 preferred).
    let runtimes = state.runtimes.detect_all().await;
    let java = runtimes
        .iter()
        .filter(|rt| rt.major >= 17)
        .next()
        .or_else(|| runtimes.last())
        .ok_or("لم يتم العثور على Java — ثبّت Java 21 من مدير Java")?;
    let emitter = app.clone();
    let logger: Arc<dyn Fn(String) + Send + Sync> = Arc::new(move |line| {
        let payload = serde_json::json!({ "type": "log", "line": line });
        let _ = emitter.emit("server-log", payload);
    });
    let status = state
        .servers
        .start_with_logger(&id, &java.java_exe, Some(logger))
        .await
        .map_err(err_string)?;
    Ok(status.pid.unwrap_or(0))
}

#[tauri::command(rename_all = "snake_case")]
pub async fn servers_stop(state: State<'_, AppState>, id: String) -> OnyxResult<()> {
    state.servers.stop(&id).await.map_err(err_string)
}

#[tauri::command(rename_all = "snake_case")]
pub async fn servers_command(state: State<'_, AppState>, id: String, command: String) -> OnyxResult<()> {
    state.servers.send_command(&id, &command).await.map_err(err_string)
}

#[tauri::command(rename_all = "snake_case")]
pub async fn servers_backup(state: State<'_, AppState>, id: String, note: String) -> OnyxResult<serde_json::Value> {
    let path = state.servers.backup(&id, &note).await.map_err(err_string)?;
    Ok(serde_json::json!({ "path": path.display().to_string() }))
}

// ---------- performance ----------

#[tauri::command(rename_all = "snake_case")]
pub async fn performance_hardware() -> OnyxResult<serde_json::Value> {
    let info = HardwareInfo::detect();
    Ok(serde_json::to_value(&info).unwrap_or_default())
}

#[tauri::command(rename_all = "snake_case")]
pub async fn performance_presets(_state: State<'_, AppState>, modded: bool) -> OnyxResult<Vec<serde_json::Value>> {
    let hw = HardwareInfo::detect();
    let presets: Vec<PerfPreset> = [
        PerfMode::PotatoPc,
        PerfMode::LowEnd,
        PerfMode::Balanced,
        PerfMode::HighPerformance,
        PerfMode::Ultra,
    ]
    .iter()
    .map(|m| PerfPreset::build(*m, &hw, modded))
    .collect();
    Ok(presets
        .iter()
        .map(|p| serde_json::to_value(p).unwrap_or_default())
        .collect())
}

#[tauri::command(rename_all = "snake_case")]
pub async fn performance_apply(
    state: State<'_, AppState>,
    instance_id: String,
    mode: String,
) -> OnyxResult<serde_json::Value> {
    let hw = HardwareInfo::detect();
    let perf_mode = match mode.as_str() {
        "potato-pc" => PerfMode::PotatoPc,
        "low-end" => PerfMode::LowEnd,
        "balanced" => PerfMode::Balanced,
        "high-performance" => PerfMode::HighPerformance,
        "ultra" => PerfMode::Ultra,
        _ => PerfMode::Custom,
    };
    let preset = PerfPreset::build(perf_mode, &hw, true);
    let mut instance = {
        let store = state.instances.lock().await;
        store.get(&instance_id).map_err(err_string)?
    };
    instance.ram_mb = preset.recommended_ram_mb;
    instance.extra_game_args = preset
        .jvm_args
        .iter()
        .filter(|a| a.starts_with("-D"))
        .cloned()
        .collect();
    let store = state.instances.lock().await;
    store.update(&instance).map_err(err_string)?;
    Ok(instance_json(&instance))
}

// ---------- diagnostics ----------

#[tauri::command(rename_all = "snake_case")]
pub async fn diagnostics_analyze(state: State<'_, AppState>, instance_id: String) -> OnyxResult<Option<serde_json::Value>> {
    let instance = {
        let store = state.instances.lock().await;
        store.get(&instance_id).map_err(err_string)?
    };
    let dir = instance.dir(&state.paths.instances());
    // Prefer crash reports, then logs.
    for report in onyx_diagnostics::repair::crash_reports(&dir).iter().rev() {
        let text = onyx_core::util::read_text(report);
        if !text.is_empty() {
            let r = CrashAnalyzer::analyze(&text);
            return Ok(Some(serde_json::to_value(&r).unwrap_or_default()));
        }
    }
    match CrashAnalyzer::analyze_instance(&dir) {
        Some(r) => Ok(Some(serde_json::to_value(&r).unwrap_or_default())),
        None => Ok(None),
    }
}

#[tauri::command(rename_all = "snake_case")]
pub async fn diagnostics_repair(
    app: AppHandle,
    state: State<'_, AppState>,
    instance_id: String,
) -> OnyxResult<u32> {
    let instance = {
        let store = state.instances.lock().await;
        store.get(&instance_id).map_err(err_string)?
    };
    let plan = onyx_diagnostics::repair::plan_repair(&state.store, &instance.mc_version)
        .map_err(err_string)?;
    let handle = app.clone();
    let progress: onyx_download::ProgressFn = Arc::new(move |p| {
        let _ = handle.emit("download-progress", p);
    });
    let cancel = onyx_download::CancelToken::new();
    let fixed = onyx_diagnostics::repair::repair(&state.store, &plan, Some(progress), &cancel)
        .await
        .map_err(err_string)?;
    Ok(fixed as u32)
}

// ---------- store ----------

/// Built-in read key for oanxe.com. Users can override it in Settings or with
/// `ONYX_STORE_API_KEY`; an empty override still falls back to this key.
const DEFAULT_STORE_API_KEY: &str = "oanxe_live_7f8e9d2a4c3b1f6e5d0a9c8b7e6d5f4a3c2b1a0";

async fn store_base_url(state: &AppState) -> String {
    if let Ok(value) = std::env::var("ONYX_STORE_BASE_URL") {
        let value = value.trim().to_string();
        if !value.is_empty() {
            return value;
        }
    }
    let settings = state.settings.lock().await;
    let configured = settings
        .values
        .get("onyx_api_url")
        .and_then(|v| v.as_str())
        .map(str::trim)
        .filter(|v| !v.is_empty());
    configured
        .map(String::from)
        .unwrap_or_else(|| DEFAULT_BASE_URL.to_string())
}

async fn store_api_key(state: &AppState) -> Option<String> {
    if let Ok(value) = std::env::var("ONYX_STORE_API_KEY") {
        let value = value.trim().to_string();
        if !value.is_empty() {
            return Some(value);
        }
    }
    let settings = state.settings.lock().await;
    let configured = settings
        .values
        .get("onyx_api_key")
        .and_then(|v| v.as_str())
        .map(str::trim)
        .filter(|v| !v.is_empty());
    Some(
        configured
            .map(String::from)
            .unwrap_or_else(|| DEFAULT_STORE_API_KEY.to_string()),
    )
}

async fn store_client(state: &AppState) -> StoreClient {
    StoreClient::with_api_key(
        state.store.http.clone(),
        Some(store_base_url(state).await),
        store_api_key(state).await,
    )
}

#[tauri::command(rename_all = "snake_case")]
pub async fn store_status(state: State<'_, AppState>) -> OnyxResult<serde_json::Value> {
    let client = store_client(&state).await;
    Ok(serde_json::json!({
        "configured": client.is_configured(),
        "base_url": client.base_url(),
        "has_api_key": client.has_api_key(),
    }))
}

#[tauri::command(rename_all = "snake_case")]
pub async fn store_products(state: State<'_, AppState>, category: String, page: u32) -> OnyxResult<serde_json::Value> {
    let client = store_client(&state).await;
    let cat = if category.trim().is_empty() { None } else { Some(category.as_str()) };
    let page_data = client.products(cat, page).await.map_err(err_string)?;
    Ok(serde_json::to_value(page_data).unwrap_or_default())
}

// ---------- sdk ----------

#[tauri::command(rename_all = "snake_case")]
pub async fn sdk_init(state: State<'_, AppState>, id: String, template: String, lang: String) -> OnyxResult<serde_json::Value> {
    let dir = state.paths.data().join("mod-projects").join(&id);
    onyx_sdk_lib::templates::generate(&dir, &id, &template, &lang).map_err(err_string)?;
    Ok(serde_json::json!({ "path": dir.display().to_string() }))
}

#[tauri::command(rename_all = "snake_case")]
pub async fn sdk_validate(_state: State<'_, AppState>, dir: String) -> OnyxResult<serde_json::Value> {
    let result = onyx_sdk_lib::validate::validate_project(&PathBuf::from(dir))
        .map_err(err_string)?;
    Ok(serde_json::json!({
        "ok": result.ok,
        "message": if result.ok { "المشروع صالح".to_string() } else { result.errors.join("; ") },
    }))
}

#[tauri::command(rename_all = "snake_case")]
pub async fn sdk_build(_state: State<'_, AppState>, dir: String) -> OnyxResult<serde_json::Value> {
    let out = onyx_sdk_lib::build::build(&PathBuf::from(dir)).map_err(err_string)?;
    Ok(serde_json::json!({
        "ok": true,
        "message": format!("تم البناء بـ {} → {}", out.toolchain, out.jar_path.display()),
    }))
}

// ---------- ONYX client (in-game) settings: modules / HUD / themes ----------

async fn client_config_paths(instance_id: &str, state: &AppState) -> OnyxResult<(PathBuf, PathBuf)> {
    let instance = {
        let store = state.instances.lock().await;
        store.get(instance_id).map_err(err_string)?
    };
    let dir = instance.dir(&state.paths.instances()).join("config").join("onyx_client");
    std::fs::create_dir_all(&dir).map_err(err_string)?;
    Ok((dir.join("client-config.json"), dir.join("hud-profiles.json")))
}

fn read_json_or(path: &std::path::Path, fallback: serde_json::Value) -> serde_json::Value {
    onyx_core::util::read_json::<serde_json::Value>(path).unwrap_or(fallback)
}

#[tauri::command(rename_all = "snake_case")]
pub async fn client_state_get(state: State<'_, AppState>, instance_id: String) -> OnyxResult<serde_json::Value> {
    let (config_path, hud_path) = client_config_paths(&instance_id, &state).await?;
    let config = read_json_or(&config_path, serde_json::json!({}));
    let hud = read_json_or(&hud_path, serde_json::json!({ "active": "default", "profiles": {} }));
    Ok(serde_json::json!({ "config": config, "hud": hud }))
}

/// Apply JSON-pointer patches to the client config / HUD profiles.
/// `patches`: [{ file: "config" | "hud", path: ["modules","zoom","enabled"], value: ... }]
#[tauri::command(rename_all = "snake_case")]
pub async fn client_state_patch(
    state: State<'_, AppState>,
    instance_id: String,
    patches: Vec<serde_json::Value>,
) -> OnyxResult<serde_json::Value> {
    let (config_path, hud_path) = client_config_paths(&instance_id, &state).await?;
    let mut config = read_json_or(&config_path, serde_json::json!({ "configVersion": 1, "modules": {}, "keybinds": {} }));
    let mut hud = read_json_or(&hud_path, serde_json::json!({ "active": "default", "profiles": { "default": { "elements": {} } } }));
    let mut applied = 0usize;
    for patch in patches {
        let file = patch.get("file").and_then(|v| v.as_str()).unwrap_or("config");
        let segments: Vec<String> = patch
            .get("path")
            .and_then(|v| v.as_array())
            .map(|a| a.iter().filter_map(|s| s.as_str().map(String::from)).collect())
            .unwrap_or_default();
        if segments.is_empty() {
            continue;
        }
        let target = if file == "hud" { &mut hud } else { &mut config };
        if json_pointer_set(target, &segments, patch.get("value").cloned().unwrap_or(serde_json::Value::Null)) {
            applied += 1;
        }
    }
    onyx_core::util::write_json(&config_path, &config).map_err(err_string)?;
    onyx_core::util::write_json(&hud_path, &hud).map_err(err_string)?;
    Ok(serde_json::json!({ "ok": true, "applied": applied }))
}

/// Set a value at a nested object path, creating intermediate objects.
fn json_pointer_set(root: &mut serde_json::Value, segments: &[String], value: serde_json::Value) -> bool {
    let mut current = root;
    for (i, seg) in segments.iter().enumerate() {
        if i == segments.len() - 1 {
            if !current.is_object() {
                *current = serde_json::json!({});
            }
            current[seg.as_str()] = value;
            return true;
        }
        if !current.is_object() {
            *current = serde_json::json!({});
        }
        current = &mut current[seg.as_str()];
    }
    false
}

#[tauri::command(rename_all = "snake_case")]
pub async fn client_theme_set(state: State<'_, AppState>, instance_id: String, theme: String) -> OnyxResult<()> {
    client_state_patch(
        state,
        instance_id,
        vec![serde_json::json!({ "file": "config", "path": ["theme"], "value": theme })],
    )
    .await
    .map(|_| ())
}

#[tauri::command(rename_all = "snake_case")]
pub async fn client_module_toggle(
    state: State<'_, AppState>,
    instance_id: String,
    module_id: String,
    enabled: bool,
) -> OnyxResult<()> {
    client_state_patch(
        state,
        instance_id,
        vec![serde_json::json!({ "file": "config", "path": ["modules", module_id, "enabled"], "value": enabled })],
    )
    .await
    .map(|_| ())
}

#[tauri::command(rename_all = "snake_case")]
pub async fn client_hud_element_toggle(
    state: State<'_, AppState>,
    instance_id: String,
    element_id: String,
    enabled: bool,
) -> OnyxResult<()> {
    client_state_patch(
        state,
        instance_id,
        vec![serde_json::json!({ "file": "hud", "path": ["profiles", "default", "elements", element_id, "enabled"], "value": enabled })],
    )
    .await
    .map(|_| ())
}

// ---------- external launcher export (Fabric-style) ----------

#[tauri::command(rename_all = "snake_case")]
pub async fn export_loader_profile(state: State<'_, AppState>, instance_id: String) -> OnyxResult<serde_json::Value> {
    let instance = {
        let store = state.instances.lock().await;
        store.get(&instance_id).map_err(err_string)?
    };
    let exports = state.paths.data().join("exports");
    std::fs::create_dir_all(&exports).map_err(err_string)?;
    let out = exports.join(format!("onyx-native-{}.zip", instance.mc_version));
    onyx_launch::profile_export::export_package(&state.store, &instance, &out).map_err(err_string)?;
    Ok(serde_json::json!({ "ok": true, "path": out.display().to_string() }))
}

// ---------- Microsoft client id (settings-backed) ----------

#[tauri::command(rename_all = "snake_case")]
pub async fn ms_client_id_set(state: State<'_, AppState>, client_id: String) -> OnyxResult<serde_json::Value> {
    let id = client_id.trim().to_string();
    let looks_like_guid = id.len() == 36
        && id.chars().filter(|c| *c == '-').count() == 4
        && id.chars().all(|c| c.is_ascii_hexdigit() || c == '-');
    if !looks_like_guid {
        return Err("معرّف التطبيق (Application client ID) يجب أن يكون GUID بصيغة xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx".into());
    }
    let mut settings = state.settings.lock().await;
    settings.values.insert("microsoft_client_id".into(), serde_json::Value::String(id.clone()));
    settings.save(&state.paths.data().join("settings.json"));
    Ok(serde_json::json!({ "ok": true }))
}

#[tauri::command(rename_all = "snake_case")]
pub async fn ms_client_id_get() -> OnyxResult<serde_json::Value> {
    Ok(serde_json::json!({
        "configured": true,
        "client_id": onyx_auth::live::MOJANG_LAUNCHER_CLIENT_ID,
        "source": "builtin"
    }))
}

fn env_client_id() -> Option<String> {
    std::env::var("MICROSOFT_CLIENT_ID").ok().filter(|s| !s.trim().is_empty())
}

async fn resolve_client_id(state: &AppState) -> String {
    if let Some(env) = env_client_id() {
        return env;
    }
    state
        .settings
        .lock()
        .await
        .values
        .get("microsoft_client_id")
        .and_then(|v| v.as_str())
        .map(String::from)
        .unwrap_or_default()
}

// ---------- Minecraft launcher sign-in (official launcher app on login.live.com) ----------

#[tauri::command(rename_all = "snake_case")]
#[allow(deprecated)]
pub async fn ms_live_auth_start(app: AppHandle) -> OnyxResult<serde_json::Value> {
    let start = onyx_auth::live::start();
    // Open the Microsoft sign-in page in the user's default browser.
    use tauri_plugin_shell::ShellExt;
    app.shell()
        .open(start.url.clone(), None)
        .map_err(|e| format!("cannot open browser: {e}"))?;
    Ok(serde_json::json!({
        "ok": true,
        "url": start.url,
        "verifier": start.verifier,
        "state": start.state,
    }))
}

#[tauri::command(rename_all = "snake_case")]
pub async fn ms_live_auth_finish(
    state: State<'_, AppState>,
    pasted: String,
    verifier: String,
) -> OnyxResult<serde_json::Value> {
    let code = onyx_auth::live::extract_code(&pasted)
        .filter(|c| !c.is_empty())
        .ok_or_else(|| "لم يُعثر على كود التفويض — الصق الكود أو رابط الصفحة كاملاً".to_string())?;
    let tokens = onyx_auth::live::exchange(&state.store.http, &code, &verifier)
        .await
        .map_err(err_string)?;
    let profile = onyx_auth::live::complete(&state.store.http, &tokens)
        .await
        .map_err(err_string)?;

    let account = Account {
        id: profile.uuid.clone(),
        name: profile.name.clone(),
        uuid: profile.uuid.clone(),
        kind: AccountKind::Microsoft,
        skin_url: profile.skin_url.clone(),
        added_at: chrono::Utc::now(),
        last_used: chrono::Utc::now(),
        ms_refresh_token: Some(profile.refresh_token.clone()),
        mc_token_expires_at: Some(chrono::Utc::now() + chrono::Duration::hours(24)),
        active: false,
    };
    let tokens_json = serde_json::json!({
        "mc_access_token": profile.mc_access_token,
        "refresh_token": profile.refresh_token,
    });
    state
        .accounts
        .store_tokens(&account.id, &tokens_json.to_string())
        .map_err(err_string)?;
    state.accounts.add_or_replace(account).map_err(err_string)?;
    // Signing in through ONYX makes this the active account immediately.
    state.accounts.switch(&profile.uuid).map_err(err_string)?;
    Ok(serde_json::json!({
        "ok": true,
        "name": profile.name,
        "uuid": profile.uuid,
        "skin_url": profile.skin_url,
        "cape_url": profile.cape_url,
    }))
}
