package net.onyx.loader.diagnostics;

import net.onyx.loader.OnyxLoaderVersion;
import net.onyx.loader.conflict.ConflictReport;
import net.onyx.loader.devmode.DeveloperMode;
import net.onyx.loader.util.FileUtil;
import net.onyx.loader.util.JsonUtils;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * System 24 - DiagnosticsReport.
 * Final JSON + text report: mod counts, loaded mods, dropped mods with
 * reasons, conflicts and per-stage timings. Written to
 * {@code .onyx-cache/diagnostics-report.json} / {@code .txt}.
 */
public final class DiagnosticsReport {

    private final Map<String, Object> data = new LinkedHashMap<>();

    public void put(String key, Object value) {
        data.put(key, value);
    }

    public void setCounts(int discovered, int parsed, int kept, int loaded, int failed, int dropped) {
        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("discoveredJars", discovered);
        counts.put("parsedMetadata", parsed);
        counts.put("keptAfterValidation", kept);
        counts.put("loadedSuccessfully", loaded);
        counts.put("failed", failed);
        counts.put("dropped", dropped);
        data.put("counts", counts);
    }

    public void setEnvironment(String environment, String modsDir, String runtime) {
        data.put("loader", OnyxLoaderVersion.NAME + " v" + OnyxLoaderVersion.LOADER_VERSION
                + " (API " + OnyxLoaderVersion.API_VERSION + ")");
        data.put("environment", environment);
        data.put("modsDir", modsDir);
        data.put("runtime", runtime);
        data.put("devmode", DeveloperMode.enabled());
        data.put("timestamp", java.time.Instant.now().toString());
    }

    public void setDropped(List<Map<String, String>> dropped) {
        data.put("dropped", dropped);
    }

    public void setLoaded(List<String> loadedIds) {
        data.put("loadedMods", loadedIds);
    }

    public void setFailed(Map<String, String> failedWithReason) {
        data.put("failedMods", failedWithReason);
    }

    public void setConflicts(ConflictReport conflicts) {
        data.put("conflicts", conflicts.formatted());
    }

    public void setStageTimings(List<Map<String, Object>> timings) {
        data.put("stageTimings", timings);
    }

    public void setExtra(String key, Object value) {
        data.put(key, value);
    }

    public String toJson() {
        return JsonUtils.write(data, true);
    }

    public String toText() {
        StringBuilder sb = new StringBuilder();
        sb.append("=========== ONYX Loader Diagnostics ===========\n");
        append(sb, data, 0);
        sb.append("===============================================\n");
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    private static void append(StringBuilder sb, Map<String, Object> map, int depth) {
        for (Map.Entry<String, Object> e : map.entrySet()) {
            sb.append((String.join("", java.util.Collections.nCopies((depth), "  ")))).append(e.getKey()).append(": ");
            Object v = e.getValue();
            if (v instanceof Map) {
                sb.append('\n');
                append(sb, (Map<String, Object>) v, depth + 1);
            } else if (v instanceof List) {
                List<Object> list = (List<Object>) v;
                if (list.isEmpty()) {
                    sb.append("[]\n");
                } else {
                    sb.append('\n');
                    for (Object o : list) {
                        sb.append((String.join("", java.util.Collections.nCopies((depth + 1), "  ")))).append("- ").append(o).append('\n');
                    }
                }
            } else {
                sb.append(v).append('\n');
            }
        }
    }

    /** Writes JSON + text into the cache dir; returns the JSON path. */
    public Path write(Path cacheDir) {
        FileUtil.ensureDirectory(cacheDir);
        Path json = cacheDir.resolve("diagnostics-report.json");
        Path text = cacheDir.resolve("diagnostics-report.txt");
        FileUtil.writeString(json, toJson());
        FileUtil.writeString(text, toText());
        return json;
    }

    /** Convenience builder for a stage timing entry. */
    public static Map<String, Object> timing(String stage, long millis, String note) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("stage", stage);
        map.put("millis", millis);
        map.put("note", note);
        return map;
    }
}
