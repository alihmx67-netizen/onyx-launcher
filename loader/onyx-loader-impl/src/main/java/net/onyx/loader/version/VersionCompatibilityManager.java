package net.onyx.loader.version;

import net.onyx.loader.metadata.ModMetadata;

import java.util.ArrayList;
import java.util.List;

/**
 * System 11 - VersionCompatibilityManager.
 * Checks {@code minecraft_versions} and {@code loader_version} of every mod
 * and reports the mods that must be dropped together with their reasons.
 */
public final class VersionCompatibilityManager {

    private VersionCompatibilityManager() {
    }

    public static final class Entry {
        public final String modId;
        public boolean accepted;
        public final List<String> reasons = new ArrayList<>();
        public final List<String> notes = new ArrayList<>();

        Entry(String modId, boolean accepted) {
            this.modId = modId;
            this.accepted = accepted;
        }
    }

    public static final class CompatReport {
        public final List<Entry> entries = new ArrayList<>();

        public List<String> rejectedReasons() {
            List<String> out = new ArrayList<>();
            for (Entry e : entries) {
                if (!e.accepted) {
                    out.add(e.modId + ": " + String.join("; ", e.reasons));
                }
            }
            return out;
        }

        public boolean rejected(String modId) {
            for (Entry e : entries) {
                if (e.modId.equals(modId) && !e.accepted) {
                    return true;
                }
            }
            return false;
        }

        public String reason(String modId) {
            for (Entry e : entries) {
                if (e.modId.equals(modId) && !e.accepted) {
                    return String.join("; ", e.reasons);
                }
            }
            return "";
        }

        public String summary() {
            long rejected = entries.stream().filter(e -> !e.accepted).count();
            return "version compatibility: checked " + entries.size() + ", rejected " + rejected;
        }
    }

    /**
     * @param gameVersion current game version or {@code null} when unknown
     *                    (minecraft_versions then only get parse-checked)
     */
    public static CompatReport check(List<ModMetadata> metas, String gameVersion) {
        CompatReport report = new CompatReport();
        for (ModMetadata meta : metas) {
            Entry entry = new Entry(meta.id, true);

            String mcSpec = meta.minecraftVersions;
            if (mcSpec == null || mcSpec.trim().isEmpty()) {
                entry.notes.add("no minecraft_versions declared - assumed compatible");
            } else {
                try {
                    VersionRange range = VersionRange.parse(mcSpec);
                    if (gameVersion == null) {
                        entry.notes.add("game version unknown - minecraft_versions '" + mcSpec + "' only parse-checked");
                    } else if (!range.matches(gameVersion)) {
                        entry.accepted = false;
                        entry.reasons.add("requires minecraft " + mcSpec + " but game version is " + gameVersion);
                    }
                } catch (RuntimeException e) {
                    entry.accepted = false;
                    entry.reasons.add("unparseable minecraft_versions '" + mcSpec + "': " + e.getMessage());
                }
            }

            String loaderProblem = LoaderApiVersionManagement.checkRequirement(meta);
            if (loaderProblem != null) {
                entry.accepted = false;
                entry.reasons.add(loaderProblem);
            }

            report.entries.add(entry);
        }
        return report;
    }
}
