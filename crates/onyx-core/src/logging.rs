//! Logging setup: stdout + rolling file in the ONYX logs directory.

use std::sync::OnceLock;

use tracing_subscriber::{fmt, layer::SubscriberExt, util::SubscriberInitExt, EnvFilter};

static INIT: OnceLock<()> = OnceLock::new();

/// Initialise tracing to stdout and to `logs/onyx-latest.log`.
pub fn init(log_path: &std::path::Path) {
    if INIT.get().is_some() {
        return;
    }
    let file = std::fs::File::create(log_path).ok();
    let file_layer = file.map(|f| fmt::layer().with_writer(std::sync::Mutex::new(f)).with_ansi(false));

    let filter = EnvFilter::try_from_default_env().unwrap_or_else(|_| EnvFilter::new("info"));

    let registry = tracing_subscriber::registry().with(filter).with(
        fmt::layer()
            .with_target(false)
            .with_writer(std::io::stdout),
    );
    match file_layer {
        Some(l) => registry.with(l).init(),
        None => registry.init(),
    }
    let _ = INIT.set(());
}
