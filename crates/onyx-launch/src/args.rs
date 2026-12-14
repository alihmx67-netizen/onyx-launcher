//! Argument building for real Minecraft launches — JVM args, game args, substitutions.

use onyx_versions::version::VersionJson;

/// GC presets tuned per Java major and memory tier. No magic claims: these are
/// standard, safe flag sets (G1, ZGC, SerialGC for tiny heaps).
#[derive(Debug, Clone, Copy, PartialEq, Eq, serde::Serialize)]
#[serde(rename_all = "lowercase")]
pub enum GcPreset {
    /// SerialGC + tiny heap: for very weak machines.
    Potato,
    /// G1 with conservative settings.
    Low,
    /// G1 balanced (default ONYX).
    Balanced,
    /// G1 tuned for bigger heaps.
    High,
    /// Generational ZGC on Java 21+, G1 otherwise.
    Ultra,
}

impl GcPreset {
    /// JVM flag list. `ram_mb` is the -Xmx the user selected.
    pub fn flags(self, java_major: u32, ram_mb: u32) -> Vec<String> {
        let xmx = ram_mb.max(512);
        let xms = (ram_mb / 2).clamp(256, xmx);
        let base = vec![
            format!("-Xmx{xmx}m"),
            format!("-Xms{xms}m"),
            // Experimental flags must be unlocked BEFORE any experimental option appears.
            "-XX:+UnlockExperimentalVMOptions".into(),
            "-XX:+DisableExplicitGC".into(),
        ];
        let out = match self {
            GcPreset::Potato => {
                let mut v = base;
                v.extend([
                    "-XX:+UseSerialGC".into(),
                    "-XX:MaxMetaspaceSize=384m".into(),
                    "-XX:+CMSClassUnloadingEnabled".into(),
                ]);
                v
            }
            GcPreset::Low => {
                let mut v = base;
                v.extend([
                    "-XX:+UseG1GC".into(),
                    "-XX:G1NewSizePercent=20".into(),
                    "-XX:G1ReservePercent=20".into(),
                    "-XX:MaxGCPauseMillis=50".into(),
                    "-XX:MaxMetaspaceSize=512m".into(),
                ]);
                v
            }
            GcPreset::Balanced => {
                let mut v = base;
                v.extend([
                    "-XX:+UseG1GC".into(),
                    "-XX:G1NewSizePercent=20".into(),
                    "-XX:G1ReservePercent=20".into(),
                    "-XX:MaxGCPauseMillis=50".into(),
                    "-XX:G1HeapRegionSize=16m".into(),
                    "-XX:MaxMetaspaceSize=768m".into(),
                ]);
                v
            }
            GcPreset::High => {
                let mut v = base;
                v.extend([
                    "-XX:+UseG1GC".into(),
                    "-XX:G1NewSizePercent=30".into(),
                    "-XX:G1ReservePercent=20".into(),
                    "-XX:MaxGCPauseMillis=40".into(),
                    "-XX:G1HeapRegionSize=32m".into(),
                    "-XX:MaxMetaspaceSize=1g".into(),
                ]);
                v
            }
            GcPreset::Ultra => {
                let mut v = base;
                if java_major >= 21 {
                    v.extend([
                        "-XX:+UseZGC".into(),
                        "-XX:+ZGenerational".into(),
                        "-XX:MaxMetaspaceSize=1g".into(),
                    ]);
                } else {
                    v.extend([
                        "-XX:+UseG1GC".into(),
                        "-XX:G1NewSizePercent=40".into(),
                        "-XX:MaxGCPauseMillis=30".into(),
                        "-XX:G1HeapRegionSize=32m".into(),
                        "-XX:MaxMetaspaceSize=1g".into(),
                    ]);
                }
                v
            }
        };
        out
    }
}

/// Substitution context for `${placeholder}` values in version JSON arguments.
#[derive(Debug, Clone, Default)]
pub struct ArgContext {
    pub auth_player_name: String,
    pub version_name: String,
    pub game_directory: String,
    pub assets_root: String,
    pub assets_index_name: String,
    pub auth_uuid: String,
    pub auth_access_token: String,
    pub user_type: String,
    pub version_type: String,
    pub resolution_width: Option<u32>,
    pub resolution_height: Option<u32>,
    pub natives_directory: String,
    pub launcher_name: String,
    pub launcher_version: String,
    pub classpath: String,
    pub quick_play: Option<(String, String)>,
    /// Modern accounts.
    pub auth_xuid: String,
    pub clientid: String,
    /// Legacy sessions.
    pub user_properties: String,
    pub auth_session: String,
}

