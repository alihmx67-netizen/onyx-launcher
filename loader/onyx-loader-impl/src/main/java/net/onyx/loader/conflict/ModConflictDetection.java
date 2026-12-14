package net.onyx.loader.conflict;

import net.onyx.loader.metadata.ModMetadata;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * System 18 - ModConflictDetection.
 * Detects: duplicate mod ids (with or without differing versions) and two
 * mods owning the same package. The exact losing jar is identified by path
 * so the pipeline drops precisely that mod (ONYX policy: the later jar loses).
 */
public final class ModConflictDetection {

    /** A mod plus the set of java packages it ships and its jar path. */
    public static final class ModPackageInfo {
        public final ModMetadata meta;
        public final Set<String> packages;
        public final Path path;

        public ModPackageInfo(ModMetadata meta, Set<String> packages, Path path) {
            this.meta = meta;
            this.packages = packages;
            this.path = path;
        }
    }

    /** Result of a scan over a parsed mod list. */
    public static final class Scan {
        public final List<ConflictEntry> entries = new ArrayList<>();
        /** Jar paths of the mods that lose a conflict. */
        public final List<Path> dropPaths = new ArrayList<>();
    }

    private ModConflictDetection() {
    }

    /**
     * @param mods parsed mods (with shipped packages) in deterministic order
     */
    public static Scan detect(List<ModPackageInfo> mods) {
        Scan scan = new Scan();

        // duplicate mod id (covers "two versions of the same mod")
        Map<String, ModPackageInfo> seen = new LinkedHashMap<>();
        for (ModPackageInfo info : mods) {
            ModMetadata meta = info.meta;
            if (meta.id == null) {
                continue;
            }
            ModPackageInfo previous = seen.putIfAbsent(meta.id, info);
            if (previous != null) {
                scan.entries.add(new ConflictEntry(ConflictEntry.ConflictType.DUPLICATE_ID,
                        "duplicate mod id '" + meta.id + "': " + previous.meta.version + " vs "
                                + meta.version + " (" + meta + ")",
                        java.util.Arrays.asList(meta.id)));
                scan.dropPaths.add(info.path); // the later jar loses
            }
        }

        // same owned package
        for (int i = 0; i < mods.size(); i++) {
            for (int j = i + 1; j < mods.size(); j++) {
                ModPackageInfo a = mods.get(i);
                ModPackageInfo b = mods.get(j);
                if (a.meta.id == null || b.meta.id == null || a.meta.id.equals(b.meta.id)) {
                    continue;
                }
                Set<String> overlap = new LinkedHashSet<>(a.packages);
                overlap.retainAll(b.packages);
                if (!overlap.isEmpty()) {
                    scan.entries.add(new ConflictEntry(ConflictEntry.ConflictType.PACKAGE_OVERLAP,
                            "package(s) owned by both '" + a.meta.id + "' and '" + b.meta.id + "': " + overlap,
                            java.util.Arrays.asList(a.meta.id, b.meta.id)));
                    scan.dropPaths.add(b.path); // the later jar loses
                }
            }
        }
        return scan;
    }
}
