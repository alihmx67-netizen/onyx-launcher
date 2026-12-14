//! Offline mode accounts (allowed where the target server permits it) — documented limits.

use onyx_core::util::offline_uuid;
use onyx_launch::pipeline::LaunchAccount;

/// Build an offline launch account. Offline mode cannot join servers that
/// require online authentication — that is a Minecraft/server rule, not an ONYX toggle.
pub fn offline_account(name: &str) -> LaunchAccount {
    LaunchAccount::offline(name)
}

/// The offline UUID convention (v3 over `OfflinePlayer:<name>`).
pub fn uuid_for(name: &str) -> String {
    offline_uuid(name).to_string()
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn offline_uuid_convention() {
        // v3 UUID ⇒ version nibble '3'.
        let u = uuid_for("Steve");
        assert!(u.contains("-3"));
        assert_eq!(uuid_for("Steve"), uuid_for("Steve"));
        assert_ne!(uuid_for("Steve"), uuid_for("steve")); // case-sensitive like vanilla
    }

    #[test]
    fn offline_account_fields() {
        let acc = offline_account("Notch");
        assert_eq!(acc.name, "Notch");
        assert!(!acc.online);
        assert!(acc.access_token.is_empty());
        assert_eq!(acc.user_type, "legacy");
    }
}
