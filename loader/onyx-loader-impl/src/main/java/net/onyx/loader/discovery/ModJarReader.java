package net.onyx.loader.discovery;

import net.onyx.loader.metadata.ModMetadataFormat;
import net.onyx.loader.util.FileUtil;
import net.onyx.loader.util.JsonUtils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Scanner;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Single-pass reader for a mod jar (system 23: never open the same jar twice
 * during discovery/parsing).
 */
public final class ModJarReader {

    private ModJarReader() {
    }

    public static JarContents inspect(Path jar, boolean computeSha256) {
        long size;
        long mtime;
        try {
            size = Files.size(jar);
            mtime = Files.getLastModifiedTime(jar).toMillis();
        } catch (IOException e) {
            return new JarContents(jar, -1, -1, "", false, null, new ArrayList<>(),
                    java.util.Collections.emptySet(), java.util.Collections.emptySet(), new ArrayList<>(), "cannot stat jar: " + e.getMessage());
        }
        String sha = computeSha256 ? FileUtil.sha256(jar) : "";
        try (JarFile jf = new JarFile(jar.toFile())) {
            boolean hasModJson = false;
            Map<String, Object> metadataRaw = null;
            List<String> problems = new ArrayList<>();
            Set<String> classNames = new LinkedHashSet<>();
            Set<String> packages = new LinkedHashSet<>();
            List<String> nestedJars = new ArrayList<>();

            for (JarEntry entry : jf.stream().toArray(JarEntry[]::new)) {
                String name = entry.getName();
                if (entry.isDirectory()) {
                    continue;
                }
                if (name.equals(ModMetadataFormat.MOD_FILE)) {
                    hasModJson = true;
                    metadataRaw = readMetadata(jf, entry, problems);
                } else if (name.startsWith("META-INF/jars/") && name.endsWith(".jar")) {
                    nestedJars.add(name.substring("META-INF/jars/".length()));
                } else if (name.endsWith(".class") && !name.startsWith("META-INF/")) {
                    String className = name.substring(0, name.length() - ".class".length())
                            .replace('/', '.');
                    if (className.endsWith(".module-info")) {
                        continue;
                    }
                    classNames.add(className);
                    int slash = name.lastIndexOf('/');
                    if (slash > 0) {
                        packages.add(name.substring(0, slash).replace('/', '.'));
                    }
                }
            }
            return new JarContents(jar, size, mtime, sha, hasModJson, metadataRaw, problems,
                    classNames, packages, nestedJars, null);
        } catch (IOException e) {
            return new JarContents(jar, size, mtime, sha, false, null, new ArrayList<>(),
                    java.util.Collections.emptySet(), java.util.Collections.emptySet(), new ArrayList<>(), "not a readable jar: " + e.getMessage());
        }
    }

    private static Map<String, Object> readMetadata(JarFile jf, JarEntry entry, List<String> problems) {
        try (InputStream in = jf.getInputStream(entry)) {
            String text = new Scanner(in, "UTF-8").useDelimiter("\\A").next();
            return JsonUtils.parseObject(text);
        } catch (RuntimeException e) {
            problems.add("invalid onyx.mod.json JSON: " + e.getMessage());
            return null;
        } catch (IOException e) {
            problems.add("cannot read onyx.mod.json: " + e.getMessage());
            return null;
        }
    }
}
