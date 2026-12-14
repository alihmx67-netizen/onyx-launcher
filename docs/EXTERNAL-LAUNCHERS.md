# ONYX Native in OTHER launchers (Fabric-style)

ONYX Native Loader can run inside third-party launchers — exactly like Fabric/Quilt do — without installing ONYX Launcher.

## Two ways

### A) From ONYX Launcher (export)
Instances → (⋯) → **Export to another launcher** (`export_loader_profile`).
Produces `data/exports/onyx-native-<mc>.zip` containing:

```
versions/onyx-<mc>/onyx-<mc>.json                              ← standard version manifest
libraries/net/onyx/onyx-loader/2.0.0/onyx-loader-2.0.0.jar     ← self-contained loader (loader+API+client+ASM+JNA)
mods/onyx-client.jar                                           ← official ONYX client mod
INSTALL.md
```

### B) Standalone installer (`installer/`)
`installer/dist/onyx-installer.jar` — a small Swing app (Java 8+): pick the target launcher
(official launcher / Prism / MultiMC / custom folder), pick the game version, **Install**.
It writes the version JSON, copies the loader jar into the launcher's `libraries`, places the
client mod in the game `mods` folder and (for the official launcher) adds a profile to
`launcher_profiles.json` **after making a timestamped backup**. It never deletes user files.

## How the loader works in a foreign launcher
The version manifest sets `mainClass = net.onyx.loader.OnyxLoaderBootstrap` plus a few JVM properties:

| Property | Meaning |
| --- | --- |
| `onyx.gameMainClass` | the game entry the bootstrap hands control to |
| `onyx.platformMods` | first-party mods whose classes ship inside the loader jar (`onyx_client`) |
| `onyx.gameVersion` | for version-range checks in `onyx.mod.json` |
| `onyx.gameArgsJson` (empty) | when empty the bootstrap forwards the launcher's real program arguments |
| *(absent)* `onyx.gameClasspath` | falls back to `java.class.path` assembled by the host launcher |

`mods/`, `.onyx-cache/` and `config/` are relative to the game working directory the host launcher sets.

## Compatibility facts
- The loader is pure **Java 8 bytecode**: the same jar runs on Java 8 → 25 (proven on JRE 8u51 and JDK 25).
- Only `onyx.mod.json` mods load. Fabric/Forge jars are not loaded (different mod format).
- Verified live with the real game: 1.8.9, 1.12.2 (and a modern-version test in `onyx-launch/tests/native_modern.rs`).
