//! Instance repair: verify program files and redownload what is missing or corrupt.
//! NEVER deletes user files (mods/configs/saves are untouched).

use std::path::PathBuf;

use onyx_core::{OnyxError, OnyxResult};
use onyx_download::{CancelToken, ExpectedHashes};
use onyx_versions::profile::OnyxVersionProfile;
use onyx_versions::GameStore;

pub struct RepairPlan {
    pub version_id: String,
    pub missing_client_jar: bool,
    pub missing_libraries: Vec<String>,
    pub corrupt_libraries: Vec<String>,
}

/// Compute what needs repair for an installed version.
pub fn plan_repair(store: &GameStore, version_id: &str) -> OnyxResult<RepairPlan> {
    let dir = store.paths.versions().join(version_id);
    if !dir.exists() {
        return Err(OnyxError::NotFound(format!("version {version_id} is not installed")));
    }
    let profile = OnyxVersionProfile::load(&dir.join("onyx-profile.json"))
        .ok_or_else(|| OnyxError::NotFound("onyx-profile.json missing for version".into()))?;

    let client_jar = dir.join(format!("{version_id}.jar"));
    let missing_client_jar = !client_jar.exists();

    let mut missing_libraries = Vec::new();
    let mut corrupt_libraries = Vec::new();
    for lib in &profile.libraries {
        let path = store.paths.libraries().join(&lib.path);
        if !path.exists() {
            missing_libraries.push(lib.path.clone());
        } else if let Some(sha1) = &lib.sha1 {
            if let Ok(actual) = onyx_core::util::sha1_file(&path) {
                if !actual.eq_ignore_ascii_case(sha1) {
                    corrupt_libraries.push(lib.path.clone());
                }
            }
        }
    }
    Ok(RepairPlan {
        version_id: version_id.into(),
        missing_client_jar,
        missing_libraries,
        corrupt_libraries,
    })
}

/// Execute the repair: redownload damaged/missing program files only.
pub async fn repair(
    store: &GameStore,
    plan: &RepairPlan,
    progress: Option<onyx_download::ProgressFn>,
    cancel: &CancelToken,
) -> OnyxResult<usize> {
    let dir = store.paths.versions().join(&plan.version_id);
    let profile = OnyxVersionProfile::load(&dir.join("onyx-profile.json"))
        .ok_or_else(|| OnyxError::NotFound("profile missing".into()))?;

    let mut jobs = Vec::new();
    if plan.missing_client_jar {
        if let Some(client) = &profile.client {
            jobs.push((
                client.url.clone(),
                dir.join(format!("{}.jar", plan.version_id)),
                ExpectedHashes { sha1: client.sha1.clone(), ..Default::default() },
            ));
        }
    }
    for lib in &profile.libraries {
        if plan.missing_libraries.contains(&lib.path) || plan.corrupt_libraries.contains(&lib.path) {
            jobs.push((
                lib.url.clone(),
                store.paths.libraries().join(&lib.path),
                ExpectedHashes { sha1: lib.sha1.clone(), ..Default::default() },
            ));
        }
    }
    let count = jobs.len();
    if count > 0 {
        let failures = store.downloads.download_batch(jobs, progress, cancel).await;
        if let Some((url, err)) = failures.first() {
            return Err(OnyxError::DownloadFailed { url: url.clone(), reason: err.to_string() });
        }
    }
    Ok(count)
}

/// List candidate crash reports for an instance.
pub fn crash_reports(instance_dir: &PathBuf) -> Vec<PathBuf> {
    let mut out = Vec::new();
    let dirs = [
        instance_dir.join("crash-reports"),
        instance_dir.join("game").join("crash-reports"),
    ];
    for dir in dirs {
        if let Ok(entries) = std::fs::read_dir(&dir) {
            for e in entries.flatten() {
                let p = e.path();
                if p.extension().map(|e| e == "txt").unwrap_or(false) {
                    out.push(p);
                }
            }
        }
    }
    out.sort();
    out
}
