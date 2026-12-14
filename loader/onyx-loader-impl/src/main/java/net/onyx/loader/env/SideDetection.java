package net.onyx.loader.env;

import net.onyx.loader.api.ModEnvironment;
import net.onyx.loader.metadata.ModMetadata;

import java.util.ArrayList;
import java.util.List;

/**
 * System 10 - SideDetection.
 * Filters mods by declared {@code environment} versus the runtime
 * environment: a client-only mod is not loaded on a server and vice versa.
 */
public final class SideDetection {

    private SideDetection() {
    }

    public static final class SideReport {
        public final List<String> kept = new ArrayList<>();
        public final List<String> dropped = new ArrayList<>();
        public final ModEnvironment environment;

        SideReport(ModEnvironment environment) {
            this.environment = environment;
        }

        public String summary() {
            return "side detection (" + environment + "): kept " + kept.size()
                    + ", dropped " + dropped.size() + (dropped.isEmpty() ? "" : " -> " + dropped);
        }
    }

    public static SideReport filter(List<ModMetadata> metas, ModEnvironment env) {
        SideReport report = new SideReport(env);
        for (ModMetadata meta : metas) {
            ModMetadata.Environment declared = meta.environment;
            boolean keep;
            String reason = null;
            if (declared == null || declared == ModMetadata.Environment.BOTH) {
                keep = true;
            } else if (declared == ModMetadata.Environment.CLIENT) {
                keep = env.isClient();
                reason = "mod is client-only but runtime environment is " + env;
            } else {
                keep = env.isServer();
                reason = "mod is server-only but runtime environment is " + env;
            }
            if (keep) {
                report.kept.add(meta.id);
            } else {
                report.dropped.add(meta.id + " (" + reason + ")");
            }
        }
        return report;
    }
}