impl ArgContext {
    fn substitute(&self, raw: &str) -> String {
        let mut out = raw.to_string();
        let map: &[(&str, &String)] = &[
            ("${auth_player_name}", &self.auth_player_name),
            ("${version_name}", &self.version_name),
            ("${game_directory}", &self.game_directory),
            ("${assets_root}", &self.assets_root),
            ("${game_assets}", &self.assets_root),
            ("${assets_index_name}", &self.assets_index_name),
            ("${auth_uuid}", &self.auth_uuid),
            ("${auth_access_token}", &self.auth_access_token),
            ("${user_type}", &self.user_type),
            ("${version_type}", &self.version_type),
            ("${natives_directory}", &self.natives_directory),
            ("${launcher_name}", &self.launcher_name),
            ("${launcher_version}", &self.launcher_version),
            ("${classpath}", &self.classpath),
            ("${auth_xuid}", &self.auth_xuid),
            ("${clientid}", &self.clientid),
            ("${user_properties}", &self.user_properties),
            ("${auth_session}", &self.auth_session),
        ];
        for (key, value) in map {
            if out.contains(key) {
                out = out.replace(key, value);
            }
        }
        out
    }
}

/// JVM arguments from the version JSON + ONYX additions.
pub fn build_jvm_arguments(
    json: &VersionJson,
    os: &str,
    arch_bits: u32,
    classpath: &str,
    natives_dir: &str,
    gc: GcPreset,
    java_major: u32,
    ram_mb: u32,
    extra: &[String],
) -> Vec<String> {
    let mut args = Vec::new();
    for value in &json.arguments.jvm {
        for raw in value.expand(os, arch_bits) {
            args.push(raw);
        }
    }
    // If the version defines no jvm args at all (very old versions), use the classic set.
    if args.is_empty() {
        args = vec![
            "-Djava.library.path=${natives_directory}".into(),
            "-Dminecraft.launcher.brand=${launcher_name}".into(),
            "-Dminecraft.launcher.version=${launcher_version}".into(),
            "-cp".into(),
            "${classpath}".into(),
        ];
    }
    // Older versions put natives/cp inside the same list; ensure ours exist.
    let ctx = ArgContext {
        natives_directory: natives_dir.into(),
        classpath: classpath.into(),
        launcher_name: "ONYX".into(),
        launcher_version: onyx_core::APP_VERSION.into(),
        ..Default::default()
    };
    args = args.iter().map(|a| ctx.substitute(a)).collect();

    // GC preset goes first; if the user overrides -Xmx/-Xms in extra args,
    // drop the preset heap flags entirely so user control always wins safely.
    let user_overrides_heap = extra.iter().any(|a| a.starts_with("-Xmx") || a.starts_with("-Xms"));
    let mut out = if user_overrides_heap {
        gc.flags(java_major, ram_mb)
            .into_iter()
            .filter(|f| !(f.starts_with("-Xmx") || f.starts_with("-Xms")))
            .collect()
    } else {
        gc.flags(java_major, ram_mb)
    };
    out.extend(extra.iter().cloned());
    out.extend(args);
    out
}

