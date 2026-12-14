//! Create ONYX-native instances in the default launcher data directory.
//!
//! cargo run -p onyx-instances --example create_instance -- "<name>" <mc-version> [loader]

use onyx_instances::{Instance, InstanceStore, LoaderKind};

fn main() {
    let name = std::env::args().nth(1).expect("name");
    let mc = std::env::args().nth(2).expect("mc version");
    let loader = std::env::args().nth(3).unwrap_or_else(|| "onyx".into());
    let paths = onyx_core::OnyxPaths::detect();
    let _ = paths.ensure_all();
    let store = InstanceStore::open(&paths.data().join("instances.db"), &paths.instances()).expect("store");
    let kind = LoaderKind::parse(&loader);
    let created = store.add(Instance::new(name, mc, kind)).expect("add");
    println!("created instance '{}' ({}) mc={} loader={}", created.name, created.id, created.mc_version, created.loader.as_str());
}
