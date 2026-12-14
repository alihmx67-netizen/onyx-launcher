//! ONYX Java Runtime — detection and automatic provisioning of Java runtimes.
//!
//! Minecraft versions require different Java majors; this crate detects installed
//! Javas and downloads the right runtime (Adoptium Temurin) when needed.

pub mod adoptium;
pub mod detect;
pub mod rules;

pub use adoptium::AdoptiumProvisioner;
pub use detect::{JavaRuntime, RuntimeManager};
