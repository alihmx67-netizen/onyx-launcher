//! Xbox Live → XSTS → Minecraft services chain.

use onyx_core::{OnyxError, OnyxResult};
use onyx_http::HttpClient;
use serde::{Deserialize, Serialize};
use serde_json::json;

/// XBL token + user hash.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct XboxTokens {
    pub token: String,
    pub uhs: String,
}

#[derive(Deserialize)]
struct XblResponse {
    #[serde(default)]
    error_code: Option<u32>,
    #[serde(default, rename = "DisplayClaims")]
    display_claims: Option<serde_json::Value>,
    #[serde(rename = "Token")]
    token: Option<String>,
}

/// User token from Xbox Live user auth endpoint.
pub async fn xbl_user_token(http: &HttpClient, ms_access_token: &str) -> OnyxResult<XboxTokens> {
    let body = json!({
        "Properties": {
            "AuthMethod": "RPS",
            "SiteName": "user.auth.xboxlive.com",
            "RpsTicket": format!("d={ms_access_token}")
        },
        "RelyingParty": "http://auth.xboxlive.com",
        "TokenType": "JWT"
    });
    let resp: XblResponse = http
        .post_json(
            "https://user.auth.xboxlive.com/user/authenticate",
            &body,
            &[("Accept", "application/json")],
        )
        .await?;
    let token = resp.token.ok_or_else(|| {
        OnyxError::Auth(format!(
            "XBL auth failed (code {:?})",
            resp.error_code
        ))
    })?;
    let uhs = resp
        .display_claims
        .and_then(|claims| claims.get("xui").cloned())
        .and_then(|xui| xui.get(0).cloned())
        .and_then(|first| first.get("uhs").cloned())
        .and_then(|v| v.as_str().map(String::from))
        .ok_or_else(|| OnyxError::Auth("XBL response missing uhs claim".into()))?;
    Ok(XboxTokens { token, uhs })
}

/// XSTS token using the XBL user token.
pub async fn xsts_token(http: &HttpClient, xbl: &XboxTokens) -> OnyxResult<XboxTokens> {
    let body = json!({
        "Properties": {
            "SandboxId": "RETAIL",
            "UserTokens": [xbl.token.clone()]
        },
        "RelyingParty": "rp://api.minecraftservices.com/",
        "TokenType": "JWT"
    });
    let resp: XblResponse = http
        .post_json(
            "https://xsts.auth.xboxlive.com/xsts/authorize",
            &body,
            &[("Accept", "application/json")],
        )
        .await?;
    // Known XSTS error codes with user-facing explanations.
    if let Some(code) = resp.error_code {
        let reason = match code {
            2148910230 => "Microsoft account cannot access Xbox Live (region/scope).",
            2148910233 => "This Microsoft account is a child account without Xbox access.",
            2148910235 => "Xbox Live not available in this country.",
            2148910238 => "This Microsoft account has no Xbox profile — create one at xbox.com first.",
            _ => "XSTS authorization failed.",
        };
        return Err(OnyxError::Auth(format!("{reason} (XSTS code {code})")));
    }
    let token = resp.token.ok_or_else(|| OnyxError::Auth("XSTS returned no token".into()))?;
    let uhs = resp
        .display_claims
        .and_then(|c| c.get("xui").cloned())
        .and_then(|x| x.get(0).cloned())
        .and_then(|f| f.get("uhs").cloned())
        .and_then(|v| v.as_str().map(String::from))
        .unwrap_or_else(|| xbl.uhs.clone());
    Ok(XboxTokens { token, uhs })
}

/// Minecraft services: exchange XSTS identity for an MC access token.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct McTokens {
    pub access_token: String,
    pub expires_in: u64,
}

pub async fn minecraft_token(http: &HttpClient, xsts: &XboxTokens) -> OnyxResult<McTokens> {
    #[derive(Deserialize)]
    struct McResp {
        access_token: String,
        #[serde(default)]
        expires_in: u64,
    }
    let body = json!({ "identityToken": format!("XBL3.0 x={};{}", xsts.uhs, xsts.token) });
    let resp: McResp = http
        .post_json(
            "https://api.minecraftservices.com/authentication/login_with_xbox",
            &body,
            &[],
        )
        .await?;
    Ok(McTokens {
        access_token: resp.access_token,
        expires_in: resp.expires_in,
    })
}

/// Player profile (id, name, skins, capes).
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct McProfile {
    pub id: String,
    pub name: String,
    #[serde(default)]
    pub skins: Vec<McSkin>,
    #[serde(default)]
    pub capes: Vec<McCape>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct McSkin {
    pub id: String,
    pub state: String,
    pub url: String,
    #[serde(default)]
    pub variant: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct McCape {
    pub id: String,
    pub state: String,
    pub url: String,
    #[serde(default)]
    pub alias: Option<String>,
}

pub async fn profile(http: &HttpClient, mc_token: &str) -> OnyxResult<McProfile> {
    let url = "https://api.minecraftservices.com/minecraft/profile";
    let bytes = http
        .get_bytes_with_headers(url, &[("Authorization", &auth_header(mc_token))])
        .await?;
    let text = String::from_utf8_lossy(&bytes);
    let value: serde_json::Value = serde_json::from_slice(&bytes)?;
    if value.get("id").is_none() {
        return Err(OnyxError::Auth(format!(
            "no Minecraft profile on this account (does it own the game?): {text}"
        )));
    }
    Ok(serde_json::from_value(value)?)
}

/// Ownership check (entitlements).
pub async fn owns_game(http: &HttpClient, mc_token: &str) -> OnyxResult<bool> {
    let bytes = http
        .get_bytes_with_headers(
            "https://api.minecraftservices.com/entitlements/mcstore",
            &[("Authorization", &auth_header(mc_token))],
        )
        .await?;
    let value: serde_json::Value = serde_json::from_slice(&bytes)?;
    let has = value
        .get("items")
        .and_then(|i| i.as_array())
        .map(|a| !a.is_empty())
        .unwrap_or(false);
    Ok(has)
}

/// Build the Minecraft Authorization header value.
pub fn auth_header(mc_token: &str) -> String {
    format!("Bearer {mc_token}")
}
