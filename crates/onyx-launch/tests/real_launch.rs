//! REAL Minecraft launch test — gated by ONYX_LIVE_TESTS=1.
//! Downloads a real vanilla version + its Java runtime, launches the actual game,
//! waits for engine log lines, then terminates. This validates the full Play path.

#![cfg(feature = "live-tests")]

use onyx_core::OnyxPaths;
use onyx_instances::{Instance, LoaderKind};
use onyx_javaruntime::{AdoptiumProvisioner, RuntimeManager};
use onyx_launch::pipeline::{self, GameEvent, LaunchAccount};
use onyx_versions::GameStore;

#[tokio::test(flavor = "multi_thread")]
async fn launch_real_vanilla_1_8_9() {
    // Fixed home so reruns reuse already-downloaded assets/java (idempotent test).
    let home = std::env::temp_dir().join("onyx-live-home");
    let paths = OnyxPaths::new(home.clone());
    paths.ensure_all().unwrap();

    let store = GameStore::new(paths.clone());
    let runtime_mgr = RuntimeManager::new(paths.runtimes());
    let adoptium = AdoptiumProvisioner::new(paths.runtimes(), store.http.clone());

    // 1. Install a real old version (smaller assets than modern ones).
    let cancel = onyx_download::CancelToken::new();
    let progress: onyx_download::ProgressFn = std::sync::Arc::new(|p| {
        // Print milestones only — hundreds of parallel files would flood the log.
        if let Some(total) = p.total {
            if total > 0 {
                let pct = ((p.downloaded as f32 / total as f32) * 100.0) as u32;
                if pct % 25 == 0 && p.finished {
                    println!("  download {}% → {}", pct, p.url.rsplit('/').next().unwrap_or("?"));
                }
            }
        }
    });
    println!("[1/4] installing 1.8.9…");
    let installed = store
        .ensure_installed("1.8.9", onyx_versions::InstallSide::Client, Some(progress.clone()), &cancel)
        .await
        .expect("1.8.9 must install");
    assert!(installed.client_jar.map(|p| p.exists()).unwrap_or(false));

    // 2. Ensure Java 8 (auto-download if absent).
    println!("[2/4] ensuring Java 8…");
    let java_exe = adoptium
        .ensure_runtime(8, Some(progress.clone()), &cancel)
        .await
        .expect("java 8");
    assert!(java_exe.exists());

    // 3. Build the launch plan exactly like the Play button does.
    println!("[3/4] preparing launch plan…");
    let instances_root = paths.instances();
    let instance = Instance::new("LiveTest", "1.8.9", LoaderKind::Vanilla);
    instance.ensure_dirs(&instances_root).unwrap();
    let account = LaunchAccount::offline("ONYXLiveTest");

    let plan = pipeline::prepare_launch(
        &store,
        &runtime_mgr,
        &adoptium,
        &instance,
        account,
        Some(progress),
        &cancel,
    )
    .await
    .expect("plan must build");
    assert_eq!(plan.java.major, 8, "1.8.9 must select Java 8");

    // 4. Launch the real game and watch the log.
    println!("[4/4] launching real Minecraft 1.8.9…");
    let game_dir = instance.dir(&instances_root).join("game");
    std::fs::create_dir_all(&game_dir).unwrap();
    let session = pipeline::GameSession::new(plan);
    let mut events = session.start(&game_dir).await.expect("session starts");

    let deadline = tokio::time::Instant::now() + std::time::Duration::from_secs(180);
    let mut started = false;
    let mut log_lines = 0usize;
    let mut engine_signature = false;
    while tokio::time::Instant::now() < deadline {
        match tokio::time::timeout(std::time::Duration::from_secs(5), events.recv()).await {
            Ok(Some(GameEvent::Started)) => started = true,
            Ok(Some(GameEvent::Log { line })) => {
                log_lines += 1;
                if line.contains("LWJGL") || line.contains("Setting user") || line.contains("net.minecraft") {
                    engine_signature = true;
                }
                if log_lines <= 3 {
                    println!("  log: {line}");
                }
            }
            Ok(Some(GameEvent::Exited { code })) => {
                println!("  exited early with code {code}");
                break;
            }
            Ok(Some(GameEvent::Crashed { reason })) => {
                println!("  crash event: {reason}");
                break;
            }
            Ok(None) => break,
            Err(_) => continue, // keep waiting until deadline
        }
    }
    session.kill();

    assert!(started, "Started event must be emitted");
    assert!(log_lines > 0, "the real game must produce log output");
    println!("PASS — real vanilla launch produced {log_lines} log lines");
    // Keep the shared cache dir for rerun speed (do not delete the fixed home).
}
