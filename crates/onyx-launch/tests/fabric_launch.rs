//! Live Fabric launch (gated by ONYX_FABRIC_LAUNCH=1): boots real Minecraft
//! 1.21.4 through the optional Fabric loader and checks both signatures.

#![cfg(feature = "live-tests")]

use onyx_core::OnyxPaths;
use onyx_instances::{Instance, LoaderKind};
use onyx_javaruntime::{AdoptiumProvisioner, RuntimeManager};
use onyx_launch::pipeline::{self, GameEvent, LaunchAccount};
use onyx_versions::GameStore;

#[tokio::test(flavor = "multi_thread")]
async fn fabric_loader_boots_modern_minecraft() {
    if std::env::var("ONYX_FABRIC_LAUNCH").is_err() {
        return;
    }
    let version = "1.21.4";
    let home = std::env::temp_dir().join("onyx-live-home");
    let paths = OnyxPaths::new(home);
    paths.ensure_all().unwrap();

    let store = GameStore::new(paths.clone());
    let runtime_mgr = RuntimeManager::new(paths.runtimes());
    let adoptium = AdoptiumProvisioner::new(paths.runtimes(), store.http.clone());
    let cancel = onyx_download::CancelToken::new();

    let loader = onyx_versions::fabric::latest_stable_loader(&store.http, version)
        .await
        .expect("fabric loader");
    println!("[{version}] Fabric loader {loader}");
    let mut instance = Instance::new("FabricLive", version, LoaderKind::Fabric);
    instance.loader_version = Some(loader);
    instance.ensure_dirs(&paths.instances()).unwrap();

    let plan = pipeline::prepare_launch(
        &store,
        &runtime_mgr,
        &adoptium,
        &instance,
        LaunchAccount::offline("ONYXFabric"),
        None,
        &cancel,
    )
    .await
    .expect("fabric plan");
    assert_eq!(plan.main_class, "net.fabricmc.loader.impl.launch.knot.KnotClient");

    let game_dir = instance.dir(&paths.instances()).join("game");
    std::fs::create_dir_all(&game_dir).unwrap();
    let session = pipeline::GameSession::new(plan);
    let mut events = session.start(&game_dir).await.expect("session");

    let deadline = tokio::time::Instant::now() + std::time::Duration::from_secs(180);
    let mut fabric_signature = false;
    let mut game_signature = false;
    let mut last = String::new();
    while tokio::time::Instant::now() < deadline {
        match tokio::time::timeout(std::time::Duration::from_secs(5), events.recv()).await {
            Ok(Some(GameEvent::Started)) => {}
            Ok(Some(GameEvent::Log { line })) => {
                if line.contains("Fabric Loader") || line.contains("fabric-loader") || line.contains("KnotClient") {
                    fabric_signature = true;
                }
                if line.contains("Setting user")
                    || line.contains("LWJGL Version")
                    || line.contains("Backend library")
                    || line.contains("Reloading ResourceManager")
                {
                    game_signature = true;
                }
                last = line.chars().take(160).collect();
            }
            Ok(Some(GameEvent::Exited { code })) => {
                if !fabric_signature {
                    panic!("[{version}] exited early code {code}; last: {last}");
                }
                break;
            }
            Ok(Some(GameEvent::Crashed { reason })) => {
                if !fabric_signature {
                    panic!("[{version}] crash before Fabric engaged: {reason}; last: {last}");
                }
                break;
            }
            Ok(None) => break,
            Err(_) => continue,
        }
        if fabric_signature && game_signature {
            break;
        }
    }
    session.kill();
    assert!(fabric_signature, "[{version}] Fabric loader signature missing; last: {last}");
    assert!(game_signature, "[{version}] Minecraft never reached client boot; last: {last}");
    println!("[{version}] PASS — Fabric loader + Minecraft booted together");
}
