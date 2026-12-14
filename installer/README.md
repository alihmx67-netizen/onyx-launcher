# ONYX Native Installer — for OTHER launchers

Adds **ONYX Native Loader** to a launcher you already use, the same way Fabric's installer does.
No Fabric, no Forge, no ONYX Launcher needed.

## Files in `dist/`
| File | Purpose |
| --- | --- |
| `onyx-installer.jar` | the installer (Java 8+, double-click) |
| `onyx-loader-fat.jar` | self-contained loader: loader + API + ASM + JNA |
| `onyx-client.jar` | the optional ONYX client mod (onyx.mod.json) |

Keep the three files together. `build-installer.ps1` also packages them into
`onyx-native-installer-2.0.0.zip` for sharing.

## Use
1. Run `onyx-installer.jar` (or `java -jar onyx-installer.jar`).
2. Pick the launcher: **Official Minecraft Launcher**, **Prism Launcher**, **MultiMC**, or any folder that has `versions/` + `libraries/`.
3. Pick the Minecraft version from the dropdown (supported versions) or press **Detect installed** — the version must already be installed in that launcher.
4. Leave **Install the ONYX client mod** unchecked for a loader-only install, or check it for the in-game HUD/overlay.
5. **Install ONYX Native**.
6. In the launcher, select the new version/profile **ONYX Native <version>** and play.

## What it does
- writes `versions/onyx-<mc>/onyx-<mc>.json` (a standard version manifest that inherits the vanilla version),
- copies the loader to `libraries/net/onyx/onyx-loader/2.0.0/onyx-loader-2.0.0.jar`,
- optionally copies `onyx-client.jar` into the game `mods` folder (checkbox, off by default),
- official launcher: adds a profile to `launcher_profiles.json` **after a timestamped backup**,
- Prism/MultiMC: creates an instance folder `instances/ONYX Native <mc>` with component patches.

**Uninstall** removes only ONYX files and restores the profiles backup. Nothing of yours is deleted.

## Facts
- The loader is **Java 8 bytecode**: it runs on the same Java the game needs (8 → 25).
- Only `onyx.mod.json` mods are loaded; Fabric/Forge jars are not loaded (different mod format).
- No network access, no secrets, no ports.
