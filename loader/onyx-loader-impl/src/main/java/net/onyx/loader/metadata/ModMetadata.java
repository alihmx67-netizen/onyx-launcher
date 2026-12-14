package net.onyx.loader.metadata;

import net.onyx.loader.util.JsonUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Parsed model of {@code onyx.mod.json}. Field syntax is defined by
 * {@link ModMetadataFormat}; see docs/ONYX-MOD-FORMAT.md.
 */
public final class ModMetadata {

    /** Declared side of a mod (metadata level). */
    public enum Environment {
        CLIENT, SERVER, BOTH;

        public static Environment parse(String value, List<String> problems) {
            if (value == null) {
                return null;
            }
            switch (value.trim().toLowerCase()) {
                case "client": return CLIENT;
                case "server": return SERVER;
                case "both": return BOTH;
                default:
                    if (problems != null) {
                        problems.add("unknown environment value: " + value);
                    }
                    return null;
            }
        }
    }

    public final String id;
    public final String name;
    public final String version;
    public final String description;
    public final String website;
    public final String license;
    public final String icon;
    public final String minecraftVersions; // range spec (joined when given as list)
    public final String loaderVersions;    // range spec
    public final String javaVersions;      // optional range spec
    public final List<String> authors;
    public final List<String> permissions;
    public final Environment environment;  // null when undeclared
    public final Map<String, List<String>> entrypoints;
    public final Map<String, Object> events;
    public final Map<String, List<String>> transformations;
    public final List<DependencySpec> required;
    public final List<DependencySpec> optional;
    public final List<DependencySpec> incompatible;
    public final List<String> unknownKeys;

    private ModMetadata(String id, String name, String version, String description, String website,
                        String license, String icon, String minecraftVersions, String loaderVersions,
                        String javaVersions, List<String> authors, List<String> permissions,
                        Environment environment, Map<String, List<String>> entrypoints,
                        Map<String, Object> events, Map<String, List<String>> transformations,
                        List<DependencySpec> required, List<DependencySpec> optional,
                        List<DependencySpec> incompatible, List<String> unknownKeys) {
        this.id = id;
        this.name = name;
        this.version = version;
        this.description = description;
        this.website = website;
        this.license = license;
        this.icon = icon;
        this.minecraftVersions = minecraftVersions;
        this.loaderVersions = loaderVersions;
        this.javaVersions = javaVersions;
        this.authors = authors;
        this.permissions = permissions;
        this.environment = environment;
        this.entrypoints = entrypoints;
        this.events = events;
        this.transformations = transformations;
        this.required = required;
        this.optional = optional;
        this.incompatible = incompatible;
        this.unknownKeys = unknownKeys;
    }

    public List<String> entrypoints(String side) {
        List<String> list = entrypoints.get(side);
        return list == null ? new ArrayList<>() : list;
    }

    public List<DependencySpec> dependencies(String kind) {
        switch (kind) {
            case "required": return required;
            case "optional": return optional;
            case "incompatible": return incompatible;
            default: return new ArrayList<>();
        }
    }

    /** Builds the model from a raw parsed {@code onyx.mod.json} object. */
    public static ModMetadata fromJson(Map<String, Object> root) {
        List<String> problems = new ArrayList<>();
        return fromJson(root, problems);
    }

    /** Same as {@link #fromJson(Map)} but collects problems instead of failing fast. */
    public static ModMetadata fromJson(Map<String, Object> root, List<String> problems) {
        if (root == null) {
            throw new IllegalArgumentException("metadata root is null");
        }
        String id = JsonUtils.string(root, "id");
        String name = JsonUtils.string(root, "name");
        String version = JsonUtils.string(root, "version");
        if (id == null) problems.add("field 'id' missing or not a string");
        if (name == null) problems.add("field 'name' missing or not a string");
        if (version == null) problems.add("field 'version' missing or not a string");

        String minecraft = joinRangeSpec(root, "minecraft_versions");
        String loader = joinRangeSpec(root, "loader_version");
        String java = joinRangeSpec(root, "java_versions");

        List<String> authors = JsonUtils.stringList(root, "authors");
        List<String> permissions = JsonUtils.stringList(root, "permissions");

        Environment environment = null;
        String envRaw = JsonUtils.string(root, "environment");
        if (envRaw != null) {
            environment = Environment.parse(envRaw, problems);
        }

        Map<String, List<String>> entrypoints = new LinkedHashMap<>();
        Map<String, Object> epRaw = JsonUtils.map(root, "entrypoints");
        if (epRaw != null) {
            for (Map.Entry<String, Object> e : epRaw.entrySet()) {
                entrypoints.put(e.getKey(), JsonUtils.stringList(epRaw, e.getKey()));
            }
        }

        Map<String, Object> events = JsonUtils.map(root, "events");

        Map<String, List<String>> transformations = new LinkedHashMap<>();
        Map<String, Object> trRaw = JsonUtils.map(root, "transformations");
        if (trRaw != null) {
            for (Map.Entry<String, Object> e : trRaw.entrySet()) {
                transformations.put(e.getKey(), JsonUtils.stringList(trRaw, e.getKey()));
            }
        }

        List<DependencySpec> required = readDeps(root, "required", problems);
        List<DependencySpec> optional = readDeps(root, "optional", problems);
        List<DependencySpec> incompatible = readDeps(root, "incompatible", problems);

        List<String> unknownKeys = new ArrayList<>();
        for (String key : root.keySet()) {
            if (!ModMetadataFormat.KNOWN_KEYS.contains(key)) {
                unknownKeys.add(key);
            }
        }

        return new ModMetadata(id, name, version,
                JsonUtils.string(root, "description"),
                JsonUtils.string(root, "website"),
                JsonUtils.string(root, "license"),
                JsonUtils.string(root, "icon"),
                minecraft, loader, java,
                authors, permissions, environment, entrypoints, events, transformations,
                required, optional, incompatible, unknownKeys);
    }

    private static String joinRangeSpec(Map<String, Object> root, String key) {
        Object raw = root.get(key);
        if (raw == null) {
            return null;
        }
        if (raw instanceof String) {
            return JsonUtils.asString(raw);
        }
        List<String> parts = JsonUtils.stringList(root, key);
        return parts.isEmpty() ? null : String.join(",", parts);
    }

    private static List<DependencySpec> readDeps(Map<String, Object> root, String kind, List<String> problems) {
        List<DependencySpec> specs = new ArrayList<>();
        Map<String, Object> deps = JsonUtils.map(root, "dependencies");
        if (deps == null) {
            return specs;
        }
        List<Object> list = JsonUtils.list(deps, kind);
        if (list == null) {
            return specs;
        }
        for (Object e : list) {
            Map<String, Object> dep = JsonUtils.asMap(e);
            if (dep == null) {
                problems.add("dependencies." + kind + ": entry is not an object");
                continue;
            }
            String depId = JsonUtils.string(dep, "id");
            if (depId == null) {
                problems.add("dependencies." + kind + ": entry without id");
                continue;
            }
            specs.add(new DependencySpec(depId, JsonUtils.string(dep, "version")));
        }
        return specs;
    }

    @Override
    public String toString() {
        return id + " " + version;
    }
}
