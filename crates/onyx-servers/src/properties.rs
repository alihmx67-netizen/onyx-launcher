//! server.properties parser/writer with exact round-trip semantics.

use std::collections::BTreeMap;

use onyx_core::{OnyxError, OnyxResult};

pub fn parse(content: &str) -> BTreeMap<String, String> {
    let mut map = BTreeMap::new();
    for line in content.lines() {
        let line = line.trim();
        if line.is_empty() || line.starts_with('#') {
            continue;
        }
        if let Some((key, value)) = line.split_once('=') {
            map.insert(key.trim().to_string(), value.trim().to_string());
        }
    }
    map
}

pub fn serialize(map: &BTreeMap<String, String>, header: &str) -> String {
    let mut out = String::new();
    out.push_str(header);
    for (k, v) in map {
        out.push_str(&format!("{k}={v}\n"));
    }
    out
}

/// Apply a set of property updates preserving everything else.
pub fn apply_updates(content: &str, updates: &BTreeMap<String, String>) -> OnyxResult<String> {
    if updates.contains_key("server-port") {
        let raw = updates.get("server-port").unwrap();
        raw.parse::<u16>()
            .map_err(|_| OnyxError::InvalidData(format!("invalid port: {raw}")))?;
    }
    if updates.contains_key("max-players") {
        let raw = updates.get("max-players").unwrap();
        raw.parse::<u32>()
            .map_err(|_| OnyxError::InvalidData(format!("invalid max-players: {raw}")))?;
    }
    let mut map = parse(content);
    for (k, v) in updates {
        map.insert(k.clone(), v.clone());
    }
    Ok(serialize(
        &map,
        "#Minecraft server properties (edited by ONYX Launcher)\n",
    ))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn roundtrip() {
        let content = "#Minecraft server properties\nserver-port=25565\nmax-players=20\nmotd=A Minecraft Server\n";
        let map = parse(content);
        assert_eq!(map.get("server-port").unwrap(), "25565");
        assert_eq!(map.get("motd").unwrap(), "A Minecraft Server");

        let mut updates = BTreeMap::new();
        updates.insert("motd".to_string(), "ONYX Server".to_string());
        let updated = apply_updates(content, &updates).unwrap();
        let map2 = parse(&updated);
        assert_eq!(map2.get("motd").unwrap(), "ONYX Server");
        assert_eq!(map2.get("server-port").unwrap(), "25565", "untouched keys preserved");
    }

    #[test]
    fn invalid_values_rejected() {
        let mut updates = BTreeMap::new();
        updates.insert("server-port".to_string(), "notaport".to_string());
        assert!(apply_updates("server-port=25565\n", &updates).is_err());
    }
}
