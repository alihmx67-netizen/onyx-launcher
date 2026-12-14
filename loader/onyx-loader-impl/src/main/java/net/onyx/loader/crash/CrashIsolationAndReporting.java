package net.onyx.loader.crash;

import net.onyx.loader.ModContainer;
import net.onyx.loader.OnyxLoaderVersion;
import net.onyx.loader.compat.RuntimeCompatibilityValidation;
import net.onyx.loader.util.FileUtil;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

/**
 * System 19 - CrashIsolationAndReporting.
 *
 * <p>Every per-mod lifecycle/entrypoint execution is wrapped. When a mod
 * fails: the mod is disabled, a full crash report is written to
 * {@code .onyx-cache/crash-reports/<id>-<timestamp>.txt} and loading of the
 * remaining mods continues. A final summary lists all isolated failures.</p>
 */
public final class CrashIsolationAndReporting {

    private final Path crashDir;
    private final Map<String, List<String>> failures = new LinkedHashMap<>();
    private int reportsWritten;

    public CrashIsolationAndReporting(Path crashDir) {
        this.crashDir = crashDir;
        FileUtil.ensureDirectory(crashDir);
    }

    /**
     * Runs a task isolated for one mod. On failure the mod is disabled, a
     * crash report is written and {@code onFailure} is returned.
     */
    public <T> T run(ModContainer mod, String phase, Callable<T> task, T onFailure) {
        try {
            return task.call();
        } catch (Throwable t) {
            Path report = writeReport(mod, phase, t);
            mod.fail("crash in phase " + phase + ": " + t
                    + (report == null ? "" : " (report: " + report.getFileName() + ")"));
            recordFailure(mod.id, phase + ": " + t);
            return onFailure;
        }
    }

    /** Runs a task that has no return value. */
    public void run(ModContainer mod, String phase, Runnable task) {
        run(mod, phase, () -> {
            task.run();
            return null;
        }, null);
    }

    private Path writeReport(ModContainer mod, String phase, Throwable t) {
        try {
            long now = System.currentTimeMillis();
            Path file = crashDir.resolve(mod.id + "-" + FileUtil.timestamp(now) + ".txt");
            StringWriter stack = new StringWriter();
            t.printStackTrace(new PrintWriter(stack));
            StringBuilder sb = new StringBuilder();
            sb.append("---- ONYX Mod Crash Report ----\n");
            sb.append("time      : ").append(java.time.Instant.ofEpochMilli(now)).append('\n');
            sb.append("mod       : ").append(mod.id).append(' ').append(mod.metadata.version).append('\n');
            sb.append("mod name  : ").append(mod.metadata.name).append('\n');
            sb.append("mod path  : ").append(mod.path).append('\n');
            sb.append("phase     : ").append(phase).append('\n');
            sb.append("state     : ").append(mod.state()).append('\n');
            sb.append("loader    : ").append(OnyxLoaderVersion.NAME).append(' ')
                    .append(OnyxLoaderVersion.LOADER_VERSION).append(" (API ").append(OnyxLoaderVersion.API_VERSION).append(")\n");
            sb.append("runtime   : ").append(RuntimeCompatibilityValidation.runtimeDescription()).append('\n');
            sb.append("\n---- Exception ----\n");
            sb.append(t.getClass().getName()).append(": ").append(t.getMessage()).append('\n');
            sb.append("\n---- Stack trace ----\n");
            sb.append(stack);
            sb.append("\n---- Previous mod errors ----\n");
            for (String error : mod.errors) {
                sb.append(error).append('\n');
            }
            FileUtil.writeString(file, sb.toString());
            reportsWritten++;
            return file;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private void recordFailure(String modId, String what) {
        failures.computeIfAbsent(modId, k -> new ArrayList<>()).add(what);
    }

    public int reportCount() {
        return reportsWritten;
    }

    public Map<String, List<String>> failures() {
        return new LinkedHashMap<>(failures);
    }

    public String summary() {
        if (failures.isEmpty()) {
            return "crash isolation: no isolated failures";
        }
        StringBuilder sb = new StringBuilder("crash isolation: ").append(failures.size())
                .append(" mod(s) isolated, ").append(reportsWritten).append(" report(s) written\n");
        for (Map.Entry<String, List<String>> e : failures.entrySet()) {
            sb.append("  ").append(e.getKey()).append(": ").append(e.getValue()).append('\n');
        }
        return sb.toString();
    }
}
