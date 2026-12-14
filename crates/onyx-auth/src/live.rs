//! Sign-in with the **official Minecraft launcher application** on login.live.com.
//!
//! The official launcher's public client id works on the consumer `login.live.com`
//! endpoints (authorization code + PKCE, desktop redirect). It lets players who
//! cannot register an Entra app (for example because of regional restrictions)
//! sign in with their own Microsoft account. No client secret is involved.

use onyx_core::{OnyxError, OnyxResult};
use onyx_http::HttpClient;
use serde::{Deserialize, Serialize};

/// Public client id of the official Minecraft launcher (login.live.com only).
pub const MOJANG_LAUNCHER_CLIENT_ID: &str = "00000000402b5328";
pub const AUTHORIZE_URL: &str = "https://login.live.com/oauth20_authorize.srf";
pub const TOKEN_URL: &str = "https://login.live.com/oauth20_token.srf";
pub const DESKTOP_REDIRECT: &str = "https://login.live.com/oauth20_desktop.srf";
pub const SCOPE: &str = "XboxLive.signin offline_access";

/// A sign-in attempt started by the launcher.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LiveSignInStart {
    /// Open this URL in the system browser.
    pub url: String,
    /// PKCE verifier — must be passed back to finish the sign-in.
    pub verifier: String,
    pub state: String,
}

#[derive(Debug, Clone, Deserialize, Serialize)]
pub struct LiveTokens {    pub access_token: String,
    pub refresh_token: String,
    pub expires_in: u64,
}

/// Random URL-safe string (base64url, no padding).
fn random_token(bytes: usize) -> String {
    use rand_core::RngCore;
    let mut buf = vec![0u8; bytes];
    rand_core::OsRng.fill_bytes(&mut buf);
    base64_url(&buf)
}

fn base64_url(data: &[u8]) -> String {
    let mut out = String::new();
    const TABLE: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_";
    for chunk in data.chunks(3) {
        let b = [chunk[0], *chunk.get(1).unwrap_or(&0), *chunk.get(2).unwrap_or(&0)];
        let n = ((b[0] as u32) << 16) | ((b[1] as u32) << 8) | b[2] as u32;
        out.push(TABLE[(n >> 18) as usize & 63] as char);
        out.push(TABLE[(n >> 12) as usize & 63] as char);
        if chunk.len() > 1 {
            out.push(TABLE[(n >> 6) as usize & 63] as char);
        }
        if chunk.len() > 2 {
            out.push(TABLE[n as usize & 63] as char);
        }
    }
    out
}

fn sha256(data: &[u8]) -> Vec<u8> {
    use sha2::{Digest, Sha256};
    Sha256::digest(data).to_vec()
}

/// Start a sign-in: builds the authorize URL with PKCE.
pub fn start() -> LiveSignInStart {
    let verifier = random_token(32);
    let challenge = base64_url(&sha256(verifier.as_bytes()));
    let state = random_token(16);
    let url = format!(
        "{AUTHORIZE_URL}?client_id={MOJANG_LAUNCHER_CLIENT_ID}&response_type=code\
&redirect_uri={}&scope={}&state={state}&code_challenge_method=S256&code_challenge={challenge}",
        urlencoding(DESKTOP_REDIRECT),
        SCOPE.replace(' ', "%20")
    );
    LiveSignInStart { url, verifier, state }
}

fn urlencoding(s: &str) -> String {
    let mut out = String::new();
    for b in s.bytes() {
        match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => out.push(b as char),
            _ => out.push_str(&format!("%{b:02X}")),
        }
    }
    out
}

/// Extract the authorization code from what the user pastes: either the raw code
/// or the whole redirect URL (`...oauth20_desktop.srf?code=...&state=...`).
pub fn extract_code(pasted: &str) -> Option<String> {
    let s = pasted.trim();
    if s.is_empty() {
        return None;
    }
    if let Some(q) = s.find("code=") {
        let rest = &s[q + 5..];
        let end = rest.find('&').unwrap_or(rest.len());
        return Some(percent_decode(&rest[..end]));
    }
    Some(s.to_string())
}

fn percent_decode(s: &str) -> String {
    let bytes = s.as_bytes();
    let mut out = Vec::new();
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i] == b'%' && i + 2 < bytes.len() {
            if let Ok(v) = u8::from_str_radix(&s[i + 1..i + 3], 16) {
                out.push(v);
                i += 3;
                continue;
            }
        }
        out.push(bytes[i]);
        i += 1;
    }
    String::from_utf8_lossy(&out).into_owned()
}

