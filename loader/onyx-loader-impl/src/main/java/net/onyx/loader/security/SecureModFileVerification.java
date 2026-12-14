package net.onyx.loader.security;

import net.onyx.loader.util.FileUtil;
import net.onyx.loader.util.JsonUtils;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * System 22 - secure mod file verification.
 *
 * <p>Optional manifest {@code .onyx-manifest.json} inside the mods directory:
 * <pre>
 * { "jars": { "my-mod.jar": "&lt;sha256 hex&gt;" } }
 * </pre>
 * When the manifest exists, every jar must be listed with a matching SHA-256;
 * otherwise the jar is rejected with a security warning. When no manifest
 * exists the loader emits an explicit warning that mods are untrusted Java code.</p>
 */
public final class SecureModFileVerification {

    public static final String MANIFEST_NAME = ".onyx-manifest.json";

    private SecureModFileVerification() {
    }

    public static final class Report {
        public final List<Path> allowed = new ArrayList<>();
        public final Map<Path, String> rejected = new LinkedHashMap<>();
        public final List<String> warnings = new ArrayList<>();
        public boolean manifestUsed;
    }

    public static Report verify(Path modsDir, List<Path> jars) {
        Report report = new Report();
        Path manifest = modsDir.resolve(MANIFEST_NAME);
        Map<String, String> expected = new LinkedHashMap<>();
        if (Files.exists(manifest)) {
            report.manifestUsed = true;
            try {
                Map<String, Object> root = JsonUtils.parseObject(FileUtil.readString(manifest));
                Map<String, Object> jarsSection = JsonUtils.map(root, "jars");
                Map<String, Object> source = jarsSection != null ? jarsSection : root;
                for (Map.Entry<String, Object> e : source.entrySet()) {
                    String hash = JsonUtils.asString(e.getValue());
                    if (hash != null && e.getKey().endsWith(".jar")) {
                        expected.put(e.getKey(), hash.toLowerCase().replace(" ", ""));
                    }
                }
            } catch (RuntimeException e) {
                report.warnings.add("manifest " + MANIFEST_NAME + " is invalid JSON (" + e.getMessage()
                        + ") - security verification is bypassed for this run");
                report.manifestUsed = false;
                expected.clear();
            }
        }
        if (report.manifestUsed) {
            for (Path jar : jars) {
                String name = jar.getFileName().toString();
                String expectedHash = expected.get(name);
                if (expectedHash == null) {
                    report.rejected.put(jar, "not listed in " + MANIFEST_NAME + " (unverified jar rejected)");
                    continue;
                }
                String actual = FileUtil.sha256(jar);
                if (!actual.equalsIgnoreCase(expectedHash)) {
                    report.rejected.put(jar, "SHA-256 mismatch (expected " + expectedHash + ", actual " + actual + ")");
                } else {
                    report.allowed.add(jar);
                }
            }
        } else {
            if (Files.exists(modsDir)) {
                report.warnings.add("SECURITY: no " + MANIFEST_NAME + " found in " + modsDir.toAbsolutePath()
                        + " - mods are UNTRUSTED Java code and run with full JVM privileges. "
                        + "Only install mods from sources you trust.");
            }
            report.allowed.addAll(jars);
        }
        return report;
    }
}
