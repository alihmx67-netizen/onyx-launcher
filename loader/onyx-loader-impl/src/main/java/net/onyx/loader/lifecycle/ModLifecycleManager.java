package net.onyx.loader.lifecycle;

import net.onyx.loader.ModContainer;
import net.onyx.loader.api.OnyxLogger;
import net.onyx.loader.crash.CrashIsolationAndReporting;
import net.onyx.loader.entrypoint.EntrypointSystem;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * System 7 - ModLifecycleManager.
 * Drives the CONSTRUCT &rarr; PRE_LAUNCH &rarr; EARLY_INIT &rarr; INIT &rarr;
 * POST_INIT &rarr; STARTED &rarr; STOPPING &rarr; STOPPED progression with
 * per-mod state tracking and failure isolation (a failed mod cannot advance;
 * its dependents are stopped as well, all other mods continue).
 */
public final class ModLifecycleManager {

    private final EntrypointSystem entrypoints;
    private final CrashIsolationAndReporting crash;
    private final List<ModContainer> order;
    private final OnyxLogger log = OnyxLogger.get("onyx-lifecycle");
    private final List<String> transitions = new ArrayList<>();

    public ModLifecycleManager(EntrypointSystem entrypoints, CrashIsolationAndReporting crash, List<ModContainer> order) {
        this.entrypoints = entrypoints;
        this.crash = crash;
        this.order = order;
    }

    /** Runs one phase for every eligible mod (sequential, topological order). */
    public void runPhase(LifecyclePhase phase) {
        for (ModContainer mod : order) {
            runPhaseForMod(phase, mod);
        }
        propagateFailures(phase.name());
    }

    /** Runs one phase for exactly one mod (used by the parallel init manager). */
    public void runPhaseForMod(LifecyclePhase phase, ModContainer mod) {
        if (mod.isFailedOrDropped()) {
            return;
        }
        if (!phase.canEnter(mod)) {
            transitions.add(mod.id + ": blocked at " + phase + " (state " + mod.state() + ")");
            return;
        }
        crash.run(mod, phase.name(), () -> {
            executePhase(mod, phase);
            return null;
        }, null);
    }

    private void executePhase(ModContainer mod, LifecyclePhase phase) {
        if (phase == LifecyclePhase.CONSTRUCT) {
            // mod context (adapter, config dir handle, logger) already built
        } else if (phase == LifecyclePhase.PRE_LAUNCH) {
            entrypoints.constructAndInvokePrelaunch(mod);
        } else if (phase == LifecyclePhase.EARLY_INIT) {
            // hook phase for future early-runtime setup (documented in README)
        } else if (phase == LifecyclePhase.INIT) {
            entrypoints.invokeAll(mod);
        } else {
            // POST_INIT, STARTED, STOPPING, STOPPED — plain state transitions
        }
        if (mod.isFailedOrDropped()) {
            // a crash isolation failure happened during this phase: keep the
            // failure state instead of advancing (system 7 progression guard)
            transitions.add(mod.id + ": blocked by failure during " + phase);
            return;
        }
        mod.setState(phase.producedState);
        if (phase == LifecyclePhase.STARTED) {
            log.info("mod started: " + mod.id);
        }
        if (phase == LifecyclePhase.STOPPED) {
            log.info("mod stopped: " + mod.id);
        }
        transitions.add(mod.id + ": " + phase + " -> " + mod.state());
    }

    /**
     * Marks every healthy mod whose required dependency has terminally failed
     * as failed as well, repeating until stable.
     */
    public void propagateFailures(String phaseName) {
        boolean changed = true;
        while (changed) {
            changed = false;
            for (ModContainer mod : order) {
                if (mod.isFailedOrDropped()) {
                    continue;
                }
                for (net.onyx.loader.metadata.DependencySpec dep : mod.metadata.required) {
                    ModContainer target = findById(dep.id);
                    if (dep.id != null && target != null && target.isFailedOrDropped()) {
                        mod.fail("dependency '" + dep.id + "' did not survive phase " + phaseName
                                + " (" + target.state() + ")");
                        transitions.add(mod.id + ": failed due to dependency " + dep.id);
                        changed = true;
                        break;
                    }
                }
            }
        }
    }

    private ModContainer findById(String id) {
        if (id == null) {
            return null;
        }
        for (ModContainer mod : order) {
            if (id.equals(mod.id)) {
                return mod;
            }
        }
        return null;
    }

    /** Shutdown: STOPPING + STOPPED phases. */
    public void shutdown() {
        runPhase(LifecyclePhase.STOPPING);
        runPhase(LifecyclePhase.STOPPED);
    }

    /** State summary grouped by state name. */
    public Map<String, Integer> stateSummary() {
        Map<String, Integer> summary = new LinkedHashMap<>();
        for (ModContainer mod : order) {
            summary.merge(mod.state().name(), 1, Integer::sum);
        }
        return summary;
    }

    public List<String> transitions() {
        return new ArrayList<>(transitions);
    }

    public String summary() {
        StringBuilder sb = new StringBuilder("lifecycle summary:\n");
        for (Map.Entry<String, Integer> e : stateSummary().entrySet()) {
            sb.append("  ").append(e.getKey()).append(": ").append(e.getValue()).append('\n');
        }
        return sb.toString();
    }
}
