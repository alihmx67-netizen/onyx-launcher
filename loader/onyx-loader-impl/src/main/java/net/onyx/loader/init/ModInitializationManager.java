package net.onyx.loader.init;

import net.onyx.loader.ModContainer;
import net.onyx.loader.lifecycle.LifecyclePhase;
import net.onyx.loader.lifecycle.ModLifecycleManager;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * System 8 - ModInitializationManager.
 *
 * <p>Drives initialization in dependency order. When {@code onyx.init.parallel=true}
 * is set, independent mods (same dependency level) initialize in parallel
 * while level barriers keep the overall ordering deterministic.</p>
 */
public final class ModInitializationManager {

    /** Report of the initialization run. */
    public static final class InitReport {
        public final String mode;
        public final int levels;
        public final List<String> order = new ArrayList<>();

        InitReport(String mode, int levels) {
            this.mode = mode;
            this.levels = levels;
        }
    }

    private final ModLifecycleManager lifecycle;

    public ModInitializationManager(ModLifecycleManager lifecycle) {
        this.lifecycle = lifecycle;
    }

    /**
     * Runs the startup phases (everything up to STARTED).
     *
     * @param parallel parallel initialization of independent mods
     */
    public InitReport runStartup(List<ModContainer> order, boolean parallel) {
        lifecycle.runPhase(LifecyclePhase.CONSTRUCT);
        lifecycle.runPhase(LifecyclePhase.PRE_LAUNCH);
        lifecycle.runPhase(LifecyclePhase.EARLY_INIT);
        InitReport report = runInit(order, parallel);
        lifecycle.runPhase(LifecyclePhase.POST_INIT);
        lifecycle.runPhase(LifecyclePhase.STARTED);
        return report;
    }

    private InitReport runInit(List<ModContainer> order, boolean parallel) {
        Map<ModContainer, Integer> levels = computeLevels(order);
        int maxLevel = 0;
        for (int level : levels.values()) {
            maxLevel = Math.max(maxLevel, level);
        }
        InitReport report = new InitReport(parallel ? "parallel (level based)" : "sequential", maxLevel + 1);
        if (!parallel) {
            for (ModContainer mod : order) {
                report.order.add(mod.id);
                lifecycle.runPhaseForMod(LifecyclePhase.INIT, mod);
            }
            lifecycle.propagateFailures("INIT");
            return report;
        }
        Map<Integer, List<ModContainer>> groups = new LinkedHashMap<>();
        for (ModContainer mod : order) {
            groups.computeIfAbsent(levels.get(mod), k -> new ArrayList<>()).add(mod);
        }
        int threads = Math.min(4, Math.max(2, Runtime.getRuntime().availableProcessors() - 1));
        ExecutorService pool = Executors.newFixedThreadPool(threads, r -> {
            Thread t = new Thread(r, "onyx-init");
            t.setDaemon(true);
            return t;
        });
        try {
            for (List<ModContainer> group : groups.values()) {
                List<Future<?>> futures = new ArrayList<>();
                for (ModContainer mod : group) {
                    report.order.add(mod.id);
                    futures.add(pool.submit(() -> {
                        lifecycle.runPhaseForMod(LifecyclePhase.INIT, mod);
                        return null;
                    }));
                }
                for (Future<?> future : futures) {
                    future.get();
                }
                lifecycle.propagateFailures("INIT");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException e) {
            // isolated failures already recorded on the containers
        } finally {
            pool.shutdownNow();
        }
        return report;
    }

    /** Level = longest required-dependency chain (0 for standalone mods). */
    private Map<ModContainer, Integer> computeLevels(List<ModContainer> order) {
        Map<String, ModContainer> byId = new HashMap<>();
        for (ModContainer mod : order) {
            byId.put(mod.id, mod);
        }
        Map<ModContainer, Integer> levels = new HashMap<>();
        Set<String> visiting = new HashSet<>();
        for (ModContainer mod : order) {
            levelOf(mod, byId, levels, visiting);
        }
        return levels;
    }

    private int levelOf(ModContainer mod, Map<String, ModContainer> byId,
                        Map<ModContainer, Integer> levels, Set<String> visiting) {
        Integer cached = levels.get(mod);
        if (cached != null) {
            return cached;
        }
        if (!visiting.add(mod.id)) {
            return 0; // cycle already handled by the resolver
        }
        int level = 0;
        for (net.onyx.loader.metadata.DependencySpec dep : mod.metadata.required) {
            ModContainer target = dep.id == null ? null : byId.get(dep.id);
            if (target != null) {
                level = Math.max(level, levelOf(target, byId, levels, visiting) + 1);
            }
        }
        visiting.remove(mod.id);
        levels.put(mod, level);
        return level;
    }
}
