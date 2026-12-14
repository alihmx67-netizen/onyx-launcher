//! Full version-matrix sweep (gated by ONYX_MATRIX=1): boots the REAL game through
//! the ONYX native loader on a broad set of Minecraft versions across every era,
//! and reports pass/fail per version without stopping at the first failure.

#![cfg(feature = "live-tests")]

use onyx_core::OnyxPaths;
use onyx_instances::{Instance, LoaderKind};
use onyx_javaruntime::{AdoptiumProvisioner, RuntimeManager};
use onyx_launch::pipeline::{self, GameEvent, LaunchAccount};
use onyx_versions::GameStore;

const MATRIX: &[&str] = &[
    "1.5.2", "1.6.4", "1.7.10", "1.8.9", "1.12.2", "1.16.5", "1.17.1", "1.19.4", "1.20.1", "1.21.4",
];

async fn probe(version: &str) -> Result<String, String> {
    let home = std::env::temp_dir().join("onyx-live-home");
    let paths = OnyxPaths::new(home.clone());
    paths.ensure_all().map_err(|e| e.to_string())?;

    let store = GameStore::new(paths.clone());
    let runtime_mgr = RuntimeManager::new(paths.runtimes());
    let adoptium = AdoptiumProvisioner::new(paths.runtimes(), store.http.clone());
    let cancel = onyx_download::CancelToken::new();

    store
        .ensure_installed(version, onyx_versions::InstallSide::Client, None, &cancel)
        .await
        .map_err(|e| format!("install: {e}"))?;

    let instances_root = paths.instances();
    let instance = Instance::new("Matrix", version, LoaderKind::Onyx);
    instance.ensure_dirs(&instances_root).map_err(|e| e.to_string())?;

    let plan = pipeline::prepare_launch(
        &store,
        &runtime_mgr,
        &adoptium,
        &instance,
        LaunchAccount::offline("ONYXMatrix"),
        None,
        &cancel,
    )
    .await
    .map_err(|e| format!("plan: {e}"))?;
    let java_major = plan.java.major;

    let game_dir = instance.dir(&instances_root).join("game");
    std::fs::create_dir_all(&game_dir).map_err(|e| e.to_string())?;
    let session = pipeline::GameSession::new(plan);
    let mut events = session.start(&game_dir).await.map_err(|e| format!("start: {e}"))?;

    let deadline = tokio::time::Instant::now() + std::time::Duration::from_secs(150);
    let mut loader = false;
    let mut game = false;
    let mut last_line = String::new();
    while tokio::time::Instant::now() < deadline {
        match tokio::time::timeout(std::time::Duration::from_secs(5), events.recv()).await {
            Ok(Some(GameEvent::Started)) => {}
            Ok(Some(GameEvent::Log { line })) => {
                if line.contains("onyx-pipeline") || line.contains("ONYX Native Client ready") || line.contains("loadedSuccessfully") {
                    loader = true;
                }
                if line.contains("Setting user") || line.contains("LWJGL Version") || line.contains("Backend library")
                    || line.contains("Reloading ResourceManager") || line.contains("Sound engine started")
                {
                    game = true;
                }
                last_line = line.chars().take(160).collect();
            }
            Ok(Some(GameEvent::Exited { code })) => {
                session.kill();
                if loader && game {
                    return Ok(format!("PASS (java {java_major}, exited {code} after boot)"));
                }
                return Err(format!("exited early code {code}; last: {last_line}"));
            }
            Ok(Some(GameEvent::Crashed { reason })) => {
                if loader && game {
                    break;
                }
                session.kill();
                return Err(format!("crash: {reason}; last: {last_line}"));
            }
            Ok(None) => break,
            Err(_) => continue,
        }
        if loader && game {
            break;
        }
    }
    session.kill();
    if loader && game {
        Ok(format!("PASS (java {java_major})"))
    } else {
        Err(format!("timeout; loader={loader} game={game}; last: {last_line}"))
    }
}

#[tokio::test(flavor = "multi_thread")]
async fn version_matrix_sweep() {
    if std::env::var("ONYX_MATRIX").is_err() {
        return;
    }
    let mut results: Vec<(&str, Result<String, String>)> = Vec::new();
    for version in MATRIX {
        println!("==== {version} ====");
        let outcome = match probe(version).await {
            Ok(note) => {
                println!("[{version}] PASS {note}");
                Ok(note)
            }
            Err(e) => {
                println!("[{version}] FAIL — {e}");
                Err(e)
            }
        };
        results.push((version, outcome));
    }
    println!("\n================ ONYX NATIVE VERSION MATRIX ================");
    for (v, r) in &results {
        match r {
            Ok(n) => println!("{:<10} PASS  {n}", v),
            Err(e) => println!("{:<10} FAIL  {e}", v),
        }
    }
    let passed = results.iter().filter(|(_, r)| r.is_ok()).count();
    println!("============================================================ {passed}/{} passed", results.len());
}
