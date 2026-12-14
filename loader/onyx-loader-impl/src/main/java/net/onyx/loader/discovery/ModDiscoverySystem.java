package net.onyx.loader.discovery;

import net.onyx.loader.devmode.DeveloperMode;
import net.onyx.loader.perf.ModLoadingPerformanceOptimizer;
import net.onyx.loader.security.SecureModFileVerification;
import net.onyx.loader.util.FileUtil;
import net.onyx.loader.util.JsonUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * System 1 - ModDiscoverySystem.
 *
 * <p>Scans the mods directory for {@code .jar} files (top level only), runs
 * security verification, and reads {@code onyx.mod.json} from every jar via a
 * single {@link java.util.jar.JarFile} pass. A JSON cache index is maintained
 * at {@code .onyx-cache/mods-cache.json} keyed by path+size+mtime.</p>
 */
public final class ModDiscoverySystem {

    private ModDiscoverySystem() {
    }

    public static final String CACHE_FILE = "mods-cache.json";

    /** One accepted jar with its contents. */
    public static final class DiscoveredJar {
        public final Path path;
        public final JarContents contents;
        public final boolean fromCache;

        DiscoveredJar(Path path, JarContents contents, boolean fromCache) {
            this.path = path;
            this.contents = contents;
            this.fromCache = fromCache;
        }
    }

    public static final class DiscoveryResult {
        public final List<DiscoveredJar> accepted = new ArrayList<>();
        public final Map<Path, String> rejected = new LinkedHashMap<>();
        public final List<String> warnings = new ArrayList<>();
        public int cacheHits;
        public int cacheMisses;
        public boolean manifestUsed;
    }

    public static DiscoveryResult discover(Path modsDir, Path cacheDir, ModLoadingPerformanceOptimizer perf) {
        DiscoveryResult result = new DiscoveryResult();
        if (!Files.isDirectory(modsDir)) {
            result.warnings.add("mods directory does not exist: " + modsDir);
            return result;
        }
        List<Path> jars;
        try (Stream<Path> stream = Files.list(modsDir)) {
            jars = stream
                    .filter(p -> p.getFileName().toString().toLowerCase().endsWith(".jar"))
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .collect(Collectors.toList());
        } catch (IOException e) {
            result.warnings.add("cannot list mods directory: " + e.getMessage());
            return result;
        }

        // security verification (system 22)
        SecureModFileVerification.Report security = SecureModFileVerification.verify(modsDir, jars);
        result.rejected.putAll(security.rejected);
        result.warnings.addAll(security.warnings);
        result.manifestUsed = security.manifestUsed;

        // metadata cache (system 1 + 23)
        Map<String, JarContents> cache = DeveloperMode.enabled()
                ? new LinkedHashMap<>() // devmode: never reuse cached metadata
                : loadCache(cacheDir.resolve(CACHE_FILE));

        List<Path> toRead = new ArrayList<>();
        Map<Path, JarContents> resolved = new LinkedHashMap<>();
        for (Path jar : security.allowed) {
            JarContents cached = cache.get(cacheKey(jar));
            if (cached != null) {
                resolved.put(jar, cached);
                result.cacheHits++;
            } else {
                toRead.add(jar);
            }
        }
        result.cacheMisses = toRead.size();

        if (!toRead.isEmpty()) {
            perf.jarsRead += toRead.size();
            List<JarContents> read = perf.parallelMap(toRead, j -> ModJarReader.inspect(j, security.manifestUsed));
            for (int i = 0; i < toRead.size(); i++) {
                resolved.put(toRead.get(i), read.get(i));
            }
        }

        // assemble result and persist cache
        Map<String, JarContents> updated = new LinkedHashMap<>();
        for (Path jar : security.allowed) {
            JarContents contents = resolved.get(jar);
            if (contents == null) {
                continue;
            }
            boolean hit = cache.containsKey(contents.key());
            result.accepted.add(new DiscoveredJar(jar, contents, hit));
            updated.put(contents.key(), contents);
            if (!contents.readable()) {
                // readable() check happens again in the pipeline; keep it out of the cache
                updated.remove(contents.key());
                result.rejected.put(jar, contents.ioError);
            }
        }
        if (!DeveloperMode.enabled()) {
            saveCache(cacheDir.resolve(CACHE_FILE), updated);
        } else {
            result.warnings.add("devmode active - metadata cache was not written");
        }
        return result;
    }

