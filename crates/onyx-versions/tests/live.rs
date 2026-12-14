//! Live integration tests against official Mojang servers.
//! Run with: ONYX_LIVE_TESTS=1 cargo test -p onyx-versions --test live

#![cfg(feature = "live-tests")]
use onyx_versions::manifest::ManifestService;
use onyx_versions::version::fetch_version_json;

#[tokio::test]
async fn fetch_real_manifest_and_latest_version() {
    let tmp = std::env::temp_dir().join(format!("onyx-live-{}", uuid::Uuid::new_v4()));
    std::fs::create_dir_all(&tmp).unwrap();
    let service = ManifestService::new(onyx_http::HttpClient::default(), &tmp);

    let manifest = service
        .fetch(true)
        .await
        .expect("official manifest must be reachable");
    assert!(!manifest.versions.is_empty(), "manifest must list versions");
    assert!(
        manifest
            .versions
            .iter()
            .any(|v| v.id == manifest.latest.release),
        "latest release must exist in the list"
    );

    // Fetch the real version JSON of the latest release and sanity check it.
    let (url, sha1) = service.version_json_url(&manifest.latest.release).await.unwrap();
    let json = fetch_version_json(&onyx_http::HttpClient::default(), &url, sha1.as_deref())
        .await
        .expect("latest release json must download");
    assert!(!json.main_class.is_empty(), "main class must be present");
    assert!(json.downloads.contains_key("client"), "client download must be present");
    assert!(json.java_version.is_some(), "java requirement must be declared");
    let _ = std::fs::remove_dir_all(&tmp);
}
