//! Shared helpers: hashing, atomic file IO, JSON persistence, misc.

use std::io::Read;
use std::path::{Path, PathBuf};

use sha1::Digest;
pub use sha1::Sha1 as HasherSha1;
pub use sha2::Sha256 as HasherSha256;

/// SHA-256 of a file, hex encoded.
pub fn sha256_file(path: &Path) -> std::io::Result<String> {
    hash_file::<sha2::Sha256>(path)
}

/// SHA-1 of a file, hex encoded.
pub fn sha1_file(path: &Path) -> std::io::Result<String> {
    hash_file::<sha1::Sha1>(path)
}

fn hash_file<D: Digest>(path: &Path) -> std::io::Result<String> {
    let mut file = std::fs::File::open(path)?;
    let mut hasher = D::new();
    let mut buf = [0u8; 64 * 1024];
    loop {
        let n = file.read(&mut buf)?;
        if n == 0 {
            break;
        }
        hasher.update(&buf[..n]);
    }
    Ok(hex::encode(hasher.finalize()))
}

/// Write a file atomically: write to a temp file in the same directory, then rename.
pub fn atomic_write(path: &Path, data: &[u8]) -> std::io::Result<()> {
    if let Some(parent) = path.parent() {
        std::fs::create_dir_all(parent)?;
    }
    let tmp = temp_sibling(path);
    std::fs::write(&tmp, data)?;
    match std::fs::rename(&tmp, path) {
        Ok(()) => Ok(()),
        Err(_) => {
            // Windows rename fails if destination exists — remove then retry.
            let _ = std::fs::remove_file(path);
            std::fs::rename(&tmp, path)
        }
    }
}

fn temp_sibling(path: &Path) -> PathBuf {
    let name = path
        .file_name()
        .map(|n| n.to_string_lossy().into_owned())
        .unwrap_or_else(|| "file".into());
    path.with_file_name(format!(".{}.onyxtmp", name))
}

/// Read JSON from disk; `None` when missing.
pub fn read_json<T: serde::de::DeserializeOwned>(path: &Path) -> Option<T> {
    let mut data = std::fs::read(path).ok()?;
    // Windows tools (PowerShell 5 `Set-Content -Encoding utf8`) prepend a BOM;
    // serde_json rejects it, which used to silently drop whole files (accounts).
    if data.starts_with(&[0xEF, 0xBB, 0xBF]) {
        data.drain(..3);
    }
    serde_json::from_slice(&data).ok()
}

/// Write JSON to disk atomically.
pub fn write_json<T: serde::Serialize>(path: &Path, value: &T) -> std::io::Result<()> {
    let data = serde_json::to_vec_pretty(value)?;
    atomic_write(path, &data)
}

/// Read a string file; empty string when missing.
pub fn read_text(path: &Path) -> String {
    std::fs::read_to_string(path).unwrap_or_default()
}

/// ISO-8601 UTC timestamp of "now".
pub fn now_iso() -> String {
    chrono::Utc::now().to_rfc3339_opts(chrono::SecondsFormat::Secs, true)
}

/// Format a byte count in human readable form.
pub fn human_size(bytes: u64) -> String {
    const UNITS: [&str; 5] = ["B", "KB", "MB", "GB", "TB"];
    let mut size = bytes as f64;
    let mut unit = 0usize;
    while size >= 1024.0 && unit < UNITS.len() - 1 {
        size /= 1024.0;
        unit += 1;
    }
    if unit == 0 {
        format!("{bytes} B")
    } else {
        format!("{size:.1} {}", UNITS[unit])
    }
}

