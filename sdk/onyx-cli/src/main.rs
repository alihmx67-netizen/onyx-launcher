//! ONYX CLI — the mod developer toolkit. Thin wrapper over `onyx-sdk-lib`.

use std::path::PathBuf;

use clap::{Parser, Subcommand};

#[derive(Parser)]
#[command(name = "onyx", version, about = "ONYX Mod SDK CLI")]
struct Cli {
    #[command(subcommand)]
    command: Command,
}

#[derive(Subcommand)]
enum Command {
    /// Mod development commands.
    Mod {
        #[command(subcommand)]
        action: ModCommand,
    },
    /// SDK info.
    Info,
}

#[derive(Subcommand)]
enum ModCommand {
    /// Create a new mod project.
    Init {
        /// Mod id: lowercase [a-z0-9_-], max 64 chars.
        id: String,
        /// Target directory (defaults to ./<id>).
        #[arg(long)]
        dir: Option<String>,
        /// Template: onyx mod templates
        #[arg(long, default_value = "basic")]
        template: String,
        /// Language: java | kotlin
        #[arg(long, default_value = "java")]
        lang: String,
    },
    /// List available templates.
    Templates,
    /// Build the mod (Gradle when available, else javac + jar).
    Build {
        #[arg(long, default_value = ".")]
        dir: String,
    },
    /// Validate onyx.mod.json + layout.
    Validate {
        #[arg(long, default_value = ".")]
        dir: String,
    },
    /// Package for distribution (build + zip).
    Package {
        #[arg(long, default_value = ".")]
        dir: String,
    },
}

fn main() {
    let cli = Cli::parse();
    let code = match run(cli.command) {
        Ok(()) => 0,
        Err(e) => {
            eprintln!("[ONYX] error: {e}");
            1
        }
    };
    std::process::exit(code);
}

fn run(cmd: Command) -> Result<(), String> {
    match cmd {
        Command::Info => {
            println!("ONYX Mod SDK v{}", onyx_core::APP_VERSION);
            println!("Loader API: 1.0.0");
            println!("Templates: {}", onyx_sdk_lib::TEMPLATES.join(", "));
            Ok(())
        }
        Command::Mod { action } => match action {
            ModCommand::Templates => {
                for t in onyx_sdk_lib::TEMPLATES {
                    println!("{t}");
                }
                Ok(())
            }
            ModCommand::Init { id, dir, template, lang } => {
                let project = PathBuf::from(dir.unwrap_or_else(|| id.clone()));
                onyx_sdk_lib::templates::generate(&project, &id, &template, &lang)
                    .map_err(|e| e.to_string())?;
                println!("[ONYX] mod project created: {}", project.display());
                println!("       next: cd {} && onyx mod build", project.display());
                Ok(())
            }
            ModCommand::Build { dir } => {
                let out = onyx_sdk_lib::build::build(&PathBuf::from(dir)).map_err(|e| e.to_string())?;
                println!("[ONYX] build OK ({}) → {}", out.toolchain, out.jar_path.display());
                Ok(())
            }
            ModCommand::Validate { dir } => {
                let result =
                    onyx_sdk_lib::validate::validate_project(&PathBuf::from(dir)).map_err(|e| e.to_string())?;
                if result.ok {
                    println!("[ONYX] OK: project is valid");
                    Ok(())
                } else {
                    for e in &result.errors {
                        eprintln!("[ONYX] ERROR: {e}");
                    }
                    Err(format!("validation failed with {} error(s)", result.errors.len()))
                }
            }
            ModCommand::Package { dir } => {
                let path = PathBuf::from(&dir);
                let out = onyx_sdk_lib::build::build(&path).map_err(|e| e.to_string())?;
                let meta: onyx_mods::metadata::OnyxModJson = serde_json::from_str(
                    &std::fs::read_to_string(path.join("onyx.mod.json")).map_err(|e| e.to_string())?,
                )
                .map_err(|e| e.to_string())?;
                let dist = path.join("dist");
                let _ = std::fs::create_dir_all(&dist);
                let zip_path = dist.join(format!("{}-{}-package.zip", meta.id, meta.version));
                let file = std::fs::File::create(&zip_path).map_err(|e| e.to_string())?;
                let mut zip = zip::ZipWriter::new(file);
                let jar = out.jar_path;
                zip.start_file(
                    jar.file_name().unwrap().to_string_lossy(),
                    zip::write::SimpleFileOptions::default(),
                )
                .map_err(|e| e.to_string())?;
                std::io::Write::write_all(&mut zip, &std::fs::read(&jar).map_err(|e| e.to_string())?)
                    .map_err(|e| e.to_string())?;
                zip.finish().map_err(|e| e.to_string())?;
                println!("[ONYX] package ready → {}", zip_path.display());
                Ok(())
            }
        },
    }
}