/// Exchange the authorization code for tokens (PKCE).
pub async fn exchange(http: &HttpClient, code: &str, verifier: &str) -> OnyxResult<LiveTokens> {
    let form = format!(
        "client_id={MOJANG_LAUNCHER_CLIENT_ID}&grant_type=authorization_code&code={}&redirect_uri={}&code_verifier={verifier}",
        urlencoding(code),
        urlencoding(DESKTOP_REDIRECT)
    );
    request_token(http, &form).await
}

/// Refresh a previous sign-in (refresh tokens are long lived).
pub async fn refresh(http: &HttpClient, refresh_token: &str) -> OnyxResult<LiveTokens> {
    let form = format!(
        "client_id={MOJANG_LAUNCHER_CLIENT_ID}&grant_type=refresh_token&refresh_token={refresh_token}&scope={}",
        urlencoding(SCOPE)
    );
    request_token(http, &form).await
}

async fn request_token(http: &HttpClient, form: &str) -> OnyxResult<LiveTokens> {
    let client = http.raw();
    let resp = client
        .post(TOKEN_URL)
        .header("Content-Type", "application/x-www-form-urlencoded")
        .body(form.to_string())
        .send()
        .await
        .map_err(OnyxError::from)?;
    let status = resp.status();
    let bytes = resp.bytes().await.map_err(OnyxError::from)?;
    let value: serde_json::Value = serde_json::from_slice(&bytes)?;
    if !status.is_success() {
        return Err(OnyxError::Auth(format!(
            "Microsoft sign-in failed (HTTP {}): {} — {}",
            status.as_u16(),
            value.get("error").and_then(|e| e.as_str()).unwrap_or("error"),
            value.get("error_description").and_then(|e| e.as_str()).unwrap_or("")
        )));
    }
    Ok(LiveTokens {
        access_token: value
            .get("access_token")
            .and_then(|v| v.as_str())
            .ok_or_else(|| OnyxError::Auth("Microsoft returned no access token".into()))?
            .to_string(),
        refresh_token: value
            .get("refresh_token")
            .and_then(|v| v.as_str())
            .unwrap_or("")
            .to_string(),
        expires_in: value.get("expires_in").and_then(|v| v.as_u64()).unwrap_or(3600),
    })
}

/// Complete sign-in after the code was obtained: tokens → Xbox → XSTS → Minecraft profile.
pub struct LiveProfile {
    pub mc_access_token: String,
    pub refresh_token: String,
    pub name: String,
    pub uuid: String,
    pub skin_url: Option<String>,
    pub cape_url: Option<String>,
}

pub async fn complete(http: &HttpClient, tokens: &LiveTokens) -> OnyxResult<LiveProfile> {
    let xbl = crate::xbox::xbl_user_token(http, &tokens.access_token).await?;
    let xsts = crate::xbox::xsts_token(http, &xbl).await?;
    let mc = crate::xbox::minecraft_token(http, &xsts).await?;
    let profile = crate::xbox::profile(http, &mc.access_token).await?;
    Ok(LiveProfile {
        mc_access_token: mc.access_token,
        refresh_token: tokens.refresh_token.clone(),
        name: profile.name.clone(),
        uuid: profile.id.clone(),
        // textures.minecraft.net serves https; the launcher UI only allows https images.
        skin_url: profile
            .skins
            .iter()
            .find(|s| s.state == "ACTIVE")
            .map(|s| s.url.replacen("http://", "https://", 1)),
        cape_url: profile
            .capes
            .iter()
            .find(|c| c.state == "ACTIVE")
            .map(|c| c.url.replacen("http://", "https://", 1)),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn start_builds_pkce_url() {
        let s = start();
        assert!(s.url.starts_with(AUTHORIZE_URL));
        assert!(s.url.contains("client_id=00000000402b5328"));
        assert!(s.url.contains("code_challenge_method=S256"));
        assert_eq!(s.verifier.len(), 43);
        let again = start();
        assert_ne!(s.verifier, again.verifier);
    }

    #[test]
    fn code_extraction_from_url_or_raw() {
        let url = "https://login.live.com/oauth20_desktop.srf?code=M.C549!abc%24def&state=xyz&lc=1033";
        assert_eq!(extract_code(url).unwrap(), "M.C549!abc$def");
        assert_eq!(extract_code("  M RAW CODE  ").unwrap(), "M RAW CODE");
        assert!(extract_code("   ").is_none());
    }

    #[test]
    fn urlencoding_keeps_safe_chars() {
        assert_eq!(urlencoding("https://login.live.com/oauth20_desktop.srf"), "https%3A%2F%2Flogin.live.com%2Foauth20_desktop.srf");
        assert_eq!(urlencoding("a-b_c.d~e"), "a-b_c.d~e");
    }

    #[test]
    fn base64url_known_vector() {
        assert_eq!(base64_url(b"foobar"), "Zm9vYmFy");
        assert_eq!(base64_url(b"fo"), "Zm8");
    }
}
