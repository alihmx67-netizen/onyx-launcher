//! External-launcher export (Fabric-style): build a self-contained package that
//! lets OTHER launchers run ONYX Native — a standard version JSON + a fat loader
//! jar + the first-party client mod. Any launcher that can import a version
//! (Prism/MultiMC/HMCL/the vanilla launcher) can consume it.

use std::path::{Path, PathBuf};

use onyx_core::{OnyxError, OnyxResult};
use onyx_instances::{Instance, LoaderKind};
use onyx_versions::GameStore;

pub const LOADER_VERSION: &str = "2.0.0";
/// Maven coordinates third-party launchers resolve inside their libraries dir.
pub const LOADER_COORDS: &str = "net.onyx:onyx-loader:2.0.0";

/// The standard version JSON a foreign launcher installs as a game version.
pub fn version_json(instance: &Instance) -> serde_json::Value {
    let mc = &instance.mc_version;
    serde_json::json!({
        "id": format!("onyx-{mc}"),
        "inheritsFrom": mc,
        "type": "release",
        "time": onyx_core::util::now_iso(),
        "releaseTime": onyx_core::util::now_iso(),
        "mainClass": "net.onyx.loader.OnyxLoaderBootstrap",
        "libraries": [{
            "name": LOADER_COORDS,
            "downloads": { "artifact": {
                "path": format!("net/onyx/onyx-loader/{LOADER_VERSION}/onyx-loader-{LOADER_VERSION}.jar")
            }}
        }],
        "arguments": { "jvm": [
            "-Donyx.gameMainClass=net.minecraft.client.main.Main",
            "-Donyx.platformMods=onyx_client",
            format!("-Donyx.gameVersion={mc}"),
            "-Donyx.gameArgsJson=",
            "-Donyx.environment=client"
        ]}
    })
}

/// Build the importable package as a zip: version JSON, fat jar (under its maven
/// path), the client mod jar and a README explaining where each file goes.
pub fn export_package(
    store: &GameStore,
    instance: &Instance,
    out_path: &Path,
) -> OnyxResult<PathBuf> {
    if instance.loader != LoaderKind::Onyx {
        return Err(OnyxError::InvalidData(
            "ONYX Native profile export requires an ONYX-native instance".into(),
        ));
    }
    let loader_dir = store.paths.runtimes().join("onyx-loader");
    let fat = loader_dir.join("onyx-loader-fat.jar");
    let client = loader_dir.join("onyx-client.jar");
    if !fat.exists() || !client.exists() {
        return Err(OnyxError::SetupNeeded(
            "onyx-loader-fat.jar / onyx-client.jar missing — run scripts/package-loader.ps1".into(),
        ));
    }

    if let Some(parent) = out_path.parent() {
        std::fs::create_dir_all(parent)?;
    }
    let file = std::fs::File::create(out_path)?;
    let mut zip = zip::ZipWriter::new(file);
    let options: zip::write::FileOptions<'_, ()> = zip::write::SimpleFileOptions::default()
        .compression_method(zip::CompressionMethod::Deflated);

    let id = format!("onyx-{}", instance.mc_version);
    let version = version_json(instance);
    zip.start_file(format!("versions/{id}/{id}.json"), options)?;
    std::io::Write::write_all(&mut zip, serde_json::to_vec_pretty(&version)?.as_slice())?;

    zip.start_file(
        format!("libraries/net/onyx/onyx-loader/{LOADER_VERSION}/onyx-loader-{LOADER_VERSION}.jar"),
        options,
    )?;
    std::io::Write::write_all(&mut zip, &std::fs::read(&fat)?)?;

    zip.start_file("mods/onyx-client.jar", options)?;
    std::io::Write::write_all(&mut zip, &std::fs::read(&client)?)?;

    zip.start_file("INSTALL.md", options)?;
    std::io::Write::write_all(&mut zip, readme(instance).as_bytes())?;
    zip.finish()?;
    Ok(out_path.to_path_buf())
}

fn readme(instance: &Instance) -> String {
    let id = format!("onyx-{}", instance.mc_version);
    format!(
        r#"# ONYX Native — external launcher profile for Minecraft {mc}

This package lets a third-party launcher run **ONYX Native Loader** (no Fabric/Forge needed).

## Package layout
- `versions/{id}/{id}.json` — standard version manifest (inherits the vanilla version).
- `libraries/net/onyx/onyx-loader/{lv}/onyx-loader-{lv}.jar` — self-contained loader (loader + API + client + ASM + JNA).
- `mods/onyx-client.jar` — the official ONYX client mod; copy into the game directory's `mods` folder.

## Install (generic)
1. Copy the version JSON folder into the launcher's `versions` directory.
2. Copy the loader jar into the launcher's `libraries` directory (path preserved).
3. Copy `mods/onyx-client.jar` into the instance/game `mods` folder.
4. Create a new instance/profile using version `{id}` (Java requirement is identical to vanilla {mc}).

## Notes
- The loader is pure Java 8 bytecode: it runs on every Java the game itself runs on (8 → 25).
- Mods for ONYX use `onyx.mod.json` and are loaded from the game directory's `mods` folder.
- Fabric/Forge mod jars are NOT loaded by ONYX Native (different mod format).
"#,
        id = id,
        mc = instance.mc_version,
        lv = LOADER_VERSION
    )
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn version_json_shape() {
        let instance = Instance::new("t", "1.8.9", LoaderKind::Onyx);
        let json = version_json(&instance);
        assert_eq!(json["id"], "onyx-1.8.9");
        assert_eq!(json["inheritsFrom"], "1.8.9");
        assert_eq!(json["mainClass"], "net.onyx.loader.OnyxLoaderBootstrap");
        assert_eq!(json["libraries"][0]["name"], LOADER_COORDS);
        let jvm = json["arguments"]["jvm"].as_array().unwrap();
        assert!(jvm.iter().any(|a| a == "-Donyx.gameMainClass=net.minecraft.client.main.Main"));
        assert!(jvm.iter().any(|a| a == "-Donyx.platformMods=onyx_client"));
    }
}
