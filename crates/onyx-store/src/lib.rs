//! ONYX Store — marketplace integration layer with configurable backend URL.
//!
//! The store never holds payment secrets; checkout happens in the external service.

pub mod client;

pub use client::{StoreClient, StoreProduct, DEFAULT_BASE_URL};
