//! Account store: multiple accounts, secure token storage via OS keyring, switching.

use std::path::PathBuf;

use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};

use onyx_core::{OnyxError, OnyxResult};

/// A signed-in account (tokens live in the OS keyring, metadata here).
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Account {
    pub id: String,
    pub name: String,
    pub uuid: String,
    pub kind: AccountKind,
    pub skin_url: Option<String>,
    pub added_at: DateTime<Utc>,
    pub last_used: DateTime<Utc>,
    /// Never serialized to disk — refresh tokens live only in the OS keyring.
    #[serde(skip)]
    pub ms_refresh_token: Option<String>,
    pub mc_token_expires_at: Option<DateTime<Utc>>,
    pub active: bool,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum AccountKind {
    Microsoft,
    Offline,
}

const KEYRING_SERVICE: &str = "onyx-launcher";

/// Account registry + OS-keyring backed secrets.
pub struct SessionStore {
    data_path: PathBuf,
}

impl SessionStore {
    pub fn new(data_path: PathBuf) -> Self {
        Self { data_path }
    }

    fn load_all(&self) -> Vec<Account> {
        onyx_core::util::read_json::<Vec<Account>>(&self.data_path).unwrap_or_default()
    }

    fn save_all(&self, accounts: &Vec<Account>) -> OnyxResult<()> {
        if let Some(parent) = self.data_path.parent() {
            std::fs::create_dir_all(parent)?;
        }
        onyx_core::util::write_json(&self.data_path, accounts)?;
        Ok(())
    }

    pub fn list(&self) -> Vec<Account> {
        self.load_all()
    }

    pub fn active(&self) -> Option<Account> {
        self.load_all().into_iter().find(|a| a.active)
    }

    pub fn get(&self, id: &str) -> Option<Account> {
        self.load_all().into_iter().find(|a| a.id == id)
    }

    /// Refresh cached profile fields after a successful Microsoft session
    /// refresh. Active state and the original id are preserved.
    pub fn update_profile(
        &self,
        id: &str,
        name: &str,
        uuid: &str,
        skin_url: Option<String>,
        token_expires_at: Option<DateTime<Utc>>,
    ) -> OnyxResult<()> {
        let mut accounts = self.load_all();
        let account = accounts
            .iter_mut()
            .find(|a| a.id == id)
            .ok_or_else(|| OnyxError::NotFound(format!("account {id}")))?;
        account.name = name.to_string();
        account.uuid = uuid.to_string();
        account.skin_url = skin_url;
        account.mc_token_expires_at = token_expires_at;
        account.last_used = Utc::now();
        self.save_all(&accounts)
    }

    pub fn add_or_replace(&self, mut account: Account) -> OnyxResult<Account> {
        let mut accounts = self.load_all();
        // Replacing the active account must not clear active state; adding a
        // new account only becomes active when no other account is active.
        let was_active = accounts.iter().any(|a| a.active && a.id == account.id);
        account.active = was_active || accounts.iter().all(|a| !a.active);
        accounts.retain(|a| a.id != account.id);
        accounts.push(account.clone());
        self.save_all(&accounts)?;
        Ok(account)
    }

    pub fn switch(&self, id: &str) -> OnyxResult<Account> {
        let mut accounts = self.load_all();
        let mut target = None;
        for a in &mut accounts {
            if a.id == id {
                a.active = true;
                target = Some(a.clone());
            } else {
                a.active = false;
            }
        }
        let account = target.ok_or_else(|| OnyxError::NotFound(format!("account {id}")))?;
        self.save_all(&accounts)?;
        Ok(account)
    }

    pub fn remove(&self, id: &str) -> OnyxResult<()> {
        let mut accounts = self.load_all();
        accounts.retain(|a| a.id != id);
        self.save_all(&accounts)?;
        self.delete_tokens(id);
        Ok(())
    }

    /// Chunk size for keyring entries. Windows Credential Manager limits one
    /// credential blob to 2560 bytes (UTF-16 ⇒ 1280 chars), so long token
    /// payloads are split across several entries.
    const CHUNK: usize = 1000;

    /// Store Microsoft tokens securely in the OS keyring (chunked).
    pub fn store_tokens(&self, account_id: &str, json: &str) -> OnyxResult<()> {
        self.delete_tokens(account_id);
        let bytes = json.as_bytes();
        let chunks: Vec<&[u8]> = bytes.chunks(Self::CHUNK).collect();
        for (i, chunk) in chunks.iter().enumerate() {
            let part = String::from_utf8(chunk.to_vec())
                .map_err(|_| OnyxError::Auth("token payload is not valid UTF-8".into()))?;
            let entry = keyring::Entry::new(KEYRING_SERVICE, &format!("ms-tokens-{account_id}-{i}"))
                .map_err(|e| OnyxError::Auth(format!("keyring unavailable: {e}")))?;
            entry
                .set_password(&part)
                .map_err(|e| OnyxError::Auth(format!("keyring write failed: {e}")))?;
        }
        Ok(())
    }

    /// Load Microsoft tokens from the OS keyring.
    pub fn load_tokens(&self, account_id: &str) -> OnyxResult<Option<String>> {
        let mut out = String::new();
        let mut i = 0usize;
        loop {
            let entry = keyring::Entry::new(KEYRING_SERVICE, &format!("ms-tokens-{account_id}-{i}"))
                .map_err(|e| OnyxError::Auth(format!("keyring unavailable: {e}")))?;
            match entry.get_password() {
                Ok(part) => {
                    out.push_str(&part);
                    i += 1;
                }
                Err(keyring::Error::NoEntry) => break,
                Err(e) => return Err(OnyxError::Auth(format!("keyring read failed: {e}"))),
            }
            if i > 64 {
                return Err(OnyxError::Auth("token chunk count out of range".into()));
            }
        }
        if out.is_empty() {
            Ok(None)
        } else {
            Ok(Some(out))
        }
    }

    /// Remove all token chunks of an account (ignores missing entries).
    pub fn delete_tokens(&self, account_id: &str) {
        for i in 0..64usize {
            if let Ok(entry) = keyring::Entry::new(KEYRING_SERVICE, &format!("ms-tokens-{account_id}-{i}")) {
                let _ = entry.delete_credential();
            }
        }
        if let Ok(entry) = keyring::Entry::new(KEYRING_SERVICE, &format!("ms-tokens-{account_id}")) {
            let _ = entry.delete_credential();
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn tmp_store() -> (SessionStore, PathBuf) {
        let dir = std::env::temp_dir().join(format!("onyx-auth-{}", uuid::Uuid::new_v4()));
        std::fs::create_dir_all(&dir).unwrap();
        let store = SessionStore::new(dir.join("accounts.json"));
        (store, dir)
    }

    #[test]
    fn account_lifecycle() {
        let (store, dir) = tmp_store();
        let a1 = Account {
            id: "acc-1".into(),
            name: "Steve".into(),
            uuid: "u1".into(),
            kind: AccountKind::Microsoft,
            skin_url: None,
            added_at: Utc::now(),
            last_used: Utc::now(),
            ms_refresh_token: None,
            mc_token_expires_at: None,
            active: false,
        };
        let a2 = Account {
            id: "acc-2".to_string(),
            name: "Alex".into(),
            uuid: "u2".into(),
            kind: AccountKind::Offline,
            skin_url: None,
            added_at: Utc::now(),
            last_used: Utc::now(),
            ms_refresh_token: None,
            mc_token_expires_at: None,
            active: false,
        };
        store.add_or_replace(a1).unwrap();
        store.add_or_replace(a2).unwrap();
        // First added becomes active.
        assert!(store.list().iter().find(|a| a.id == "acc-1").unwrap().active);

        let switched = store.switch("acc-2").unwrap();
        assert_eq!(switched.id, "acc-2");
        assert!(store.active().unwrap().id == "acc-2");

        store.remove("acc-2").unwrap();
        assert_eq!(store.list().len(), 1);
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn replacing_the_active_account_keeps_it_active() {
        let (store, dir) = tmp_store();
        let account = |name: &str| Account {
            id: "acc-1".into(),
            name: name.into(),
            uuid: "uuid-1".into(),
            kind: AccountKind::Microsoft,
            skin_url: None,
            added_at: Utc::now(),
            last_used: Utc::now(),
            ms_refresh_token: None,
            mc_token_expires_at: None,
            active: false,
        };
        store.add_or_replace(account("Steve")).unwrap();
        assert_eq!(store.active().unwrap().name, "Steve");

        store.add_or_replace(account("SteveRenamed")).unwrap();
        let active = store.active().expect("replacing the active account must keep one active");
        assert_eq!(active.name, "SteveRenamed");
        assert_eq!(store.list().len(), 1);
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn update_profile_preserves_active_account() {
        let (store, dir) = tmp_store();
        let make = |id: &str, name: &str, kind: AccountKind| Account {
            id: id.into(),
            name: name.into(),
            uuid: format!("uuid-{id}"),
            kind,
            skin_url: None,
            added_at: Utc::now(),
            last_used: Utc::now(),
            ms_refresh_token: None,
            mc_token_expires_at: None,
            active: false,
        };
        store.add_or_replace(make("acc-1", "OldName", AccountKind::Microsoft)).unwrap();
        store.add_or_replace(make("acc-2", "Alex", AccountKind::Offline)).unwrap();
        store.switch("acc-2").unwrap();

        store
            .update_profile(
                "acc-1",
                "NewName",
                "uuid-new",
                Some("https://example.invalid/skin.png".into()),
                Some(Utc::now()),
            )
            .unwrap();

        let updated = store.get("acc-1").unwrap();
        assert_eq!(updated.name, "NewName");
        assert_eq!(updated.uuid, "uuid-new");
        assert!(updated.skin_url.is_some());
        assert!(!updated.active, "profile refresh must not change the active account");
        assert_eq!(store.active().unwrap().id, "acc-2");

        assert!(store.update_profile("missing", "x", "y", None, None).is_err());
        let _ = std::fs::remove_dir_all(&dir);
    }

    #[test]
    fn token_store_roundtrip_or_skip() {
        let (store, dir) = tmp_store();
        match store.store_tokens("acc-test", r#"{"a":1}"#) {
            Ok(()) => {
                let loaded = store.load_tokens("acc-test").unwrap();
                assert_eq!(loaded, Some(r#"{"a":1}"#.to_string()));
                store.remove("acc-test").unwrap();
            }
            // CI sandboxes without keyring: not a failure, document it.
            Err(_) => {}
        }
        let _ = std::fs::remove_dir_all(&dir);
    }
}
