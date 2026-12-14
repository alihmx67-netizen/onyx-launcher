//! Microsoft authentication: Device Code flow (public client, no secrets in app).
//!
//! Requires `MICROSOFT_CLIENT_ID` (env var or settings) — the ONYX app registration.
//! Without it, the API returns `SetupNeeded` with clear instructions (no fake success).

use std::time::Duration;

use onyx_core::{OnyxError, OnyxResult};
use onyx_http::HttpClient;
use serde::{Deserialize, Serialize};

pub const TENANT_CONSUMERS: &str = "https://login.microsoftonline.com/consumers/oauth2/v2.0";
pub const SCOPE_XBOX: &str = "XboxLive.signin offline_access";

/// Where to start the device code flow.
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct DeviceCodeStart {
    pub device_code: String,
    pub user_code: String,
    pub verification_uri: String,
    pub verification_uri_complete: String,
    pub expires_in: u64,
    pub interval: u64,
    pub message: String,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct TokenPair {
    pub access_token: String,
    pub refresh_token: String,
    pub expires_in: u64,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum AuthError {
    /// User hasn't completed the flow yet — keep polling.
    Pending,
    /// Setup problem (bad client id, no internet).
    Fatal(String),
}

/// Microsoft auth client (device code + token exchange).
pub struct AuthClient {
    http: HttpClient,
    client_id: String,
}

impl AuthClient {
    pub fn new(http: HttpClient, client_id: impl Into<String>) -> Self {
        Self { http, client_id: client_id.into() }
    }

    /// Resolve the client id: explicit > env `MICROSOFT_CLIENT_ID`.
    pub fn from_env(http: HttpClient) -> OnyxResult<Self> {
        let client_id = std::env::var("MICROSOFT_CLIENT_ID").unwrap_or_default();
        if client_id.trim().is_empty() {
            return Err(OnyxError::SetupNeeded(
                "Microsoft sign-in is not configured yet. Register an app at \
                 https://entra.microsoft.com (Public client, redirect URI: https://login.microsoftonline.com/common/oauth2/nativeclient) \
                 and set the environment variable MICROSOFT_CLIENT_ID to its Application (client) ID."
                    .into(),
            ));
        }
        Ok(Self::new(http, client_id))
    }

    /// Step 1: start device code flow.
    pub async fn start_device_code(&self) -> OnyxResult<DeviceCodeStart> {
        #[derive(Deserialize)]
        struct Raw {
            device_code: String,
            user_code: String,
            verification_uri: String,
            #[serde(default)]
            verification_uri_complete: Option<String>,
            expires_in: u64,
            interval: Option<u64>,
            message: String,
        }
        let raw: Raw = self
            .http
            .post_form(
                &format!("{TENANT_CONSUMERS}/devicecode"),
                &[("client_id", self.client_id.as_str()), ("scope", SCOPE_XBOX)],
            )
            .await?;
        let verification_uri_complete = raw
            .verification_uri_complete
            .unwrap_or_else(|| raw.verification_uri.clone());
        Ok(DeviceCodeStart {
            device_code: raw.device_code,
            user_code: raw.user_code,
            verification_uri: raw.verification_uri,
            verification_uri_complete,
            expires_in: raw.expires_in,
            interval: raw.interval.unwrap_or(5).max(2),
            message: raw.message,
        })
    }

    /// Step 2: poll until the user completes sign-in. Returns tokens when done.
    pub async fn poll_device_code(&self, device_code: &str, _interval: Duration) -> Result<TokenPair, AuthError> {
        #[derive(Deserialize)]
        struct Raw {
            #[serde(default)]
            error: Option<String>,
            #[serde(default)]
            error_description: Option<String>,
            #[serde(default)]
            access_token: Option<String>,
            #[serde(default)]
            refresh_token: Option<String>,
            #[serde(default)]
            expires_in: Option<u64>,
        }
        let raw: Raw = self
            .http
            .post_form(
                &format!("{TENANT_CONSUMERS}/token"),
                &[
                    ("grant_type", "urn:ietf:params:oauth:grant-type:device_code"),
                    ("client_id", self.client_id.as_str()),
                    ("device_code", device_code),
                ],
            )
            .await
            .map_err(|e| AuthError::Fatal(e.to_string()))?;

        if let Some(access_token) = raw.access_token {
            return Ok(TokenPair {
                access_token,
                refresh_token: raw.refresh_token.unwrap_or_default(),
                expires_in: raw.expires_in.unwrap_or(3600),
            });
        }
        match (raw.error.as_deref(), raw.error_description.as_deref()) {
            (Some("authorization_pending"), _) => Err(AuthError::Pending),
            (Some("slow_down"), _) => Err(AuthError::Pending),
            (Some(err), desc) => Err(AuthError::Fatal(format!("{err}: {}", desc.unwrap_or("")))),
            (None, _) => Err(AuthError::Fatal("no token and no error".into())),
        }
    }

    /// Refresh tokens.
    pub async fn refresh(&self, refresh_token: &str) -> OnyxResult<TokenPair> {
        #[derive(Deserialize)]
        struct Raw {
            access_token: String,
            #[serde(default)]
            refresh_token: Option<String>,
            #[serde(default)]
            expires_in: Option<u64>,
        }
        let raw: Raw = self
            .http
            .post_form(
                &format!("{TENANT_CONSUMERS}/token"),
                &[
                    ("grant_type", "refresh_token"),
                    ("client_id", self.client_id.as_str()),
                    ("refresh_token", refresh_token),
                ],
            )
            .await?;
        Ok(TokenPair {
            access_token: raw.access_token,
            refresh_token: raw.refresh_token.unwrap_or_else(|| refresh_token.to_string()),
            expires_in: raw.expires_in.unwrap_or(3600),
        })
    }
}

/// Convenience: run the whole device flow with polling (call from the UI task).
pub async fn login_with_device_code(
    client: &AuthClient,
) -> OnyxResult<TokenPair> {
    let start = client.start_device_code().await?;
    let interval = Duration::from_secs(start.interval);
    let deadline = tokio::time::Instant::now() + Duration::from_secs(start.expires_in.max(60));
    loop {
        if tokio::time::Instant::now() >= deadline {
            return Err(OnyxError::Auth("device code expired — try signing in again".into()));
        }
        tokio::time::sleep(interval).await;
        match client
            .poll_device_code(&start.device_code, interval)
            .await
        {
            Ok(tokens) => return Ok(tokens),
            Err(AuthError::Pending) => continue,
            Err(AuthError::Fatal(e)) => return Err(OnyxError::Auth(e)),
        }
    }
}
