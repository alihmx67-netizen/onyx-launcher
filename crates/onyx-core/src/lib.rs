//! ONYX Core — shared foundations: errors, paths, logging, utilities.

pub mod error;
pub mod logging;
pub mod paths;
pub mod util;

pub use error::{OnyxError, OnyxResult};
pub use paths::OnyxPaths;

/// Launcher-wide constants.
pub const APP_NAME: &str = "ONYX Launcher";
pub const APP_ID: &str = "onyx-launcher";
pub const APP_VERSION: &str = env!("CARGO_PKG_VERSION");
pub const USER_AGENT: &str = concat!("ONYX-Launcher/", env!("CARGO_PKG_VERSION"), " (onyx platform)");
