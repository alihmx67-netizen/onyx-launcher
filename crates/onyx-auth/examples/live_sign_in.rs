//! End-to-end run of the launcher sign-in with the real product code.
//!
//!   cargo run -p onyx-auth --example live_sign_in -- start
//!   (sign in / get the code from the browser)
//!   cargo run -p onyx-auth --example live_sign_in -- finish "<code or redirect url>"

use onyx_auth::live;
use onyx_auth::session_store::{Account, AccountKind, SessionStore};

fn main() {
    let mode = std::env::args().nth(1).unwrap_or_default();
    let file = std::env::temp_dir().join("onyx-live-start.json");
    match mode.as_str() {
        "start" => {
            let s = live::start();
            std::fs::write(&file, serde_json::to_string(&s).unwrap()).unwrap();
            println!("{}", s.url);
        }
        "finish" => {
            let pasted = std::env::args().nth(2).expect("code or url");
            let text = std::fs::read_to_string(&file).expect("run start first");
            let start: live::LiveSignInStart = serde_json::from_str(&text).expect("start json");
            let code = live::extract_code(&pasted).expect("code");
            let http = onyx_http::HttpClient::default();
            let rt = tokio::runtime::Builder::new_current_thread()
                .enable_all()
                .build()
                .unwrap();
            let result = rt.block_on(async {
                let tokens = live::exchange(&http, &code, &start.verifier).await?;
                live::complete(&http, &tokens).await
            });
            match result {
                Ok(profile) => {
                    let paths = onyx_core::OnyxPaths::detect();
                    let _ = paths.ensure_all();
                    let store = SessionStore::new(paths.data().join("accounts.json"));
                    let account = Account {
                        id: profile.uuid.clone(),
                        name: profile.name.clone(),
                        uuid: profile.uuid.clone(),
                        kind: AccountKind::Microsoft,
                        skin_url: profile.skin_url.clone(),
                        added_at: chrono::Utc::now(),
                        last_used: chrono::Utc::now(),
                        ms_refresh_token: Some(profile.refresh_token.clone()),
                        mc_token_expires_at: Some(chrono::Utc::now() + chrono::Duration::hours(24)),
                        active: false,
                    };
                    let tokens = serde_json::json!({
                        "mc_access_token": profile.mc_access_token,
                        "refresh_token": profile.refresh_token,
                    });
                    store.store_tokens(&account.id, &tokens.to_string()).expect("keyring write");
                    let saved = store.add_or_replace(account).expect("save account");
                    println!(
                        "SIGNED IN: {} ({}) skin={} cape={}",
                        saved.name,
                        saved.id,
                        profile.skin_url.is_some(),
                        profile.cape_url.is_some()
                    );
                }
                Err(e) => {
                    println!("SIGN-IN FAILED: {e}");
                    std::process::exit(1);
                }
            }
            let _ = std::fs::remove_file(&file);
        }
        "restore" => {
            // Rebuild accounts.json from the tokens already stored in the OS
            // keyring (e.g. after the metadata file was lost); also switches
            // the restored Microsoft account to active.
            let id = std::env::args()
                .nth(2)
                .unwrap_or_else(|| "03a7a9d961d549ffb73476bb0a1d0cbd".into());
            let paths = onyx_core::OnyxPaths::detect();
            let _ = paths.ensure_all();
            let store = SessionStore::new(paths.data().join("accounts.json"));
            let raw = match store.load_tokens(&id) {
                Ok(Some(v)) => v,
                _ => {
                    println!("RESTORE FAILED: no stored tokens for {id}");
                    std::process::exit(1);
                }
            };
            let parsed: serde_json::Value = serde_json::from_str(&raw).expect("tokens json");
            let refresh = parsed["refresh_token"].as_str().unwrap_or_default().to_string();
            let http = onyx_http::HttpClient::default();
            let rt = tokio::runtime::Builder::new_current_thread()
                .enable_all()
                .build()
                .unwrap();
            let result = rt.block_on(async {
                let fresh = live::refresh(&http, &refresh).await?;
                live::complete(&http, &fresh).await
            });
            match result {
                Ok(profile) => {
                    let account = Account {
                        id: profile.uuid.clone(),
                        name: profile.name.clone(),
                        uuid: profile.uuid.clone(),
                        kind: AccountKind::Microsoft,
                        skin_url: profile.skin_url.clone(),
                        added_at: chrono::Utc::now(),
                        last_used: chrono::Utc::now(),
                        ms_refresh_token: Some(profile.refresh_token.clone()),
                        mc_token_expires_at: Some(chrono::Utc::now() + chrono::Duration::hours(24)),
                        active: false,
                    };
                    let tokens = serde_json::json!({
                        "mc_access_token": profile.mc_access_token,
                        "refresh_token": profile.refresh_token,
                    });
                    store.store_tokens(&account.id, &tokens.to_string()).expect("keyring write");
                    store.add_or_replace(account).expect("save account");
                    store.switch(&profile.uuid).expect("activate account");
                    println!(
                        "RESTORED: {} ({}) skin={} cape={} active",
                        profile.name,
                        profile.uuid,
                        profile.skin_url.is_some(),
                        profile.cape_url.is_some()
                    );
                }
                Err(e) => {
                    println!("RESTORE FAILED: {e}");
                    std::process::exit(1);
                }
            }
        }
        _ => println!("usage: live_sign_in <start|finish|restore> [code|account-id]"),
    }
}
