package net.onyx.loader.metadata;

import net.onyx.loader.util.JsonUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * System 3 - the {@code onyx.mod.json} format definition.
 * The file must live at the jar root under the exact name {@code onyx.mod.json}.
 */
public final class ModMetadataFormat {

    /** Exact file name inside a mod jar. */
    public static final String MOD_FILE = "onyx.mod.json";

    /** Mod id pattern. */
    public static final Pattern ID_PATTERN = Pattern.compile("^[a-z][a-z0-9_-]{1,63}$");

    /** Entrypoint side keys. */
    public static final Set<String> ENTRYPOINT_SIDES = new java.util.HashSet<>(java.util.Arrays.asList("main", "client", "server", "prelaunch"));
    /** Supported transformation kinds. */
    public static final Set<String> TRANSFORMATION_KINDS = new java.util.HashSet<>(java.util.Arrays.asList("access", "classinfo"));

    /** All known top-level keys (unknown ones produce warnings). */
    public static final Set<String> KNOWN_KEYS = new java.util.HashSet<>(java.util.Arrays.asList("id", "name", "version", "description", "authors", "website",
            "minecraft_versions", "loader_version", "java_versions",
            "dependencies", "environment", "entrypoints", "events",
            "transformations", "permissions", "license", "icon"));

    private ModMetadataFormat() {
    }

    /**
     * Parses raw JSON into the typed model.
     *
     * @throws IllegalArgumentException when the file is not an object or required
     *                                  fields are fundamentally missing
     */
    public static ModMetadata fromJson(Map<String, Object> raw) {
        if (raw == null) {
            throw new IllegalArgumentException("metadata is not a JSON object");
        }
        List<String> problems = new java.util.ArrayList<>();
        ModMetadata meta = ModMetadata.fromJson(raw, problems);
        if (meta.id == null) {
            throw new IllegalArgumentException("required field 'id' is missing - cannot identify mod");
        }
        // all other problems are surfaced by the validator
        return meta;
    }

    /** Builds a complete example metadata map (used by docs and tests). */
    public static Map<String, Object> exampleMetadata() {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("id", "onyx_first_mod");
        meta.put("name", "ONYX First Mod");
        meta.put("version", "1.0.0");
        meta.put("description", "Example metadata.");
        meta.put("authors", java.util.Arrays.asList("ONYX Team"));
        meta.put("website", "https://example.invalid");
        meta.put("minecraft_versions", "*");
        meta.put("loader_version", ">=1.0.0 <2.0.0");
        Map<String, Object> deps = new LinkedHashMap<>();
        deps.put("required", java.util.Collections.emptyList());
        deps.put("optional", java.util.Collections.emptyList());
        deps.put("incompatible", java.util.Collections.emptyList());
        meta.put("dependencies", deps);
        meta.put("environment", "both");
        meta.put("entrypoints", mapOf("main", java.util.Arrays.asList("com.example.firstmod.FirstMod")));
        meta.put("events", new LinkedHashMap<String, Object>());
        meta.put("transformations", new LinkedHashMap<String, Object>());
        meta.put("permissions", java.util.Collections.emptyList());
        meta.put("license", "MIT");
        meta.put("icon", "assets/onyx_first_mod/icon.png");
        return meta;
    }

    /** Raw parse helper (JSON text to map) with problems collected. */
    public static Map<String, Object> parseRaw(String jsonText, List<String> problems) {
        try {
            Map<String, Object> raw = JsonUtils.parseObject(jsonText);
            if (raw == null) {
                problems.add("metadata root is not an object");
                return null;
            }
            return raw;
        } catch (RuntimeException e) {
            problems.add("invalid JSON: " + e.getMessage());
            return null;
        }
    }

    // Java 8 compat helper (replaces Map.of).
    private static java.util.Map<String, Object> mapOf(String k1, Object v1) {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put(k1, v1);
        return m;
    }
}