/// Move a file/dir into a trash directory instead of deleting (user files are never destroyed).
pub fn move_to_trash(path: &Path, trash_dir: &Path) -> std::io::Result<PathBuf> {
    std::fs::create_dir_all(trash_dir)?;
    let name = path
        .file_name()
        .map(|n| n.to_string_lossy().into_owned())
        .unwrap_or_else(|| "item".into());
    let mut target = trash_dir.join(&name);
    // Avoid overwriting an existing trashed item.
    let mut counter = 1u32;
    while target.exists() {
        let stem = Path::new(&name)
            .file_stem()
            .map(|s| s.to_string_lossy().into_owned())
            .unwrap_or_else(|| "item".into());
        let ext = Path::new(&name)
            .extension()
            .map(|s| format!(".{}", s.to_string_lossy()))
            .unwrap_or_default();
        target = trash_dir.join(format!("{stem} ({counter}){ext}"));
        counter += 1;
    }
    std::fs::rename(path, &target)?;
    Ok(target)
}

/// Delete a directory tree (launcher-managed program files only).
pub fn remove_tree(path: &Path) -> std::io::Result<()> {
    if path.exists() {
        if path.is_dir() {
            std::fs::remove_dir_all(path)
        } else {
            std::fs::remove_file(path)
        }
    } else {
        Ok(())
    }
}

/// Copy a directory tree recursively.
pub fn copy_tree(src: &Path, dst: &Path) -> std::io::Result<()> {
    if !src.is_dir() {
        return Ok(());
    }
    std::fs::create_dir_all(dst)?;
    for entry in std::fs::read_dir(src)? {
        let entry = entry?;
        let ty = entry.file_type()?;
        let to = dst.join(entry.file_name());
        if ty.is_dir() {
            copy_tree(&entry.path(), &to)?;
        } else {
            std::fs::copy(entry.path(), &to)?;
        }
    }
    Ok(())
}

/// Compute the vanilla-compatible offline player UUID (UUID v3 of `OfflinePlayer:<name>`).
pub fn offline_uuid(name: &str) -> uuid::Uuid {
    // Match the classic convention used by offline servers: v3 UUID over "OfflinePlayer:<name>".
    let mut namespace: uuid::Uuid = uuid::Uuid::new_v3(&uuid::Uuid::nil(), b"OfflinePlayer");
    let _ = &mut namespace;
    uuid::Uuid::new_v3(&uuid::Uuid::nil(), format!("OfflinePlayer:{name}").as_bytes())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn atomic_write_creates_file() {
        let tmp = std::env::temp_dir().join(format!("onyx-aw-{}", uuid::Uuid::new_v4()));
        let file = tmp.join("nested").join("test.txt");
        atomic_write(&file, b"hello").unwrap();
        assert_eq!(std::fs::read(&file).unwrap(), b"hello");
        // Overwrite still works.
        atomic_write(&file, b"world").unwrap();
        assert_eq!(std::fs::read(&file).unwrap(), b"world");
        let _ = std::fs::remove_dir_all(&tmp);
    }

    #[test]
    fn sha_known_vector() {
        let tmp = std::env::temp_dir().join(format!("onyx-sha-{}", uuid::Uuid::new_v4()));
        std::fs::create_dir_all(&tmp).unwrap();
        let f = tmp.join("a.txt");
        std::fs::write(&f, b"abc").unwrap();
        assert_eq!(
            sha256_file(&f).unwrap(),
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        );
        assert_eq!(sha1_file(&f).unwrap(), "a9993e364706816aba3e25717850c26c9cd0d89d");
        let _ = std::fs::remove_dir_all(&tmp);
    }

    #[test]
    fn human_sizes() {
        assert_eq!(human_size(0), "0 B");
        assert_eq!(human_size(1024), "1.0 KB");
        assert_eq!(human_size(5 * 1024 * 1024), "5.0 MB");
    }

    #[test]
    fn offline_uuid_deterministic() {
        assert_eq!(offline_uuid("Notch"), offline_uuid("Notch"));
        assert_ne!(offline_uuid("Notch"), offline_uuid("Other"));
        let u = offline_uuid("Notch");
        assert_eq!(u.to_string().len(), 36);
    }
}
