//! Modern-era proof (gated): ONYX Native boots a MODERN Minecraft (new argument
//! format, Java 17+) exactly like it boots the old ones.

#![cfg(feature = "live-tests")]

use onyx_core::OnyxPaths;
use onyx_instances::{Instance, LoaderKind};
use onyx_javaruntime::{AdoptiumProvisioner, RuntimeManager};
use onyx_launch::pipeline::{self, GameEvent, LaunchAccount};
use onyx_versions::GameStore;

#[tokio::test(flavor = "multi_thread")]
async fn native_loader_on_modern_1_20_1() {
    let version = "1.20.1";
    let home = std::env::temp_dir().join("onyx-live-home");
    let paths = OnyxPaths::new(home.clone());
    paths.ensure_all().unwrap();

    // Refresh the packaged platform into the test home.
    if let Ok(appdata) = std::env::var("APPDATA") {
        let packaged = std::path::PathBuf::from(appdata).join("onyx").join("runtimes").join("onyx-loader");
        let dest = paths.runtimes().join("onyx-loader");
        let _ = std::fs::create_dir_all(&dest);
        for f in ["onyx-loader-bootstrap.jar", "onyx-client.jar"] {
            if packaged.join(f).exists() {
                let _ = std::fs::copy(packaged.join(f), dest.join(f));
            }
        }
    }

    let store = GameStore::new(paths.clone());
    let runtime_mgr = RuntimeManager::new(paths.runtimes());
    let adoptium = AdoptiumProvisioner::new(paths.runtimes(), store.http.clone());
    let cancel = onyx_download::CancelToken::new();
    let progress: onyx_download::ProgressFn = std::sync::Arc::new(|p| {
        if p.finished && p.downloaded > 1_000_000 {
            println!("  fetched → {}", p.url.rsplit('/').next().unwrap_or("?"));
        }
    });

    println!("[{version}/1] installing (modern assets, this takes a while)…");
    store
        .ensure_installed(version, onyx_versions::InstallSide::Client, Some(progress.clone()), &cancel)
        .await
        .expect("modern install");

    println!("[{version}/2] preparing ONYX native launch…");
    let instances_root = paths.instances();
    let instance = Instance::new("ModernNative", version, LoaderKind::Onyx);
    instance.ensure_dirs(&instances_root).unwrap();

    let plan = pipeline::prepare_launch(
        &store,
        &runtime_mgr,
        &adoptium,
        &instance,
        LaunchAccount::offline("ONYXModern"),
        Some(progress),
        &cancel,
    )
    .await
    .expect("modern plan");
    assert!(plan.java.major >= 17, "modern versions need Java 17+, got {}", plan.java.major);

    println!("[{version}/3] launching real modern game through the native loader…");
    let game_dir = instance.dir(&instances_root).join("game");
    std::fs::create_dir_all(&game_dir).unwrap();
    let session = pipeline::GameSession::new(plan);
    let mut events = session.start(&game_dir).await.expect("session");

    let deadline = tokio::time::Instant::now() + std::time::Duration::from_secs(180);
    let mut loader_signature = false;
    let mut game_signature = false;
    while tokio::time::Instant::now() < deadline {
        match tokio::time::timeout(std::time::Duration::from_secs(5), events.recv()).await {
            Ok(Some(GameEvent::Started)) => {}
            Ok(Some(GameEvent::Log { line })) => {
                if line.contains("onyx-pipeline") || line.contains("onyx_client") || line.contains("ONYX Native Client ready") {
                    loader_signature = true;
                }
                if line.contains("Setting user") || line.contains("LWJGL Version") || line.contains("Backend library") || line.contains("Minecraft") {
                    game_signature = true;
                }
                if line.contains("loadedSuccessfully") || line.contains("failed: 0") {
                    loader_signature = true;
                }
            }
            Ok(Some(GameEvent::Exited { code })) => {
                if !loader_signature {
                    panic!("[{version}] exited early with code {code}");
                }
                break;
            }
            Ok(Some(GameEvent::Crashed { reason })) => {
                if !loader_signature {
                    panic!("[{version}] crash before loader engaged: {reason}");
                }
                break;
            }
            Ok(None) => break,
            Err(_) => continue,
        }
        if loader_signature && game_signature {
            break;
        }
    }
    session.kill();
    assert!(loader_signature, "[{version}] ONYX loader must log inside the game");
    assert!(game_signature, "[{version}] the modern game must reach its client boot");
    println!("[{version}] PASS — ONYX native loader + modern game booted together");
}
