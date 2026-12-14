//! Java runtime detection: PATH, JAVA_HOME and common install locations.

use std::path::{Path, PathBuf};

use serde::{Deserialize, Serialize};
use tokio::process::Command;

/// An installed Java runtime.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct JavaRuntime {
    /// Path to the java executable.
    pub java_exe: PathBuf,
    /// Home directory of the JDK/JRE.
    pub home: PathBuf,
    /// e.g. 21 for "21.0.5".
    pub major: u32,
    /// e.g. "21.0.5".
    pub full_version: String,
    pub vendor: String,
}

impl JavaRuntime {
    pub async fn probe(java_exe: PathBuf) -> Option<Self> {
        let output = Command::new(&java_exe)
            .arg("-XshowSettings:properties")
            .arg("-version")
            .output()
            .await
            .ok()?;
        let text = format!(
            "{}{}",
            String::from_utf8_lossy(&output.stdout),
            String::from_utf8_lossy(&output.stderr)
        );
        let (full_version, _) = parse_java_info(&text)?;
        let major = major_from_version(&full_version);
        let home = java_exe
            .parent()
            .and_then(|p| p.parent())
            .map(|p| p.to_path_buf())
            .unwrap_or_else(|| PathBuf::from("."));
        let vendor = guess_vendor(&home);
        Some(Self {
            java_exe,
            home,
            major,
            full_version,
            vendor,
        })
    }
}

/// Extract `java.version` from `-XshowSettings:properties` output.
fn parse_java_info(text: &str) -> Option<(String, String)> {
    for line in text.lines() {
        let line = line.trim();
        if let Some(rest) = line.strip_prefix("java.version = ") {
            return Some((rest.trim().to_string(), line.to_string()));
        }
        // Fallback for plain `java -version` output: openjdk version "21.0.5" ...
        if let Some(rest) = line.split(" version \"").nth(1) {
            let version = rest.split('"').next()?.to_string();
            return Some((version, line.to_string()));
        }
    }
    None
}

/// "21.0.5" → 21, "1.8.0_402" → 8.
pub fn major_from_version(version: &str) -> u32 {
    let mut parts = version.split(|c| c == '.' || c == '_');
    let first = parts.next().unwrap_or("0");
    let second = parts.next().unwrap_or("0");
    if first == "1" {
        second.parse().unwrap_or(8)
    } else {
        first.parse().unwrap_or(0)
    }
}

fn guess_vendor(home: &Path) -> String {
    let s = home.to_string_lossy().to_lowercase();
    if s.contains("temurin") || s.contains("adoptium") {
        "Eclipse Temurin".into()
    } else if s.contains("zulu") {
        "Azul Zulu".into()
    } else if s.contains("corretto") {
        "Amazon Corretto".into()
    } else if s.contains("oracle") {
        "Oracle".into()
    } else if s.contains("onyx") {
        "ONYX (Adoptium Temurin)".into()
    } else {
        "OpenJDK".into()
    }
}

/// Scans the machine for installed Java runtimes.
pub struct RuntimeManager {
    runtimes_dir: PathBuf,
}

impl RuntimeManager {
    pub fn new(runtimes_dir: PathBuf) -> Self {
        Self { runtimes_dir }
    }

