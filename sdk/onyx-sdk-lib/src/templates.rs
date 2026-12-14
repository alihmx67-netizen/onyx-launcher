//! Project generation from templates.

use std::path::Path;

use onyx_core::{OnyxError, OnyxResult};

pub const TEMPLATES: &[&str] = &[
    "empty",
    "basic",
    "items",
    "blocks",
    "gui",
    "entity",
    "performance",
    "client",
    "server",
    "multiplayer",
    "rendering",
    "networking",
];

/// Validate a mod id the same way the loader does.
pub fn valid_id(id: &str) -> bool {
    !id.is_empty()
        && id.len() <= 64
        && id.chars().next().map(|c| c.is_ascii_lowercase()).unwrap_or(false)
        && id
            .chars()
            .all(|c| c.is_ascii_lowercase() || c.is_ascii_digit() || c == '_' || c == '-')
}

/// Generate a complete mod project.
pub fn generate(dir: &Path, id: &str, template: &str, lang: &str) -> OnyxResult<()> {
    if !valid_id(id) {
        return Err(OnyxError::InvalidData(format!(
            "invalid mod id '{id}': lowercase [a-z][a-z0-9_-] up to 64 chars"
        )));
    }
    if !TEMPLATES.contains(&template) {
        return Err(OnyxError::InvalidData(format!(
            "unknown template '{template}' — available: {}",
            TEMPLATES.join(", ")
        )));
    }
    if lang != "java" && lang != "kotlin" {
        return Err(OnyxError::InvalidData("lang must be 'java' or 'kotlin'".into()));
    }
    if dir.exists() {
        return Err(OnyxError::Conflict(format!(
            "directory {} already exists",
            dir.display()
        )));
    }

    let class_name = to_camel(id);
    let pkg = format!("com.example.{id}");
    let environment = if template == "server" { "server" } else { "client" };

    let meta = serde_json::json!({
        "id": id,
        "name": to_title(id),
        "version": "1.0.0",
        "description": format!("ONYX {} mod", template),
        "authors": ["Your Name"],
        "website": "",
        "minecraft_versions": ">=1.21",
        "loader_version": ">=1.0.0",
        "dependencies": { "required": [], "optional": [], "incompatible": [] },
        "environment": environment,
        "entrypoints": { "main": [format!("{pkg}.{class_name}")] },
        "events": {},
        "transformations": {},
        "permissions": [],
        "license": "MIT"
    });
    onyx_core::util::write_json(&dir.join("onyx.mod.json"), &meta)?;

    let src_root = dir
        .join("src")
        .join("main")
        .join("java")
        .join(pkg.replace('.', "/"));
    onyx_core::util::atomic_write(
        &src_root.join(format!("{class_name}.java")),
        main_class_source(&pkg, &class_name, template).as_bytes(),
    )?;

    onyx_core::util::atomic_write(&dir.join("build.gradle"), build_gradle().as_bytes())?;
    onyx_core::util::atomic_write(
        &dir.join("settings.gradle"),
        format!("rootProject.name = '{id}'\n").as_bytes(),
    )?;
    if lang == "kotlin" {
        onyx_core::util::atomic_write(
            &dir.join("KOTLIN.md"),
            b"# Kotlin support\n\nKotlin mods are supported through Gradle (`org.jetbrains.kotlin.jvm`). The ONYX loader loads Kotlin mod jars identically.\n",
        )?;
    }

    let readme = format!(
        "# {}\n\nONYX mod ({} template).\n\n## Build\n\n```bash\nonyx mod build\n```\nor `gradle build`.\n\n## Install\n\nCopy the built jar from `build/libs` into the `mods` folder of an ONYX instance.\n",
        to_title(id),
        template
    );
    onyx_core::util::atomic_write(&dir.join("README.md"), readme.as_bytes())?;
    Ok(())
}

fn main_class_source(pkg: &str, class_name: &str, template: &str) -> String {
    match template {
        "client" => format!(
            "package {pkg};\n\nimport net.onyx.loader.api.OnyxMod;\nimport net.onyx.loader.api.OnyxModInitializer;\nimport net.onyx.api.OnyxApi;\n\n/** Client-side mod. */\npublic class {class_name} implements OnyxModInitializer {{\n    @Override\n    public void onInitialize(OnyxMod mod) {{\n        mod.logger().info(\"[{class_name}] client init — environment: \" + OnyxApi.get().getEnvironment());\n    }}\n}}\n"
        ),
        "server" => format!(
            "package {pkg};\n\nimport net.onyx.loader.api.OnyxMod;\nimport net.onyx.loader.api.OnyxModInitializer;\nimport net.onyx.api.OnyxApi;\nimport net.onyx.api.event.OnPlayerJoin;\n\n/** Server-side mod. */\npublic class {class_name} implements OnyxModInitializer {{\n    @Override\n    public void onInitialize(OnyxMod mod) {{\n        OnyxApi.get().getEventBus().subscribe(OnPlayerJoin.class, net.onyx.loader.api.Priority.NORMAL,\n            e -> mod.logger().info(e.getPlayerName() + \" joined the server\"));\n    }}\n}}\n"
        ),
        _ => format!(
            "package {pkg};\n\nimport net.onyx.loader.api.OnyxMod;\nimport net.onyx.loader.api.OnyxModInitializer;\n\n/** {} template. */\npublic class {class_name} implements OnyxModInitializer {{\n    @Override\n    public void onInitialize(OnyxMod mod) {{\n        mod.logger().info(\"[{class_name}] initialized — ONYX native loader is alive!\");\n    }}\n}}\n",
            template
        ),
    }
}

fn build_gradle() -> String {
    r#"plugins {
    id 'java'
}

group = 'com.example'
version = '1.0.0'

repositories {
    mavenCentral()
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

tasks.jar {
    from(rootDir) {
        include 'onyx.mod.json'
    }
}
"#
    .to_string()
}

pub fn to_camel(id: &str) -> String {
    id.split(['_', '-'])
        .filter(|s| !s.is_empty())
        .map(|s| {
            let mut c = s.chars();
            match c.next() {
                Some(f) => f.to_ascii_uppercase().to_string() + c.as_str(),
                None => String::new(),
            }
        })
        .collect()
}

fn to_title(id: &str) -> String {
    to_camel(id)
}
