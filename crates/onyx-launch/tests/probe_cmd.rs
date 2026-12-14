//! Diagnostic: build the launch plan from the live-test home and PRINT the command.

#![cfg(feature = "live-tests")]

use onyx_core::OnyxPaths;
use onyx_instances::{Instance, LoaderKind};
use onyx_javaruntime::{AdoptiumProvisioner, RuntimeManager};
use onyx_launch::pipeline::{self, LaunchAccount};
use onyx_versions::GameStore;

#[tokio::test(flavor = "multi_thread")]
async fn print_launch_command() {
    let home = std::env::temp_dir().join("onyx-live-home");
    let paths = OnyxPaths::new(home.clone());
    paths.ensure_all().unwrap();

    let store = GameStore::new(paths.clone());
    let runtime_mgr = RuntimeManager::new(paths.runtimes());
    let adoptium = AdoptiumProvisioner::new(paths.runtimes(), store.http.clone());

    let instances_root = paths.instances();
    let instance = Instance::new("LiveTest", "1.8.9", LoaderKind::Vanilla);
    let _ = instance.ensure_dirs(&instances_root);

    let plan = pipeline::prepare_launch(
        &store,
        &runtime_mgr,
        &adoptium,
        &instance,
        LaunchAccount::offline("Probe"),
        None,
        &onyx_download::CancelToken::new(),
    )
    .await
    .expect("plan");

    println!("=== java ===");
    println!("{}", plan.java.java_exe.display());
    println!("=== classpath entries: {} ===", plan.classpath.len());
    for p in plan.classpath.iter().take(5) {
        println!("  {} (exists={})", p.display(), p.exists());
    }
    println!("=== full command ===");
    for (i, arg) in plan.command_line().iter().enumerate() {
        println!("[{i}] {arg}");
    }
}
