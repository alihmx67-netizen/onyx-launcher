//! ONYX Diagnostics — crash report analysis, suggestions, repair planning.

pub mod analyzer;
pub mod repair;

pub use analyzer::{DiagnosticReport, CrashAnalyzer};