/// Game arguments: version JSON + username/window/session overrides.
#[allow(clippy::too_many_arguments)]
pub fn build_game_arguments(
    json: &VersionJson,
    os: &str,
    arch_bits: u32,
    ctx: &ArgContext,
    extra: &[String],
) -> Vec<String> {
    let mut args: Vec<String> = json
        .arguments
        .game
        .iter()
        .flat_map(|a| a.expand(os, arch_bits))
        .collect();
    // Pre-1.13 versions declare a single "minecraftArguments" string.
    if args.is_empty() {
        if let Some(legacy) = &json.minecraft_arguments {
            args = legacy.split(' ').map(|s| s.to_string()).filter(|s| !s.is_empty()).collect();
        }
    }
    // Oldest versions declare no arguments at all: use the classic argument set.
    if args.is_empty() {
        args = vec![
            "--username".into(),
            "${auth_player_name}".into(),
            "--version".into(),
            "${version_name}".into(),
            "--gameDir".into(),
            "${game_directory}".into(),
            "--assetsDir".into(),
            "${assets_root}".into(),
            "--assetIndex".into(),
            "${assets_index_name}".into(),
            "--uuid".into(),
            "${auth_uuid}".into(),
            "--accessToken".into(),
            "${auth_access_token}".into(),
            "--userType".into(),
            "${user_type}".into(),
            "--versionType".into(),
            "${version_type}".into(),
        ];
    }
    args = args.iter().map(|a| ctx.substitute(a)).collect();
    // Modern version JSONs expose optional launcher features (demo user, custom
    // resolution, quick play). ONYX does not set those features, so the raw
    // `${...}` placeholders must never reach the game: Minecraft aborts with
    // "Only one quick play option can be specified" when it sees several of
    // them. Drop each unresolved placeholder together with its flag, then add
    // the real window size below.
    let mut cleaned: Vec<String> = Vec::with_capacity(args.len());
    for arg in args {
        if arg.contains("${") {
            if cleaned.last().map(|p| p.starts_with("--")).unwrap_or(false) {
                cleaned.pop();
            }
            continue;
        }
        cleaned.push(arg);
    }
    args = cleaned;
    // ONYX has no demo mode; keep accounts fully online.
    args.retain(|a| a != "--demo");
    if let Some((w, h)) = ctx.resolution_width.zip(ctx.resolution_height) {
        if !args.iter().any(|a| a == "--width") {
            args.push("--width".into());
            args.push(w.to_string());
            args.push("--height".into());
            args.push(h.to_string());
        }
    }
    args.extend(extra.iter().cloned());
    args
}

#[cfg(test)]
mod tests {
    use super::*;
    use onyx_versions::version::{ArgPayload, ArgumentValue, Arguments, Rule};

    fn version_json_with_args(game: Vec<ArgumentValue>, jvm: Vec<ArgumentValue>) -> VersionJson {
        VersionJson {
            id: "test".into(),
            version_type: "release".into(),
            main_class: "net.minecraft.client.main.Main".into(),
            assets: String::new(),
            asset_index: None,
            downloads: Default::default(),
            libraries: vec![],
            logging: Default::default(),
            java_version: None,
            minecraft_arguments: None,
            arguments: Arguments { game, jvm, minecraft_arguments: None },
            inherits_from: None,
            release_time: String::new(),
            minimum_launcher_version: None,
        }
    }

    #[test]
    fn gc_presets_are_safe() {
        for preset in [
            GcPreset::Potato,
            GcPreset::Low,
            GcPreset::Balanced,
            GcPreset::High,
            GcPreset::Ultra,
        ] {
            let flags = preset.flags(21, 4096);
            assert!(flags.iter().any(|f| f.starts_with("-Xmx")));
            assert!(flags.iter().any(|f| f.contains("GC")));
            // Never dangerous flags:
            for f in &flags {
                for banned in ["-XX:+AggressiveOpts", "-XX:UseAVX", "-Xss0"] {
                    assert!(!f.contains(banned), "unsafe flag {f}");
                }
            }
        }
        // Ultra on Java 21 uses generational ZGC.
        let ultra = GcPreset::Ultra.flags(21, 8192);
        assert!(ultra.iter().any(|f| f.contains("ZGC")));
        // Ultra on Java 17 falls back to G1.
        let ultra17 = GcPreset::Ultra.flags(17, 8192);
        assert!(ultra17.iter().any(|f| f.contains("G1")));
    }

    #[test]
    fn substitution_replaces_placeholders() {
        let ctx = ArgContext {
            auth_player_name: "Steve".into(),
            version_name: "1.21.6".into(),
            game_directory: "C:/game".into(),
            ..Default::default()
        };
        let out = build_game_arguments(
            &version_json_with_args(
                vec![
                    ArgumentValue::Text("--username".into()),
                    ArgumentValue::Text("${auth_player_name}".into()),
                    ArgumentValue::Text("--version".into()),
                    ArgumentValue::Text("${version_name}".into()),
                ],
                vec![],
            ),
            "windows",
            64,
            &ctx,
            &[],
        );
        assert!(out.windows(2).any(|w| w[0] == "--username" && w[1] == "Steve"));
        assert!(out.windows(2).any(|w| w[0] == "--version" && w[1] == "1.21.6"));
        assert!(!out.iter().any(|a| a.contains("${")));
    }

