package net.onyx.client.editor;

import net.onyx.client.hud.HudManager;
import net.onyx.client.util.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Stores multiple named HUD profiles in {@code hud-profiles.json}.
 *
 * <p>A profile is a snapshot of every element's layout (position, scale,
 * opacity, color, font, visibility, z-order plus element-specific data like
 * waypoints). Profiles can be created, applied, exported as a JSON string
 * and imported from a JSON string.</p>
 */
public final class HudProfileStore {

    public static final String FILE_NAME = "hud-profiles.json";

    private final Path file;
    private final Map<String, Map<String, Object>> profiles = new LinkedHashMap<>();
    private String active = "default";

    public HudProfileStore(Path configDir) {
        this.file = configDir == null ? java.nio.file.Paths.get(FILE_NAME) : configDir.resolve(FILE_NAME);
    }

    public Path file() {
        return file;
    }

    public List<String> profileNames() {
        return new ArrayList<>(profiles.keySet());
    }

    public String activeProfile() {
        return active;
    }

    public void setActiveProfile(String name) {
        if (!profiles.containsKey(name)) {
            throw new IllegalArgumentException("unknown hud profile: " + name);
        }
        this.active = name;
    }

    // -------------------------------------------------------------- profiles

    /** Captures the current HUD layout as a new profile (overwrites if existing). */
    public void captureProfile(String name, HudManager hud) {
        profiles.put(name, new LinkedHashMap<>(hud.toJson()));
    }

    /** Applies a stored profile to the HUD. */
    public void applyProfile(String name, HudManager hud) {
        Map<String, Object> snapshot = profiles.get(name);
        if (snapshot == null) {
            throw new IllegalArgumentException("unknown hud profile: " + name);
        }
        hud.fromJson(snapshot);
        active = name;
    }

    public boolean deleteProfile(String name) {
        if ("default".equals(name)) {
            return false; // the default profile always stays
        }
        return profiles.remove(name) != null;
    }

    // ------------------------------------------------------- import / export

    /** Exports a profile as a JSON string (portable between clients). */
    public String exportProfileJson(String name) {
        Map<String, Object> snapshot = profiles.get(name);
        if (snapshot == null) {
            throw new IllegalArgumentException("unknown hud profile: " + name);
        }
        return Json.writePretty(Json.obj("profile", name, "elements", snapshot.get("elements")));
    }

    /** Imports a JSON string (as produced by {@link #exportProfileJson}) as a profile. */
    public void importProfileJson(String name, String json) {
        Map<String, Object> root = Json.parseObject(json);
        Map<String, Object> elements = Json.getMap(root, "elements");
        if (elements.isEmpty()) {
            throw new IllegalArgumentException("profile import has no elements");
        }
        profiles.put(name, new LinkedHashMap<>(Json.obj("elements", elements)));
    }

    // ------------------------------------------------------------ persistence

    /** Full store as a JSON-compatible map (for export/backup). */
    public Map<String, Object> toMap() {
        return Json.obj("active", active, "profiles", profiles);
    }

    /** Restores the store from a map (as produced by {@link #toMap()}). */
    @SuppressWarnings("unchecked")
    public void restoreFrom(Map<String, Object> root) {
        if (root == null) {
            return;
        }
        active = Json.getString(root, "active", active);
        profiles.clear();
        Map<String, Object> stored = Json.getMap(root, "profiles");
        for (Map.Entry<String, Object> entry : stored.entrySet()) {
            if (entry.getValue() instanceof Map) {
                profiles.put(entry.getKey(), new LinkedHashMap<>((Map<String, Object>) entry.getValue()));
            }
        }
    }

    public void save() throws IOException {
        Files.createDirectories(file.getParent());
        // Java 11 Files.writeString replaced with Java 8 byte write
        Files.write(file, Json.writePretty(toMap()).getBytes(StandardCharsets.UTF_8));
    }

    /** @return false when no file existed (defaults kept) */
    public boolean load() throws IOException {
        if (!Files.exists(file)) {
            return false;
        }
        // Java 11 Files.readString replaced with Java 8 byte read
        restoreFrom(Json.parseObject(new String(Files.readAllBytes(file), StandardCharsets.UTF_8)));
        if (!profiles.containsKey(active) && !profiles.isEmpty()) {
            active = profiles.keySet().iterator().next();
        }
        return true;
    }
}
