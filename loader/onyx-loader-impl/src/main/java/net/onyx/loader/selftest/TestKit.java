package net.onyx.loader.selftest;

import net.onyx.loader.util.JsonUtils;

import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Builds test mods on the fly: compiles small sources and packages jars. */
public final class TestKit {

    private TestKit() {
    }

    /** Compiles sources (key = relative path with '/', value = java source). */
    public static Map<String, byte[]> compile(Path workDir, Map<String, String> sources) throws IOException {
        Path srcDir = workDir.resolve("src");
        Path outDir = workDir.resolve("classes");
        Files.createDirectories(srcDir);
        Files.createDirectories(outDir);

        List<File> files = new ArrayList<>();
        for (Map.Entry<String, String> e : sources.entrySet()) {
            Path file = srcDir.resolve(e.getKey());
            Files.createDirectories(file.toAbsolutePath().getParent());
            Files.write(file, e.getValue().getBytes(StandardCharsets.UTF_8));
            files.add(file.toFile());
        }
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new IllegalStateException("no system java compiler available (JDK required)");
        }
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager fm = compiler.getStandardFileManager(diagnostics, Locale.ROOT, StandardCharsets.UTF_8)) {
            fm.setLocation(StandardLocation.CLASS_OUTPUT, java.util.Arrays.asList(outDir.toFile()));
            fm.setLocation(StandardLocation.CLASS_PATH, classpathFiles());
            Iterable<? extends JavaFileObject> units = fm.getJavaFileObjectsFromFiles(files);
            // --release 21: mods target a stable class file version. ASM 9.7 cannot
            // parse Java 25 class files (v69), so test mods are emitted as v65.
            JavaCompiler.CompilationTask task = compiler.getTask(
                    null, fm, diagnostics, java.util.Arrays.asList("-encoding", "UTF-8", "--release", "21"), null, units);
            if (!Boolean.TRUE.equals(task.call())) {
                StringBuilder sb = new StringBuilder("test mod compilation failed:\n");
                for (javax.tools.Diagnostic<? extends JavaFileObject> d : diagnostics.getDiagnostics()) {
                    sb.append(d).append('\n');
                }
                throw new IllegalStateException(sb.toString());
            }
        }
        Map<String, byte[]> classBytes = new LinkedHashMap<>();
        try (Stream<Path> walk = Files.walk(outDir)) {
            for (Path p : walk.filter(Files::isRegularFile).sorted(Comparator.naturalOrder()).collect(java.util.stream.Collectors.toList())) {
                String rel = outDir.relativize(p).toString().replace('\\', '/');
                classBytes.put(rel, Files.readAllBytes(p));
            }
        }
        return classBytes;
    }

    private static List<File> classpathFiles() {
        List<File> out = new ArrayList<>();
        String cp = System.getProperty("java.class.path", "");
        for (String element : cp.split(java.util.regex.Pattern.quote(File.pathSeparator))) {
            if (!element.trim().isEmpty()) {
                out.add(new File(element));
            }
        }
        return out;
    }

    /** Writes a jar from entries (key = entry name with '/'). */
    public static void writeJar(Path jar, Map<String, byte[]> entries) throws IOException {
        Path parent = jar.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(jar))) {
            for (Map.Entry<String, byte[]> e : entries.entrySet()) {
                zos.putNextEntry(new ZipEntry(e.getKey()));
                zos.write(e.getValue());
                zos.closeEntry();
            }
        }
    }

    public static byte[] jsonBytes(Map<String, Object> metadata) {
        return JsonUtils.write(metadata, false).getBytes(StandardCharsets.UTF_8);
    }

    /** Writes a plain (non-jar) file, e.g. the security manifest. */
    public static void writeJarless(Object value, Path file) throws IOException {
        Path parent = file.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.write(file, JsonUtils.write(value, true).getBytes(StandardCharsets.UTF_8));
    }

    public static void deleteFile(Path file) throws IOException {
        Files.deleteIfExists(file);
    }

    /** A valid minimal onyx.mod.json map for a test mod. */
    public static Map<String, Object> meta(String id) {
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("id", id);
        meta.put("name", "Test Mod " + id);
        meta.put("version", "1.0.0");
        meta.put("environment", "both");
        Map<String, Object> deps = new LinkedHashMap<>();
        deps.put("required", java.util.Collections.emptyList());
        deps.put("optional", java.util.Collections.emptyList());
        deps.put("incompatible", java.util.Collections.emptyList());
        meta.put("dependencies", deps);
        Map<String, Object> entrypoints = new LinkedHashMap<>();
        meta.put("entrypoints", entrypoints);
        meta.put("events", new LinkedHashMap<String, Object>());
        meta.put("transformations", new LinkedHashMap<String, Object>());
        meta.put("permissions", java.util.Collections.emptyList());
        meta.put("license", "MIT");
        return meta;
    }

    /** Standard test mod initializer source. */
    public static String initClass(String pkg, String cls, String body) {
        return "package " + pkg + ";\n"
                + "import net.onyx.loader.api.*;\n"
                + "import net.onyx.loader.selftest.Marker;\n"
                + "public class " + cls + " implements OnyxModInitializer {\n"
                + "  @Override\n"
                + "  public void onInitialize(OnyxMod mod) {\n"
                + "    Marker.write(mod.id(), \"init\");\n"
                + body
                + "\n  }\n"
                + "}\n";
    }

    /** Test mod initializer source with a specific marker tag. */
    public static String sideClass(String pkg, String cls, String tag) {
        return "package " + pkg + ";\n"
                + "import net.onyx.loader.api.*;\n"
                + "import net.onyx.loader.selftest.Marker;\n"
                + "public class " + cls + " implements OnyxModInitializer {\n"
                + "  @Override\n"
                + "  public void onInitialize(OnyxMod mod) {\n"
                + "    Marker.write(mod.id(), \"" + tag + "\");\n"
                + "  }\n"
                + "}\n";
    }

    public static String javaPath(String pkg, String cls) {
        return pkg.replace('.', '/') + "/" + cls + ".java";
    }

    public static String safe(String id) {
        return id.replace('-', '_');
    }
}
