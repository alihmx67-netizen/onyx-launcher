//! ONYX Instances — isolated game instances with their own dirs, mods and settings.

pub mod store;

pub use store::{Instance, InstanceStore, LoaderKind};
