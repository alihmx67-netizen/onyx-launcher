//! ONYX Native across multiple Minecraft versions — gated by ONYX_LIVE_TESTS=1.
//! Proves the native loader boots the real game on different engine eras with
//! the first-party client + a user mod loaded through the full pipeline.

#![cfg(feature = "live-tests")]

use onyx_core::OnyxPaths;
use onyx_instances::{Instance, LoaderKind};
use onyx_javaruntime::{AdoptiumProvisioner, RuntimeManager};
use onyx_launch::pipeline::{self, GameEvent, LaunchAccount};
use onyx_versions::GameStore;

/// Launch `version` with the ONYX native loader and assert the loader pipeline
/// actually runs inside the real game process.
async fn launch_native(version: &'static str) {
    let home = std::env::temp_dir().join("onyx-live-home");
    let paths = OnyxPaths::new(home.clone());
    paths.ensure_all().unwrap();

    let store = GameStore::new(paths.clone());
    let runtime_mgr = RuntimeManager::new(paths.runtimes());
    let adoptium = AdoptiumProvisioner::new(paths.runtimes(), store.http.clone());

    let cancel = onyx_download::CancelToken::new();
    let progress: onyx_download::ProgressFn = std::sync::Arc::new(|p| {
        if p.finished {
            println!("  installed → {}", p.url.rsplit('/').next().unwrap_or("?"));
        }
    });

    println!("[{version}/1] installing…");
    let installed = store
        .ensure_installed(version, onyx_versions::InstallSide::Client, Some(progress.clone()), &cancel)
        .await
        .expect("install");

    println!("[{version}/2] preparing ONYX native launch…");
    let instances_root = paths.instances();
    let mut instance = Instance::new("NativeTest", version, LoaderKind::Onyx);
    instance.ensure_dirs(&instances_root).unwrap();

    // Deliver a user mod (sample mod) next to the first-party client.
    let sample = find_sample_mod();
    if let Some(sample) = sample {
        let dest = instance.dir(&instances_root).join("mods").join("onyx-first-mod.jar");
        std::fs::copy(&sample, &dest).expect("copy sample mod");
    }

    let plan = pipeline::prepare_launch(
        &store,
        &runtime_mgr,
        &adoptium,
        &instance,
        LaunchAccount::offline("ONYXNative"),
        Some(progress),
        &cancel,
    )
    .await
    .expect("native plan");
    assert_eq!(
        plan.main_class_for_launch(),
        "net.onyx.loader.OnyxLoaderBootstrap",
        "ONYX native must own the process entry"
    );
    let _ = &installed;

    println!("[{version}/3] launching real game through the native loader…");
    let game_dir = instance.dir(&instances_root).join("game");
    std::fs::create_dir_all(&game_dir).unwrap();
    let session = pipeline::GameSession::new(plan);
    let mut events = session.start(&game_dir).await.expect("session");

    let deadline = tokio::time::Instant::now() + std::time::Duration::from_secs(120);
    let mut started = false;
    let mut loader_signature = false;
    let mut game_signature = false;
    let mut log_lines = 0usize;
    while tokio::time::Instant::now() < deadline {
        match tokio::time::timeout(std::time::Duration::from_secs(5), events.recv()).await {
            Ok(Some(GameEvent::Started)) => started = true,
            Ok(Some(GameEvent::Log { line })) => {
                log_lines += 1;
                println!("  log: {line}");
                if line.contains("OnyxLoaderVersion") || line.contains("onyx-pipeline")
                    || line.contains("onyx_client") || line.contains("onyx_first_mod")
                {
                    loader_signature = true;
                }
                if line.contains("Setting user") || line.contains("LWJGL") || line.contains("Client thread") {
                    game_signature = true;
                }
            }
            Ok(Some(GameEvent::Exited { code })) => {
                if !loader_signature {
                    panic!(
                        "[{version}] game exited early with code {code} (loader never engaged — see log above)"
                    );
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
    }
    session.kill();

    assert!(started, "[{version}] Started event");
    assert!(loader_signature, "[{version}] ONYX loader must log inside the game");
    assert!(game_signature, "[{version}] the real game must reach its client thread");
    println!("[{version}] PASS — ONYX native loader + real game booted together");
}

fn find_sample_mod() -> Option<std::path::PathBuf> {
    let candidates = [
        std::path::PathBuf::from("sample-mods/onyx-first-mod/build/libs/onyx-first-mod-1.0.0.jar"),
        std::path::PathBuf::from("sample-mods/onyx-first-mod/build/libs/onyx-first-mod-1.0.0-onyx.jar"),
    ];
    candidates.into_iter().find(|p| p.exists())
}

/// Ensure the packaged ONYX loader runtime exists inside the test home (always refreshed).
fn ensure_loader_runtime_in(paths: &OnyxPaths) {
    let dest = paths.runtimes().join("onyx-loader");
    let packaged = std::env::var("APPDATA")
        .map(|appdata| std::path::PathBuf::from(appdata).join("onyx").join("runtimes").join("onyx-loader"))
        .ok();
    if let Some(packaged) = packaged {
        if packaged.join("onyx-loader-bootstrap.jar").exists() {
            std::fs::create_dir_all(&dest).ok();
            for file in ["onyx-loader-bootstrap.jar", "onyx-client.jar"] {
                if packaged.join(file).exists() {
                    let _ = std::fs::copy(packaged.join(file), dest.join(file));
                }
            }
            let libs = packaged.join("libs");
            if libs.is_dir() {
                let dest_libs = dest.join("libs");
                std::fs::create_dir_all(&dest_libs).ok();
                for lib in std::fs::read_dir(&libs).into_iter().flatten().flatten() {
                    let _ = std::fs::copy(lib.path(), dest_libs.join(lib.file_name()));
                }
            }
        }
    }
}

#[tokio::test(flavor = "multi_thread")]
async fn native_loader_across_versions() {
    // Sequential (same shared home) — proves ONYX native across engine eras.
    ensure_loader_runtime_in(&OnyxPaths::new(std::env::temp_dir().join("onyx-live-home")));
    launch_native("1.8.9").await;
    launch_native("1.12.2").await;
}
