package net.onyx.loader.pipeline;

import net.onyx.api.command.CommandRegistry;
import net.onyx.api.registry.OnyxRegistry;
import net.onyx.loader.ModContainer;
import net.onyx.loader.conflict.ConflictReport;
import net.onyx.loader.diagnostics.DiagnosticsReport;
import net.onyx.loader.discovery.ModDiscoverySystem;
import net.onyx.loader.env.SideDetection;
import net.onyx.loader.event.OnyxEventBus;
import net.onyx.loader.init.ModInitializationManager;
import net.onyx.loader.lifecycle.ModLifecycleManager;
import net.onyx.loader.perf.StageTimer;
import net.onyx.loader.registry.ModRegistrySystem;
import net.onyx.loader.version.VersionCompatibilityManager;

import java.util.List;

/** Immutable result of a full pipeline run. */
public final class PipelineResult {

    public final List<ModContainer> mods;
    public final List<ModDrop> dropped;
    public final ConflictReport conflicts;
    public final List<String> stageLog;
    public final StageTimer timer;
    public final ModRegistrySystem registry;
    public final OnyxEventBus eventBus;
    public final CommandRegistry commands;
    public final OnyxRegistry apiRegistry;
    public final DiagnosticsReport diagnostics;
    public final ModLifecycleManager lifecycle;
    public final ModDiscoverySystem.DiscoveryResult discovery;
    public final ModInitializationManager.InitReport initReport;
    public final SideDetection.SideReport sideReport;
    public final VersionCompatibilityManager.CompatReport compatReport;

    PipelineResult(List<ModContainer> mods, List<ModDrop> dropped, ConflictReport conflicts,
                   List<String> stageLog, StageTimer timer, ModRegistrySystem registry,
                   OnyxEventBus eventBus, CommandRegistry commands, OnyxRegistry apiRegistry,
                   DiagnosticsReport diagnostics, ModLifecycleManager lifecycle,
                   ModDiscoverySystem.DiscoveryResult discovery,
                   ModInitializationManager.InitReport initReport,
                   SideDetection.SideReport sideReport,
                   VersionCompatibilityManager.CompatReport compatReport) {
        this.mods = mods;
        this.dropped = dropped;
        this.conflicts = conflicts;
        this.stageLog = stageLog;
        this.timer = timer;
        this.registry = registry;
        this.eventBus = eventBus;
        this.commands = commands;
        this.apiRegistry = apiRegistry;
        this.diagnostics = diagnostics;
        this.lifecycle = lifecycle;
        this.discovery = discovery;
        this.initReport = initReport;
        this.sideReport = sideReport;
        this.compatReport = compatReport;
    }

    /** Mods that reached STARTED or beyond. */
    public List<ModContainer> loadedMods() {
        List<ModContainer> loaded = new java.util.ArrayList<>();
        for (ModContainer mod : mods) {
            if (mod.state().isStartedOrBeyond()) {
                loaded.add(mod);
            }
        }
        return loaded;
    }
}
