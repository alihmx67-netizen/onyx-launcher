//! Live Fabric install verification (gated by ONYX_FABRIC=1): fetches the real
//! Fabric loader profile for 1.21.4, installs it through the verified pipeline,
//! and checks the resulting profile/args can actually launch KnotClient.

#![cfg(feature = "live-tests")]

use onyx_core::OnyxPaths;
use onyx_versions::profile::OnyxVersionProfile;
use onyx_versions::version::VersionJson;
use onyx_versions::{GameStore, InstallSide};

#[tokio::test(flavor = "multi_thread")]
async fn fabric_install_is_launch_ready() {
    if std::env::var("ONYX_FABRIC").is_err() {
        return;
    }
    let home = std::env::temp_dir().join("onyx-live-home");
    let paths = OnyxPaths::new(home);
    paths.ensure_all().expect("paths");
    let store = GameStore::new(paths);
    let cancel = onyx_download::CancelToken::new();

    let mc = "1.21.4";
    let loader = onyx_versions::fabric::latest_stable_loader(&store.http, mc)
        .await
        .expect("fabric loader list");
    println!("Fabric loader for {mc}: {loader}");
    let installed = store
        .ensure_fabric_installed(mc, &loader, InstallSide::Client, None, &cancel)
        .await
        .expect("fabric install");
    println!("installed: {}", installed.version_dir.display());

    let profile = OnyxVersionProfile::load(&installed.version_dir.join("onyx-profile.json"))
        .expect("profile");
    assert_eq!(
        profile.main_class,
        "net.fabricmc.loader.impl.launch.knot.KnotClient"
    );
    assert!(
        profile
            .libraries
            .iter()
            .any(|a| a.path.contains("fabric-loader")),
        "fabric-loader jar missing from profile"
    );
    let missing: Vec<_> = profile
        .libraries
        .iter()
        .map(|a| store.paths.libraries().join(&a.path))
        .filter(|p| !p.exists())
        .collect();
    assert!(missing.is_empty(), "missing libraries: {missing:?}");
    assert!(installed.client_jar.as_ref().map(|p| p.exists()).unwrap_or(false));

    let saved = std::fs::read_to_string(
        installed
            .version_dir
            .join(format!("{}.json", installed.id)),
    )
    .expect("saved version json");
    let json: VersionJson = serde_json::from_str(&saved).expect("parse saved json");
    let game_args: Vec<String> = json
        .arguments
        .game
        .iter()
        .flat_map(|a| a.expand("windows", 64))
        .collect();
    assert!(
        game_args.iter().any(|a| a == "${auth_player_name}"),
        "base game arguments were not merged into the Fabric profile"
    );
    let jvm_args: Vec<String> = json
        .arguments
        .jvm
        .iter()
        .flat_map(|a| a.expand("windows", 64))
        .collect();
    assert!(
        jvm_args.iter().any(|a| a.contains("FabricMcEmu")),
        "Fabric JVM arguments missing"
    );
    println!("PASS — Fabric {loader} / {mc} profile is complete and launch-ready");
}
