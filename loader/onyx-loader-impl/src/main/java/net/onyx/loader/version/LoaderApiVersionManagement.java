package net.onyx.loader.version;

import net.onyx.loader.OnyxLoaderVersion;
import net.onyx.loader.metadata.ModMetadata;
import net.onyx.loader.util.JsonUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * System 21 - Loader API version management.
 * Validates a mod's {@code loader_version} requirement against
 * {@link OnyxLoaderVersion#API_VERSION}.
 */
public final class LoaderApiVersionManagement {

    private LoaderApiVersionManagement() {
    }

    public static String apiVersion() {
        return OnyxLoaderVersion.API_VERSION;
    }

    /**
     * @return {@code null} when the requirement is satisfied, otherwise a
     *         human readable failure reason.
     */
    public static String checkRequirement(ModMetadata metadata) {
        String spec = metadata.loaderVersions;
        if (spec == null || spec.trim().isEmpty()) {
            return null; // treated as "any loader version"
        }
        VersionRange range;
        try {
            range = VersionRange.parse(spec);
        } catch (RuntimeException e) {
            return "unparseable loader_version '" + spec + "': " + e.getMessage();
        }
        if (range.matches(apiVersion())) {
            return null;
        }
        return "requires loader version " + spec + " but ONYX loader API is " + apiVersion();
    }

    /** Convenience for raw metadata maps (used by tooling/tests). */
    public static String checkRequirement(Map<String, Object> rawMetadata) {
        Map<String, Object> map = JsonUtils.asMap(rawMetadata);
        if (map == null) {
            return "metadata is not an object";
        }
        String spec = JsonUtils.string(map, "loader_version");
        if (spec == null) {
            return null;
        }
        try {
            if (VersionRange.parse(spec).matches(apiVersion())) {
                return null;
            }
            return "requires loader version " + spec + " but ONYX loader API is " + apiVersion();
        } catch (RuntimeException e) {
            return "unparseable loader_version '" + spec + "': " + e.getMessage();
        }
    }

    public static List<String> supportedRangeDocumentation() {
        List<String> lines = new ArrayList<>();
        lines.add("Supported loader_version syntax: 1.0.0 (exact), >=1.0.0, <2.0.0,");
        lines.add(">=1.0.0 <2.0.0 (AND), 1.x (wildcard), *, comma separated alternatives (OR).");
        return lines;
    }
}
