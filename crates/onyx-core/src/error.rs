//! Unified error type for every ONYX crate.

use thiserror::Error;

pub type OnyxResult<T> = Result<T, OnyxError>;

#[derive(Debug, Error)]
pub enum OnyxError {
    #[error("IO error: {0}")]
    Io(#[from] std::io::Error),

    #[error("HTTP error: {0}")]
    Http(String),

    #[error("HTTP status {status} from {url}")]
    HttpStatus { status: u16, url: String },

    #[error("JSON error: {0}")]
    Json(#[from] serde_json::Error),

    #[error("Not found: {0}")]
    NotFound(String),

    #[error("Invalid data: {0}")]
    InvalidData(String),

    #[error("Version not supported: {0}")]
    UnsupportedVersion(String),

    #[error("Download failed: {url} — {reason}")]
    DownloadFailed { url: String, reason: String },

    #[error("Hash mismatch for {path}: expected {expected}, got {actual}")]
    HashMismatch {
        path: String,
        expected: String,
        actual: String,
    },

    #[error("Launch failed: {0}")]
    Launch(String),

    #[error("Auth error: {0}")]
    Auth(String),

    #[error("Setup required: {0}")]
    SetupNeeded(String),

    #[error("Conflict: {0}")]
    Conflict(String),

    #[error("Operation cancelled")]
    Cancelled,

    #[error("Rate limited by {host} — retry after {seconds}s")]
    RateLimited { host: String, seconds: u64 },

    #[error("Loader error: {0}")]
    Loader(String),

    #[error("Archive error: {0}")]
    Archive(String),

    #[error("Server error: {0}")]
    Server(String),

    #[error("{0}")]
    Other(String),
}

impl From<reqwest::Error> for OnyxError {
    fn from(e: reqwest::Error) -> Self {
        OnyxError::Http(e.to_string())
    }
}

impl From<rusqlite::Error> for OnyxError {
    fn from(e: rusqlite::Error) -> Self {
        OnyxError::Other(format!("database: {e}"))
    }
}

impl From<zip::result::ZipError> for OnyxError {
    fn from(e: zip::result::ZipError) -> Self {
        OnyxError::Archive(e.to_string())
    }
}

impl OnyxError {
    /// True when the error is a transient network issue that can be retried.
    pub fn is_transient(&self) -> bool {
        matches!(self, OnyxError::Http(_) | OnyxError::RateLimited { .. })
    }
}
