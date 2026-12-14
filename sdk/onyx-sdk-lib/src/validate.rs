//! Validation of mod projects: metadata + entrypoint sources.

use std::path::Path;

use onyx_core::{OnyxError, OnyxResult};
use onyx_mods::metadata::{OnyxModJson, validate_onyx};

pub struct ValidationResult {
    pub ok: bool,
    pub errors: Vec<String>,
}

/// Validate `onyx.mod.json` and project layout of a mod project directory.
pub fn validate_project(dir: &Path) -> OnyxResult<ValidationResult> {
    let meta_path = dir.join("onyx.mod.json");
    if !meta_path.exists() {
        return Err(OnyxError::NotFound(format!(
            "onyx.mod.json not found in {}",
            dir.display()
        )));
    }
    let content = std::fs::read_to_string(&meta_path)?;
    let json: OnyxModJson = serde_json::from_str(&content)
        .map_err(|e| OnyxError::InvalidData(format!("onyx.mod.json is invalid JSON: {e}")))?;

    let mut errors = validate_onyx(&json);

    for (kind, classes) in &json.entrypoints {
        for class in classes {
            let rel = class.replace('.', "/");
            let candidates = [
                dir.join("src").join("main").join("java").join(format!("{rel}.java")),
                dir.join("src").join(format!("{rel}.java")),
                dir.join(format!("{rel}.java")),
            ];
            if !candidates.iter().any(|p| p.exists()) {
                errors.push(format!("{kind} entrypoint class '{class}' not found in sources"));
            }
        }
    }

    Ok(ValidationResult {
        ok: errors.is_empty(),
        errors,
    })
}
