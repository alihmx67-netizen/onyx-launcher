//! Crash report & log analysis with actionable suggestions.

use serde::Serialize;

#[derive(Debug, Clone, Serialize)]
pub struct DiagnosticReport {
    pub summary: String,
    pub cause: String,
    pub severity: String, // info | warning | critical
    pub culprits: Vec<String>,
    pub suggestions: Vec<String>,
    pub java_class_major: Option<u32>,
    pub detected_kind: String,
}

pub struct CrashAnalyzer;

impl CrashAnalyzer {
    /// Analyze a crash report / game log text (raw strings).
    pub fn analyze(text: &str) -> DiagnosticReport {
        let mut report = DiagnosticReport {
            summary: "Unrecognized failure".into(),
            cause: String::new(),
            severity: "warning".into(),
            culprits: Vec::new(),
            suggestions: Vec::new(),
            java_class_major: None,
            detected_kind: "unknown".into(),
        };

        // Out of memory.
        if text.contains("OutOfMemoryError") {
            report.detected_kind = "out-of-memory".into();
            report.severity = "critical".into();
            report.summary = "Ran out of memory (OutOfMemoryError)".into();
            report.cause = "The JVM heap was exhausted by the game + mods.".into();
            report.suggestions = vec![
                "Increase RAM allocation for this instance (Performance page → RAM).".into(),
                "Remove heavy mods or large modpacks from the instance.".into(),
                "Close other memory-hungry apps while playing.".into(),
            ];
            return report;
        }

        // Unsupported class file version → wrong Java.
        if let Some(major) = extract_class_major(text) {
            report.detected_kind = "java-version-mismatch".into();
            report.severity = "critical".into();
            report.java_class_major = Some(major);
            let required = java_major_for_class(major);
            report.summary = format!("Wrong Java version (class file {major} needs Java {required})");
            report.cause = "The installed Java is older than the version required by the game or a mod.".into();
            report.suggestions = vec![
                format!("Install Java {required} (Java Manager downloads it automatically)."),
                "Clear the instance's Java override so ONYX picks the right runtime.".into(),
            ];
            return report;
        }

        // Mod loading failures.
        if let Some(mod_id) = find_between(text, "Failed to load mod ", "\n")
            .or_else(|| find_between(text, "Mod '", "'"))
        {
            report.detected_kind = "mod-load-failure".into();
            report.severity = "critical".into();
            report.culprits.push(mod_id.clone());
            report.summary = format!("Mod '{mod_id}' failed to load");
            report.cause = "The mod crashed during initialization or is incompatible with the loader/game version.".into();
            report.suggestions = vec![
                format!("Remove or update the '{mod_id}' file from this instance's mods folder."),
                "Check the mod's page for the version matching your game + loader.".into(),
                "Run Diagnostics → Repair to validate remaining files.".into(),
            ];
            return report;
        }

        // Missing dependencies from the native loader.
        if text.contains("missing required dependency") || text.contains("Missing or unsupported dependency") {
            report.detected_kind = "missing-dependency".into();
            report.severity = "critical".into();
            report.summary = "A mod is missing a required dependency".into();
            report.cause = "The mods folder is missing a library that another mod requires.".into();
            report.suggestions = vec![
                "Open the Mods page → Conflicts to see exactly what is missing.".into(),
                "Install the missing dependency from Modrinth (ONXY offers it automatically).".into(),
            ];
            return report;
        }

        // Mod conflicts.
        if text.contains("ModResolutionException") || text.contains("conflicting") {
            report.detected_kind = "mod-conflict".into();
            report.severity = "critical".into();
            report.summary = "Two installed mods conflict with each other".into();
            report.suggestions = vec![
                "Check Mods → Conflicts tab; remove one of the conflicting mods.".into(),
            ];
            return report;
        }

        // Graphics / OpenGL.
        if text.contains("GLX") || text.contains("OpenGL") && text.contains("error") {
            report.detected_kind = "graphics-driver".into();
            report.severity = "warning".into();
            report.summary = "Graphics driver problem".into();
            report.suggestions = vec![
                "Update your GPU drivers (NVIDIA/AMD/Intel).".into(),
                "Try Potato/Low performance mode to reduce GPU pressure.".into(),
            ];
            return report;
        }

        // Vanilla game exception with a stack trace.
        if text.contains("Exception") || text.contains("Exit code") {
            report.detected_kind = "game-crash".into();
            report.severity = "critical".into();
            report.summary = "Minecraft crashed".into();
            let culprit = first_mod_reference(text);
            if let Some(c) = culprit {
                report.culprits.push(c.clone());
                report.suggestions.push(format!("Likely caused by '{c}' — try removing it."));
            }
            report.cause = first_exception_line(text).unwrap_or_else(|| "Uncaught exception.".into());
            report.suggestions.push("Send the crash report file from Diagnostics for the exact stack trace.".into());
        }

        report
    }

