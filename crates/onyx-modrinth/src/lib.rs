//! ONYX Modrinth — official Modrinth API v2 client with caching, dependency resolution
//! and `.mrpack` modpack installation.

pub mod client;
pub mod mrpack;

pub use client::ModrinthClient;
