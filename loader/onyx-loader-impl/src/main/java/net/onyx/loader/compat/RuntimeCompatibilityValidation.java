package net.onyx.loader.compat;

import net.onyx.loader.metadata.ModMetadata;
import net.onyx.loader.version.OnyxVersion;
import net.onyx.loader.version.VersionRange;

/**
 * System 20 - RuntimeCompatibilityValidation.
 * Validates the running JVM against the optional {@code java_versions}
 * requirement and records environment details (java version/vendor, OS).
 */
public final class RuntimeCompatibilityValidation {

    private RuntimeCompatibilityValidation() {
    }

    public static final class RuntimeCheck {
        public final String modId;
        public final boolean accepted;
        public final String reason;   // null when accepted
        public final String note;     // informational, may be null
        public final String javaVersion;
        public final String javaVendor;
        public final String osName;
        public final String osArch;

        RuntimeCheck(String modId, boolean accepted, String reason, String note,
                     String javaVersion, String javaVendor, String osName, String osArch) {
            this.modId = modId;
            this.accepted = accepted;
            this.reason = reason;
            this.note = note;
            this.javaVersion = javaVersion;
            this.javaVendor = javaVendor;
            this.osName = osName;
            this.osArch = osArch;
        }
    }

    public static RuntimeCheck check(ModMetadata meta) {
        String javaVersion = System.getProperty("java.version", "unknown");
        String javaVendor = System.getProperty("java.vendor", "unknown");
        String osName = System.getProperty("os.name", "unknown");
        String osArch = System.getProperty("os.arch", "unknown");

        String spec = meta.javaVersions;
        if (spec == null || spec.trim().isEmpty()) {
            return new RuntimeCheck(meta.id, true, null,
                    "no java_versions requirement", javaVersion, javaVendor, osName, osArch);
        }
        VersionRange range;
        try {
            range = VersionRange.parse(spec);
        } catch (RuntimeException e) {
            return new RuntimeCheck(meta.id, false,
                    "unparseable java_versions '" + spec + "': " + e.getMessage(),
                    null, javaVersion, javaVendor, osName, osArch);
        }
        try {
            OnyxVersion current = OnyxVersion.parse(javaVersion);
            if (range.matches(current)) {
                return new RuntimeCheck(meta.id, true, null,
                        "java " + javaVersion + " satisfies '" + spec + "'",
                        javaVersion, javaVendor, osName, osArch);
            }
            return new RuntimeCheck(meta.id, false,
                    "requires java " + spec + " but running java " + javaVersion,
                    null, javaVersion, javaVendor, osName, osArch);
        } catch (RuntimeException e) {
            return new RuntimeCheck(meta.id, false,
                    "cannot parse running java version '" + javaVersion + "': " + e.getMessage(),
                    null, javaVersion, javaVendor, osName, osArch);
        }
    }

    /** Current JVM description used in diagnostics. */
    public static String runtimeDescription() {
        return "java " + System.getProperty("java.version", "?")
                + " (" + System.getProperty("java.vendor", "?") + ")"
                + " on " + System.getProperty("os.name", "?")
                + "/" + System.getProperty("os.arch", "?");
    }
}
