package net.onyx.loader.metadata;

import net.onyx.loader.discovery.JarContents;
import net.onyx.loader.version.VersionRange;

import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * System 3 - strict validator for {@code onyx.mod.json}.
 * Rejects: missing required fields, bad ids, unparseable version ranges,
 * entrypoint classes missing from the jar, duplicate mod ids. Returns a
 * detailed list of errors and warnings.
 */
public final class ModMetadataValidator {

    private static final Pattern CLASS_NAME_PATTERN =
            Pattern.compile("^[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)*$");

    private ModMetadataValidator() {
    }

    /**
     * @param meta     parsed metadata
     * @param jar      jar contents (entrypoint existence check); may be null in tooling
     * @param idOwner  mod id -&gt; jar path already claimed by previous validations
     */
    public static ValidationResult validate(ModMetadata meta, JarContents jar, Map<String, String> idOwner) {
        ValidationResult r = new ValidationResult();
        if (meta == null) {
            r.error("metadata is null");
            return r;
        }

        // --- required core fields
        if (meta.id == null) {
            r.error("required field 'id' is missing");
        } else if (!ModMetadataFormat.ID_PATTERN.matcher(meta.id).matches()) {
            r.error("invalid mod id '" + meta.id + "' (must match " + ModMetadataFormat.ID_PATTERN.pattern() + ")");
        }
        if (meta.name == null) {
            r.error("required field 'name' is missing");
        }
        if (meta.version == null) {
            r.error("required field 'version' is missing");
        } else {
            try {
                net.onyx.loader.version.OnyxVersion.parse(meta.version);
            } catch (RuntimeException e) {
                r.error("invalid mod version '" + meta.version + "': " + e.getMessage());
            }
        }

        // --- recommended fields (warnings)
        if (meta.description == null) {
            r.warning("field 'description' is missing");
        }
        if (meta.license == null) {
            r.warning("field 'license' is missing");
        }

        // --- version ranges
        validateRange(r, "minecraft_versions", meta.minecraftVersions, false);
        validateRange(r, "loader_version", meta.loaderVersions, false);
        validateRange(r, "java_versions", meta.javaVersions, true);

        // --- environment
        if (meta.environment == null) {
            r.warning("field 'environment' is missing - assuming 'both'");
        }

        // --- entrypoints
        for (Map.Entry<String, java.util.List<String>> e : meta.entrypoints.entrySet()) {
            String side = e.getKey();
            if (!ModMetadataFormat.ENTRYPOINT_SIDES.contains(side)) {
                r.warning("unknown entrypoint side '" + side + "' (known: " + ModMetadataFormat.ENTRYPOINT_SIDES + ")");
                continue;
            }
            for (String cls : e.getValue()) {
                if (cls == null || !CLASS_NAME_PATTERN.matcher(cls).matches()) {
                    r.error("entrypoint '" + side + "' has invalid class name: " + cls);
                    continue;
                }
                if (jar != null && !jar.classNames.contains(cls)) {
                    r.error("entrypoint class not found in jar: " + cls);
                }
            }
        }

        // --- dependencies
        validateDeps(r, meta, "required", meta.required);
        validateDeps(r, meta, "optional", meta.optional);
        validateDeps(r, meta, "incompatible", meta.incompatible);

        // --- transformations
        for (String kind : meta.transformations.keySet()) {
            if (!ModMetadataFormat.TRANSFORMATION_KINDS.contains(kind)) {
                r.warning("unknown transformation kind '" + kind + "' (known: " + ModMetadataFormat.TRANSFORMATION_KINDS + ")");
            }
        }

        // --- unknown keys
        for (String unknown : meta.unknownKeys) {
            r.warning("unknown top-level field '" + unknown + "'");
        }

        // --- duplicate mod id (global check)
        if (meta.id != null && idOwner != null) {
            String owner = idOwner.get(meta.id);
            if (owner != null && (jar == null || !owner.equals(jar.path.toString()))) {
                r.error("duplicate mod id '" + meta.id + "' - already provided by " + owner);
            }
        }

        return r;
    }

    private static void validateRange(ValidationResult r, String field, String spec, boolean optionalSilent) {
        if (spec == null || spec.trim().isEmpty()) {
            if (!optionalSilent) {
                r.warning("field '" + field + "' is missing - assuming '*' (any version)");
            }
            return;
        }
        try {
            VersionRange.parse(spec);
        } catch (RuntimeException e) {
            r.error("unparseable " + field + " '" + spec + "': " + e.getMessage());
        }
    }

    private static void validateDeps(ValidationResult r, ModMetadata meta, String kind, java.util.List<DependencySpec> deps) {
        for (DependencySpec dep : deps) {
            if (dep.id != null && !ModMetadataFormat.ID_PATTERN.matcher(dep.id).matches()) {
                r.error("dependencies." + kind + ": invalid dependency id '" + dep.id + "'");
            }
            if (!dep.anyVersion()) {
                try {
                    VersionRange.parse(dep.version);
                } catch (RuntimeException e) {
                    r.error("dependencies." + kind + ": unparseable version '" + dep.version
                            + "' for dependency '" + dep.id + "'");
                }
            }
            if (meta.id != null && meta.id.equals(dep.id)) {
                if (kind.equals("incompatible")) {
                    r.error("mod '" + meta.id + "' declares itself incompatible with itself");
                } else {
                    r.warning("mod '" + meta.id + "' declares a " + kind + " dependency on itself");
                }
            }
        }
    }
}
