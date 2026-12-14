//! ONYX Auth — Microsoft (device code), XBL/XSTS, Minecraft services, offline mode.

pub mod live;
pub mod microsoft;
pub mod offline;
pub mod session_store;
pub mod xbox;

pub use live::MOJANG_LAUNCHER_CLIENT_ID;

pub use microsoft::{AuthClient, AuthError, DeviceCodeStart};
pub use session_store::{Account, SessionStore};
