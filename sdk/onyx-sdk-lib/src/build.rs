//! Building mods: Gradle when available, javac + jar fallback.

use std::path::{Path, PathBuf};
use std::process::Command as Proc;

use onyx_core::{OnyxError, OnyxResult};
use onyx_mods::metadata::OnyxModJson;

pub struct BuildOutput {
    pub jar_path: PathBuf,
    pub toolchain: String,
}

/// Build a mod project.
pub fn build(dir: &Path) -> OnyxResult<BuildOutput> {
    crate::validate::validate_project(dir)?;

    let gradle = if dir.join("gradlew.bat").exists() {
        Some(dir.join("gradlew.bat"))
    } else if which_gradle() {
        Some(PathBuf::from(if cfg!(windows) { "gradle.bat" } else { "gradle" }))
    } else {
        None
    };

    if let Some(gradle) = gradle {
        let mut cmd = Proc::new(&gradle);
        if gradle.file_name().map(|f| f == "gradlew.bat").unwrap_or(false) {
            cmd.arg("build").current_dir(dir);
        } else {
            cmd.arg("build");
        }
        let status = cmd
            .spawn()
            .and_then(|mut c| c.wait())
            .map_err(|e| OnyxError::Other(e.to_string()))?;
        if !status.success() {
            return Err(OnyxError::Other("gradle build failed".into()));
        }
        let jar = find_gradle_jar(dir)?;
        return Ok(BuildOutput { jar_path: jar, toolchain: "gradle".into() });
    }

    // javac fallback.
    let out = dir.join("build").join("classes");
    let _ = std::fs::create_dir_all(&out);
    let mut sources = Vec::new();
    collect_java(&dir.join("src"), &mut sources);
    if sources.is_empty() {
        return Err(OnyxError::InvalidData("no .java sources under src/".into()));
    }
    let mut cmd = Proc::new("javac");
    cmd.arg("-encoding").arg("UTF-8").arg("-d").arg(&out);
    for src in &sources {
        cmd.arg(src);
    }
    let status = cmd
        .spawn()
        .and_then(|mut c| c.wait())
        .map_err(|e| OnyxError::Other(format!("javac missing: {e}")))?;
    if !status.success() {
        return Err(OnyxError::Other("javac compilation failed".into()));
    }

    let meta: OnyxModJson = serde_json::from_str(&std::fs::read_to_string(dir.join("onyx.mod.json"))?)?;
    let jar_path = dir.join("build").join(format!("{}-1.0.0-onyx.jar", meta.id));
    let file = std::fs::File::create(&jar_path)?;
    let mut zip = zip::ZipWriter::new(file);
    zip.start_file("onyx.mod.json", zip::write::SimpleFileOptions::default())?;
    std::io::Write::write_all(&mut zip, &std::fs::read(dir.join("onyx.mod.json"))?)?;
    for class in walk_files(&out) {
        let rel = class
            .strip_prefix(&out)
            .unwrap_or(&class)
            .to_string_lossy()
            .replace('\\', "/");
        zip.start_file(rel, zip::write::SimpleFileOptions::default())?;
        std::io::Write::write_all(&mut zip, &std::fs::read(&class)?)?;
    }
    zip.finish()?;
    Ok(BuildOutput { jar_path, toolchain: "javac".into() })
}

fn which_gradle() -> bool {
    Proc::new(if cfg!(windows) { "gradle.bat" } else { "gradle" })
        .arg("--version")
        .output()
        .map(|o| o.status.success())
        .unwrap_or(false)
}

fn find_gradle_jar(dir: &Path) -> OnyxResult<PathBuf> {
    let libs = dir.join("build").join("libs");
    std::fs::read_dir(&libs)?
        .flatten()
        .map(|e| e.path())
        .find(|p| p.extension().map(|e| e == "jar").unwrap_or(false))
        .ok_or_else(|| OnyxError::NotFound("gradle produced no jar in build/libs".into()))
}

fn collect_java(dir: &Path, out: &mut Vec<PathBuf>) {
    if !dir.is_dir() {
        return;
    }
    if let Ok(entries) = std::fs::read_dir(dir) {
        for entry in entries.flatten() {
            let p = entry.path();
            if p.is_dir() {
                collect_java(&p, out);
            } else if p.extension().map(|e| e == "java").unwrap_or(false) {
                out.push(p);
            }
        }
    }
}

fn walk_files(dir: &Path) -> Vec<PathBuf> {
    let mut out = Vec::new();
    if dir.is_dir() {
        let mut stack = vec![dir.to_path_buf()];
        while let Some(current) = stack.pop() {
            if let Ok(entries) = std::fs::read_dir(&current) {
                for entry in entries.flatten() {
                    let p = entry.path();
                    if p.is_dir() {
                        stack.push(p);
                    } else {
                        out.push(p);
                    }
                }
            }
        }
    }
    out
}