    private static String cacheKey(Path jar) {
        try {
            return jar + "|" + Files.size(jar) + "|" + Files.getLastModifiedTime(jar).toMillis();
        } catch (IOException e) {
            return jar + "|error";
        }
    }

    private static Map<String, JarContents> loadCache(Path cacheFile) {
        if (!Files.exists(cacheFile)) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, Object> root = JsonUtils.parseObject(FileUtil.readString(cacheFile));
            List<Object> entries = JsonUtils.list(root, "entries");
            Map<String, JarContents> out = new LinkedHashMap<>();
            if (entries != null) {
                for (Object e : entries) {
                    Map<String, Object> entry = JsonUtils.asMap(e);
                    if (entry == null) {
                        continue;
                    }
                    String key = JsonUtils.string(entry, "key");
                    JarContents contents = fromCacheEntry(entry);
                    if (key != null && contents != null) {
                        out.put(key, contents);
                    }
                }
            }
            return out;
        } catch (RuntimeException e) {
            return new LinkedHashMap<>(); // corrupt cache -> rebuild
        }
    }

    private static JarContents fromCacheEntry(Map<String, Object> entry) {
        try {
            Path path = java.nio.file.Paths.get(JsonUtils.string(entry, "path"));
            long size = ((Number) JsonUtils.get(entry, "size", -1L)).longValue();
            long mtime = ((Number) JsonUtils.get(entry, "mtime", -1L)).longValue();
            String sha = JsonUtils.string(entry, "sha256");
            boolean hasModJson = JsonUtils.bool(entry, "hasModJson", false);
            Map<String, Object> metadataRaw = JsonUtils.map(entry, "metadataRaw");
            List<String> problems = JsonUtils.stringList(entry, "parseProblems");
            SetListAdapter classNames = new SetListAdapter(JsonUtils.list(entry, "classNames"));
            SetListAdapter packageList = new SetListAdapter(JsonUtils.list(entry, "packages"));
            List<String> nested = JsonUtils.stringList(entry, "nestedJars");
            return new JarContents(path, size, mtime, sha == null ? "" : sha, hasModJson, metadataRaw,
                    problems, classNames.asSet(), packageList.asSet(), nested, null);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static void saveCache(Path cacheFile, Map<String, JarContents> contentsByKey) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("version", 1);
        List<Map<String, Object>> entries = new ArrayList<>();
        for (JarContents c : contentsByKey.values()) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("key", c.key());
            entry.put("path", c.path.toString());
            entry.put("size", c.size);
            entry.put("mtime", c.mtime);
            entry.put("sha256", c.sha256);
            entry.put("hasModJson", c.hasModJson);
            entry.put("metadataRaw", c.metadataRaw);
            entry.put("parseProblems", c.parseProblems);
            entry.put("classNames", new ArrayList<>(c.classNames));
            entry.put("packages", new ArrayList<>(c.packages));
            entry.put("nestedJars", c.nestedJars);
            entries.add(entry);
        }
        root.put("entries", entries);
        FileUtil.writeString(cacheFile, JsonUtils.write(root, true));
    }

    /** Adapts a JSON list of strings to a Set. */
    private static final class SetListAdapter {
        private final List<String> values;

        SetListAdapter(List<Object> raw) {
            this.values = new ArrayList<>();
            if (raw != null) {
                for (Object o : raw) {
                    String s = JsonUtils.asString(o);
                    if (s != null) values.add(s);
                }
            }
        }

        java.util.Set<String> asSet() {
            return new java.util.LinkedHashSet<>(values);
        }
    }
}