    /// All discovered runtimes: PATH, JAVA_HOME, common dirs and ONYX-managed ones.
    pub async fn detect_all(&self) -> Vec<JavaRuntime> {
        let mut candidates: Vec<PathBuf> = Vec::new();

        // JAVA_HOME
        if let Ok(home) = std::env::var("JAVA_HOME") {
            let home = PathBuf::from(home);
            let exe = home.join(bin_dir_name()).join(java_exe_name());
            candidates.push(exe.clone());
        }

        // PATH via `where java` / `which java`.
        if let Ok(output) = Command::new(if cfg!(windows) { "where" } else { "which" })
            .arg("java")
            .output()
            .await
        {
            let text = String::from_utf8_lossy(&output.stdout);
            for line in text.lines() {
                let line = line.trim();
                if !line.is_empty() {
                    candidates.push(PathBuf::from(line));
                }
            }
        }

        // Common install locations.
        for dir in common_java_dirs() {
            if let Ok(entries) = std::fs::read_dir(&dir) {
                for entry in entries.flatten() {
                    candidates.push(entry.path().join(bin_dir_name()).join(java_exe_name()));
                }
            }
        }

        // ONYX-managed runtimes.
        if let Ok(entries) = std::fs::read_dir(&self.runtimes_dir) {
            for entry in entries.flatten() {
                candidates.push(entry.path().join(bin_dir_name()).join(java_exe_name()));
            }
        }

        // Probe unique existing candidates.
        let mut seen = std::collections::HashSet::new();
        let mut runtimes = Vec::new();
        for c in candidates {
            if c.exists() && seen.insert(c.clone()) {
                if let Some(rt) = JavaRuntime::probe(c).await {
                    runtimes.push(rt);
                }
            }
        }
        runtimes.sort_by(|a, b| a.major.cmp(&b.major));
        runtimes
    }

    /// Find an installed runtime with the required major version.
    pub async fn find_major(&self, major: u32) -> Option<JavaRuntime> {
        let all = self.detect_all().await;
        all.into_iter()
            .find(|rt| rt.major == major)
    }

    pub fn managed_dir_for(&self, major: u32) -> PathBuf {
        self.runtimes_dir.join(format!("java-{major}"))
    }
}

fn bin_dir_name() -> &'static str {
    "bin"
}

pub fn java_exe_name() -> &'static str {
    if cfg!(windows) {
        "java.exe"
    } else {
        "java"
    }
}

fn common_java_dirs() -> Vec<PathBuf> {
    let mut dirs = Vec::new();
    if cfg!(windows) {
        if let Some(pf) = std::env::var_os("ProgramFiles") {
            let pf = PathBuf::from(pf);
            for sub in ["Java", "Eclipse Adoptium", "Zulu", "Amazon Corretto", "Microsoft", "BellSoft"] {
                dirs.push(pf.join(sub));
            }
        }
        if let Some(lpd) = std::env::var_os("ProgramFiles(x86)") {
            dirs.push(PathBuf::from(lpd).join("Java"));
        }
    } else if cfg!(target_os = "macos") {
        dirs.push(PathBuf::from("/Library/Java/JavaVirtualMachines"));
    } else {
        for dir in [
            "/usr/lib/jvm",
            "/opt/java",
            "/opt/adoptium",
            "/snap/jdk",
        ] {
            dirs.push(PathBuf::from(dir));
        }
    }
    dirs
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn major_parsing() {
        assert_eq!(major_from_version("21.0.5"), 21);
        assert_eq!(major_from_version("1.8.0_402"), 8);
        assert_eq!(major_from_version("17.0.9"), 17);
        assert_eq!(major_from_version("25.0.5"), 25);
    }

    #[test]
    fn parse_showsettings_output() {
        let text = "    java.version = 21.0.5\n    java.vendor = Temurin\n";
        let (v, _) = parse_java_info(text).unwrap();
        assert_eq!(v, "21.0.5");
    }

    #[test]
    fn parse_plain_version_output() {
        let text = "openjdk version \"25.0.5\" 2026-10-20\n";
        let (v, _) = parse_java_info(text).unwrap();
        assert_eq!(v, "25.0.5");
    }

    #[tokio::test]
    async fn detection_finds_system_java() {
        let mgr = RuntimeManager::new(std::env::temp_dir().join(format!("onyx-rt-{}", uuid::Uuid::new_v4())));
        let runtimes = mgr.detect_all().await;
        assert!(!runtimes.is_empty(), "at least the system JDK must be found");
        assert!(runtimes.iter().all(|r| r.major > 0));
    }
}