    #[test]
    fn optional_feature_placeholders_are_dropped() {
        let ctx = ArgContext {
            auth_player_name: "Steve".into(),
            resolution_width: Some(1280),
            resolution_height: Some(720),
            ..Default::default()
        };
        let out = build_game_arguments(
            &version_json_with_args(
                vec![
                    ArgumentValue::Text("--demo".into()),
                    ArgumentValue::Text("--width".into()),
                    ArgumentValue::Text("${resolution_width}".into()),
                    ArgumentValue::Text("--height".into()),
                    ArgumentValue::Text("${resolution_height}".into()),
                    ArgumentValue::Text("--quickPlayPath".into()),
                    ArgumentValue::Text("${quickPlayPath}".into()),
                    ArgumentValue::Text("--quickPlaySingleplayer".into()),
                    ArgumentValue::Text("${quickPlaySingleplayer}".into()),
                    ArgumentValue::Text("--username".into()),
                    ArgumentValue::Text("${auth_player_name}".into()),
                ],
                vec![],
            ),
            "windows",
            64,
            &ctx,
            &[],
        );
        assert!(!out.iter().any(|a| a.contains("${")));
        assert!(!out.iter().any(|a| a == "--demo" || a.starts_with("--quickPlay")));
        let w = out.iter().position(|a| a == "--width").expect("width");
        assert_eq!(out[w + 1], "1280");
        let h = out.iter().position(|a| a == "--height").expect("height");
        assert_eq!(out[h + 1], "720");
        assert!(out.windows(2).any(|w| w[0] == "--username" && w[1] == "Steve"));
    }

    #[test]
    fn old_versions_get_default_args() {
        // A version with empty arguments gets the classic argument set.
        let json = VersionJson {
            id: "1.0".into(),
            version_type: "release".into(),
            main_class: "net.minecraft.client.main.Main".into(),
            assets: String::new(),
            asset_index: None,
            downloads: Default::default(),
            libraries: vec![],
            logging: Default::default(),
            java_version: None,
            minecraft_arguments: None,
            arguments: Arguments { game: vec![], jvm: vec![], minecraft_arguments: None },
            inherits_from: None,
            release_time: String::new(),
            minimum_launcher_version: None,
        };
        let ctx = ArgContext {
            auth_player_name: "Alex".into(),
            assets_root: "assets".into(),
            assets_index_name: "legacy".into(),
            ..Default::default()
        };
        let args = build_game_arguments(&json, "windows", 64, &ctx, &["--demo".into()]);
        assert!(args.contains(&"--demo".to_string()));
        assert!(args.iter().any(|a| a == "legacy"));
        assert!(!args.iter().any(|a| a.contains("${")));
    }

    #[test]
    fn jvm_args_include_natives_and_classpath() {
        let json = VersionJson {
            id: "1.21.6".into(),
            version_type: "release".into(),
            main_class: "net.minecraft.client.main.Main".into(),
            assets: String::new(),
            asset_index: None,
            downloads: Default::default(),
            libraries: vec![],
            logging: Default::default(),
            java_version: None,
            minecraft_arguments: None,
            arguments: Arguments {
                minecraft_arguments: None,
                game: vec![],
                jvm: vec![
                    ArgumentValue::Text("-Djava.library.path=${natives_directory}".into()),
                    ArgumentValue::Text("-cp".into()),
                    ArgumentValue::Text("${classpath}".into()),
                ],
            },
            inherits_from: None,
            release_time: String::new(),
            minimum_launcher_version: None,
        };
        let args = build_jvm_arguments(
            &json,
            "windows",
            64,
            "a.jar;b.jar",
            "natives",
            GcPreset::Balanced,
            21,
            4096,
            &["-Dcustom=1".into()],
        );
        assert!(args.iter().any(|a| a == "a.jar;b.jar"));
        assert!(args.iter().any(|a| a.contains("java.library.path=natives")));
        assert!(args.iter().any(|a| a == "-Dcustom=1"));
        // GC preset flags come first.
        assert!(args.iter().take(3).any(|a| a.starts_with("-Xmx")));
        let _ = ArgPayload::One(String::new());
        let _ = Rule { action: "allow".into(), os: None };
    }
}
