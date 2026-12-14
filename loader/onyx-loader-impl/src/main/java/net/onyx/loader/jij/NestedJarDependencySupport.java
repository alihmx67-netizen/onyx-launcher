package net.onyx.loader.jij;

import net.onyx.loader.discovery.ModJarReader;
import net.onyx.loader.discovery.JarContents;
import net.onyx.loader.util.FileUtil;
import net.onyx.loader.util.JsonUtils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * System 15 - NestedJarDependencySupport (Jar-in-Jar).
 *
 * <p>Nested jars under {@code META-INF/jars/*.jar} are extracted once into
 * {@code .onyx-cache/jij/} and added to the owning mod's classloader
 * classpath. Identical content (same SHA-256) is deduplicated across mods;
 * the same library id embedded with different content is reported as a
 * conflict while keeping isolated copies per mod classloader.</p>
 */
public final class NestedJarDependencySupport {

    public static final String NESTED_PREFIX = "META-INF/jars/";

    public static final class JijResult {
        public final List<Path> extracted = new ArrayList<>();
        public final List<String> notes = new ArrayList<>();
    }

    private static final class LibraryIdentity {
        final String id;
        final String version;

        LibraryIdentity(String id, String version) {
            this.id = id;
            this.version = version;
        }
    }

    private final Path jijDir;
    /** sha256 -> extracted path (dedupe identical content). */
    private final Map<String, Path> bySha = new LinkedHashMap<>();
    /** library id -> sha (conflict detection across different content). */
    private final Map<String, String> byId = new HashMap<>();

    public NestedJarDependencySupport(Path jijDir) {
        this.jijDir = jijDir;
        FileUtil.ensureDirectory(jijDir);
    }

    public List<String> conflicts() {
        return new ArrayList<>(conflictLog);
    }

    private final List<String> conflictLog = new ArrayList<>();

    /** Extracts nested jars of one mod and returns classpath entries. */
    public JijResult process(String modId, Path modJar) {
        JijResult result = new JijResult();
        try (JarFile jar = new JarFile(modJar.toFile())) {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory() || !name.startsWith(NESTED_PREFIX) || !name.endsWith(".jar")) {
                    continue;
                }
                byte[] bytes;
                try (InputStream in = jar.getInputStream(entry)) {
                    bytes = readFully(in);
                }
                String sha = FileUtil.sha256(bytes);
                String fileName = name.substring(NESTED_PREFIX.length()).replace('/', '_');
                // content-addressed name: identical content dedupes, different content coexists
                Path target = jijDir.resolve(sha.substring(0, 16) + "-" + fileName);
                Path existing = bySha.get(sha);
                if (existing == null) {
                    if (!Files.exists(target)) {
                        Path tmp = jijDir.resolve(target.getFileName() + ".tmp-" + System.nanoTime());
                        Files.write(tmp, bytes);
                        try {
                            Files.move(tmp, target);
                        } catch (IOException moveFailed) {
                            Files.deleteIfExists(tmp);
                            Files.write(target, bytes); // fallback direct write
                        }
                    }
                    bySha.put(sha, target);
                } else {
                    target = existing;
                }
                LibraryIdentity identity = identify(target, fileName(name));
                if (identity != null) {
                    recordIdentity(modId, identity, sha, fileName(name));
                }
                result.extracted.add(target);
                result.notes.add(fileName(name));
            }
        } catch (IOException e) {
            result.notes.add("jiJ extraction failed for " + modJar + ": " + e.getMessage());
        }
        return result;
    }

    private static String fileName(String nestedEntry) {
        int slash = nestedEntry.lastIndexOf('/');
        return slash >= 0 ? nestedEntry.substring(slash + 1) : nestedEntry;
    }

    private LibraryIdentity identify(Path jar, String fallbackName) {
        JarContents contents = ModJarReader.inspect(jar, false);
        if (contents.metadataRaw != null) {
            String id = JsonUtils.string(contents.metadataRaw, "id");
            String version = JsonUtils.string(contents.metadataRaw, "version");
            if (id != null) {
                return new LibraryIdentity(id, version == null ? "unknown" : version);
            }
        }
        return new LibraryIdentity(fallbackName.endsWith(".jar")
                ? fallbackName.substring(0, fallbackName.length() - 4) : fallbackName, "unknown");
    }

    private void recordIdentity(String ownerModId, LibraryIdentity identity, String sha, String fileName) {
        String previousSha = byId.putIfAbsent(identity.id, sha);
        if (previousSha == null) {
            return;
        }
        if (!previousSha.equals(sha)) {
            conflictLog.add("nested library '" + identity.id + "' (" + fileName
                    + ") embedded by '" + ownerModId + "' has different content ("
                    + sha.substring(0, 12) + "...) than an earlier embedding ("
                    + previousSha.substring(0, 12) + "...); isolated copies kept");
        }
    }

    /** Inventory line for diagnostics. */
    public String inventory() {
        return "jiJ: " + bySha.size() + " unique nested jar(s) extracted to " + jijDir;
    }

    /** InputStream.readAllBytes() is Java 9+; manual loop for Java 8. */
    private static byte[] readFully(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int n;
        while ((n = in.read(chunk)) != -1) {
            buffer.write(chunk, 0, n);
        }
        return buffer.toByteArray();
    }
}
