//! Live Modrinth API check (gated): search + versions must work end to end.

#![cfg(feature = "live-tests")]

use onyx_modrinth::client::{ModrinthClient, SearchQuery};

#[tokio::test(flavor = "multi_thread")]
async fn modrinth_search_and_versions_live() {
    let dir = std::env::temp_dir().join("onyx-modrinth-live-cache");
    let client = ModrinthClient::new(onyx_http::HttpClient::default(), dir);

    let result = client
        .search(&SearchQuery {
            text: "sodium".into(),
            loaders: vec![],
            game_versions: vec![],
            categories: vec![],
            project_type: "mod".into(),
            limit: 5,
            offset: 0,
        })
        .await
        .expect("search must succeed against the real Modrinth API");
    assert!(!result.hits.is_empty(), "sodium must exist on Modrinth");
    let first = &result.hits[0];
    assert!(first.project_id.len() > 4);

    // Versions for a real project.
    let versions = client
        .versions(first.project_id.as_str(), Some("1.21.4"), Some("fabric"))
        .await
        .expect("versions must succeed");
    assert!(!versions.is_empty(), "a real project must expose versions");
    println!(
        "PASS — Modrinth search: {} hits (first: {}), versions for 1.21.4/fabric: {}",
        result.hits.len(),
        first.title,
        versions.len()
    );
}
