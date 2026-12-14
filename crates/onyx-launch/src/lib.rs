//! ONYX Launch — builds and runs real Minecraft processes.
//!
//! ONYX Native on top of vanilla is the default loader. Fabric is an optional
//! secondary loader; Quilt/Forge/NeoForge are intentionally NOT part of this
//! product and are rejected with a clear setup message.

pub mod args;
pub mod pipeline;
pub mod profile_export;
pub mod session;

pub use args::{build_game_arguments, build_jvm_arguments, GcPreset};
pub use pipeline::{GameEvent, GameSession, LaunchAccount, LaunchPlan};
pub use session::GameSession as Session;
