//! ONYX Performance Engine — hardware detection, JVM presets, monitoring.

pub mod detect;
pub mod presets;

pub use detect::HardwareInfo;
pub use presets::{PerfMode, PerfPreset};
