package net.onyx.loader.discovery;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Everything read from a mod jar in a single pass (avoids opening the jar
 * twice - system 23). Also the unit stored/loaded from the metadata cache.
 */
public final class JarContents {

    public final Path path;
    public final long size;
    public final long mtime;
    public final String sha256;          // "" when not computed
    public final boolean hasModJson;
    public final Map<String, Object> metadataRaw; // null when absent/invalid
    public final List<String> parseProblems;      // JSON problems
    public final Set<String> classNames;          // dotted names of *.class entries
    public final Set<String> packages;            // packages that contain classes
    public final List<String> nestedJars;         // file names under META-INF/jars/
    public final String ioError;                  // null when the jar was readable

    public JarContents(Path path, long size, long mtime, String sha256, boolean hasModJson,
                       Map<String, Object> metadataRaw, List<String> parseProblems,
                       Set<String> classNames, Set<String> packages, List<String> nestedJars,
                       String ioError) {
        this.path = path;
        this.size = size;
        this.mtime = mtime;
        this.sha256 = sha256 == null ? "" : sha256;
        this.hasModJson = hasModJson;
        this.metadataRaw = metadataRaw;
        this.parseProblems = parseProblems;
        this.classNames = classNames;
        this.packages = packages;
        this.nestedJars = nestedJars;
        this.ioError = ioError;
    }

    /** Cache key: path + size + mtime (system 1). */
    public String key() {
        return path + "|" + size + "|" + mtime;
    }

    public boolean readable() {
        return ioError == null;
    }
}
