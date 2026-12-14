package net.onyx.loader.selftest;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Marker helper used by self-test mod classes (they run inside mod
 * classloaders) to record lifecycle events into files.
 * Enabled via system property {@code onyx.selftest.markerDir}.
 */
public final class Marker {

    private Marker() {
    }

    public static void write(String modId, String phase) {
        String dir = System.getProperty("onyx.selftest.markerDir");
        if (dir == null) {
            return;
        }
        try {
            Path dirPath = java.nio.file.Paths.get(dir);
            Files.createDirectories(dirPath);
            append(dirPath.resolve(modId + ".log"), phase);
            append(dirPath.resolve("_sequence.log"), modId + ":" + phase);
        } catch (IOException e) {
            throw new IllegalStateException("marker write failed: " + e, e);
        }
    }

    private static synchronized void append(Path file, String line) throws IOException {
        Files.write(file, (line + "\n").getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    public static List<String> read(Path dir, String modId) throws IOException {
        return readLines(dir.resolve(modId + ".log"));
    }

    public static List<String> readSequence(Path dir) throws IOException {
        return readLines(dir.resolve("_sequence.log"));
    }

    private static List<String> readLines(Path file) throws IOException {
        if (!Files.exists(file)) {
            return new ArrayList<>();
        }
        return Files.readAllLines(file, StandardCharsets.UTF_8);
    }
}