    /// Analyze the latest.log of an instance dir if present.
    pub fn analyze_instance(instance_dir: &std::path::Path) -> Option<DiagnosticReport> {
        for candidate in [
            instance_dir.join("logs").join("onyx-game.log"),
            instance_dir.join("game").join("logs").join("latest.log"),
            instance_dir.join("logs").join("latest.log"),
        ] {
            if candidate.exists() {
                let text = onyx_core::util::read_text(&candidate);
                if !text.is_empty() {
                    return Some(Self::analyze(&text));
                }
            }
        }
        None
    }

    /// Export a report as markdown.
    pub fn export_markdown(report: &DiagnosticReport) -> String {
        let mut md = String::new();
        md.push_str("# ONYX Crash Diagnostic\n\n");
        md.push_str(&format!("- **Summary:** {}\n", report.summary));
        md.push_str(&format!("- **Kind:** {}\n", report.detected_kind));
        md.push_str(&format!("- **Severity:** {}\n", report.severity));
        if let Some(major) = report.java_class_major {
            md.push_str(&format!("- **Java class major:** {major}\n"));
        }
        md.push_str(&format!("\n## Cause\n{}\n", report.cause));
        if !report.culprits.is_empty() {
            md.push_str("\n## Suspected mods\n");
            for c in &report.culprits {
                md.push_str(&format!("- {c}\n"));
            }
        }
        md.push_str("\n## Suggested fixes\n");
        for (i, s) in report.suggestions.iter().enumerate() {
            md.push_str(&format!("{}. {s}\n", i + 1));
        }
        md
    }
}

fn find_between<'a>(text: &'a str, start: &str, end: &str) -> Option<String> {
    let s = text.find(start)? + start.len();
    let rest = &text[s.min(text.len())..];
    let e = rest.find(end).unwrap_or(rest.len());
    let value = rest[..e].trim().to_string();
    if value.is_empty() {
        None
    } else {
        Some(value)
    }
}

fn extract_class_major(text: &str) -> Option<u32> {
    // Patterns: "Unsupported class file major version 65", "class file version 65.0"
    for line in text.lines() {
        if let Some(idx) = line.find("class file major version") {
            return line[idx + "class file major version".len()..]
                .trim()
                .split(|c: char| !c.is_ascii_digit())
                .next()
                .and_then(|n| n.parse().ok());
        }
        if line.contains("UnsupportedClassVersionError") {
            if let Some(idx) = line.find("version ") {
                return line[idx + "version ".len()..]
                    .trim()
                    .split(|c: char| !c.is_ascii_digit())
                    .next()
                    .and_then(|n| n.parse().ok());
            }
        }
    }
    None
}

fn java_major_for_class(class_major: u32) -> u32 {
    // Class file major 52 = Java 8, 61 = Java 17, 65 = Java 21, 69 = Java 25.
    class_major.saturating_sub(44)
}

fn first_exception_line(text: &str) -> Option<String> {
    text.lines()
        .find(|l| l.contains("Exception") && !l.trim_start().starts_with("at"))
        .map(|l| l.trim().to_string())
}

fn first_mod_reference(text: &str) -> Option<String> {
    // Common mod package roots in stack traces.
    const PREFIXES: &[(&str, &str)] = &[
        ("net.fabricmc.fabric", "fabric-api"),
        ("org.quiltmc.qsl", "quilted-fabric-api"),
        ("net.onyx", "an ONYX native mod"),
    ];
    for (prefix, label) in PREFIXES {
        if text.contains(prefix) {
            return Some((*label).to_string());
        }
    }
    None
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn detects_oom() {
        let report = CrashAnalyzer::analyze("java.lang.OutOfMemoryError: Java heap space");
        assert_eq!(report.detected_kind, "out-of-memory");
        assert!(report.suggestions.iter().any(|s| s.contains("RAM")));
    }

    #[test]
    fn detects_java_mismatch() {
        let report = CrashAnalyzer::analyze("Unsupported class file major version 65");
        assert_eq!(report.detected_kind, "java-version-mismatch");
        assert_eq!(report.java_class_major, Some(65));
        assert!(report.suggestions.iter().any(|s| s.contains("Java 21")));
    }

    #[test]
    fn detects_mod_failure() {
        let report = CrashAnalyzer::analyze("Failed to load mod onyx_first_mod\nCaused by: boom");
        assert_eq!(report.detected_kind, "mod-load-failure");
        assert_eq!(report.culprits, vec!["onyx_first_mod"]);
    }

    #[test]
    fn detects_missing_dependency() {
        let report = CrashAnalyzer::analyze("Missing or unsupported dependency: fabric-api");
        assert_eq!(report.detected_kind, "missing-dependency");
    }

    #[test]
    fn markdown_export() {
        let report = CrashAnalyzer::analyze("java.lang.OutOfMemoryError: metaspace");
        let md = CrashAnalyzer::export_markdown(&report);
        assert!(md.contains("# ONYX Crash Diagnostic"));
        assert!(md.contains("OutOfMemoryError") || md.contains("out-of-memory"));
    }
}
