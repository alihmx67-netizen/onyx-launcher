package net.onyx.loader.pipeline;

import net.onyx.api.OnyxApi;
import net.onyx.api.command.CommandRegistry;
import net.onyx.api.registry.OnyxRegistry;
import net.onyx.loader.ModContainer;
import net.onyx.loader.api.ModEnvironment;
import net.onyx.loader.api.OnyxLogger;
import net.onyx.loader.classload.ModClassLoader;
import net.onyx.loader.classload.PackageOwnerRegistry;
import net.onyx.loader.compat.RuntimeCompatibilityValidation;
import net.onyx.loader.conflict.ConflictEntry;
import net.onyx.loader.conflict.ConflictReport;
import net.onyx.loader.conflict.ModConflictDetection;
import net.onyx.loader.crash.CrashIsolationAndReporting;
import net.onyx.loader.dependency.DependencyResolver;
import net.onyx.loader.diagnostics.DiagnosticsReport;
import net.onyx.loader.discovery.JarContents;
import net.onyx.loader.discovery.ModDiscoverySystem;
import net.onyx.loader.entrypoint.EntrypointSystem;
import net.onyx.loader.env.SideDetection;
import net.onyx.loader.event.OnyxEventBus;
import net.onyx.loader.init.ModInitializationManager;
import net.onyx.loader.jij.NestedJarDependencySupport;
import net.onyx.loader.lifecycle.LoadedState;
import net.onyx.loader.lifecycle.ModLifecycleManager;
import net.onyx.loader.metadata.ModMetadata;
import net.onyx.loader.metadata.ModMetadataFormat;
import net.onyx.loader.metadata.ModMetadataValidator;
import net.onyx.loader.metadata.ValidationResult;
import net.onyx.loader.perf.ModLoadingPerformanceOptimizer;
import net.onyx.loader.perf.StageTimer;
import net.onyx.loader.registry.ModRegistrySystem;
import net.onyx.loader.transform.ClassTransformationFramework;
import net.onyx.loader.version.VersionCompatibilityManager;

import java.net.MalformedURLException;
import java.net.URL;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * System 2 - ModLoadingPipeline.
 *
 * <p>Stages: Discover &rarr; ParseMetadata &rarr; Validate &rarr;
 * ResolveDependencies &rarr; Sort &rarr; LoadClasses &rarr;
 * InstantiateEntrypoints &rarr; Lifecycle. Every stage is timed and logged;
 * rejections are collected as {@link ModDrop}s with detailed reasons.</p>
 */
public final class ModLoadingPipeline {

    private static final OnyxLogger LOG = OnyxLogger.get("onyx-pipeline");

    private ModLoadingPipeline() {
    }

    public static PipelineResult run(Path modsDir, Path cacheDir, ModEnvironment env,
                                     String gameVersion, Path configRoot) {
        StageTimer timer = new StageTimer();
        List<String> stageLog = new ArrayList<>();
        ModLoadingPerformanceOptimizer perf = new ModLoadingPerformanceOptimizer();
        ConflictReport conflicts = new ConflictReport();
        List<ModDrop> dropped = new ArrayList<>();
        OnyxEventBus eventBus = new OnyxEventBus();
        ModRegistrySystem registry = new ModRegistrySystem();
        OnyxRegistry apiRegistry = new OnyxRegistry();
        CommandRegistry commands = new CommandRegistry();
        CrashIsolationAndReporting crash = new CrashIsolationAndReporting(cacheDir.resolve("crash-reports"));
        Path effectiveConfigRoot = configRoot == null ? java.nio.file.Paths.get("config") : configRoot;

        // ---------------------------------------------------------------- DISCOVER
        timer.begin(PipelineStage.DISCOVER.name());
        ModDiscoverySystem.DiscoveryResult discovery = ModDiscoverySystem.discover(modsDir, cacheDir, perf);
        timer.end(discovery.accepted.size() + " jar(s) accepted, " + discovery.rejected.size() + " rejected");
        perf.cacheHits += discovery.cacheHits;
        perf.cacheMisses += discovery.cacheMisses;
        stageLog.add("DISCOVER: " + discovery.accepted.size() + " jar(s) accepted, "
                + discovery.rejected.size() + " rejected by security/IO, cache "
                + discovery.cacheHits + " hits / " + discovery.cacheMisses + " misses");
        for (String warning : discovery.warnings) {
            LOG.warn(warning);
        }
        for (Map.Entry<Path, String> e : discovery.rejected.entrySet()) {
            dropped.add(new ModDrop(null, e.getKey().toString(), PipelineStage.DISCOVER.name(), e.getValue()));
            LOG.warn("rejected jar: " + e.getKey() + " -> " + e.getValue());
        }

        // ---------------------------------------------------------- PARSE_METADATA
        timer.begin(PipelineStage.PARSE_METADATA.name());
        List<ModContainer> parsed = new ArrayList<>();
        for (ModDiscoverySystem.DiscoveredJar jar : discovery.accepted) {
            JarContents contents = jar.contents;
            if (!contents.readable()) {
                dropped.add(new ModDrop(null, jar.path.toString(), "PARSE_METADATA", contents.ioError));
                continue;
            }
            if (!contents.hasModJson || contents.metadataRaw == null) {
                String reason = contents.hasModJson
                        ? "invalid " + ModMetadataFormat.MOD_FILE + ": " + contents.parseProblems
                        : "missing " + ModMetadataFormat.MOD_FILE + " in jar root";
                dropped.add(new ModDrop(null, jar.path.toString(), "PARSE_METADATA", reason));
                continue;
            }
            try {
                ModMetadata meta = ModMetadataFormat.fromJson(contents.metadataRaw);
                ModContainer container = new ModContainer(meta, jar.path, effectiveConfigRoot, env);
                container.setState(LoadedState.METADATA_PARSED);
                parsed.add(container);
            } catch (RuntimeException e) {
                dropped.add(new ModDrop(null, jar.path.toString(), "PARSE_METADATA",
                        "metadata parse error: " + e.getMessage()));
            }
        }
        timer.end(parsed.size() + " parsed");
        stageLog.add("PARSE_METADATA: " + parsed.size() + " mod(s) parsed");

        // ------------------------------------------------------------- VALIDATE (part 1: conflicts)
        timer.begin(PipelineStage.VALIDATE.name());
        List<ModConflictDetection.ModPackageInfo> packageInfos = new ArrayList<>();
        for (ModContainer container : parsed) {
            packageInfos.add(new ModConflictDetection.ModPackageInfo(
                    container.metadata, contentsOf(discovery, container.path).packages, container.path));
        }
        ModConflictDetection.Scan scan = ModConflictDetection.detect(packageInfos);
        conflicts.addAll(scan.entries);
        for (Path loserPath : scan.dropPaths) {
            ModContainer loser = byPath(parsed, loserPath);
            if (loser != null && loser.isHealthy()) {
                String reason = conflictReasonFor(conflicts, loser.id);
                loser.drop(PipelineStage.VALIDATE.name(), reason);
                dropped.add(new ModDrop(loser.id, loserPath.toString(), "VALIDATE", reason));
            }
        }

        // ------------------------------------------------------------- VALIDATE (part 2: metadata)
        Map<String, String> idOwner = new LinkedHashMap<>();
        List<ModContainer> validated = new ArrayList<>();
        for (ModContainer container : parsed) {
            if (!container.isHealthy()) {
                continue;
            }
            ValidationResult vr = ModMetadataValidator.validate(container.metadata,
                    contentsOf(discovery, container.path), idOwner);
            for (String warning : vr.warnings) {
                container.warn(warning);
            }
            if (!vr.ok()) {
                container.drop(PipelineStage.VALIDATE.name(), vr.errorsText());
                dropped.add(new ModDrop(container.id, container.path.toString(), "VALIDATE", vr.errorsText()));
                continue;
            }
            idOwner.put(container.id, container.path.toString());
            container.setState(LoadedState.VALIDATED);
            validated.add(container);
        }
        timer.end(validated.size() + " valid, " + (parsed.size() - validated.size()) + " rejected");
        stageLog.add("VALIDATE: " + validated.size() + " valid, "
                + (parsed.size() - validated.size()) + " rejected (metadata/conflicts)");

        // ------------------------------------------------- VERSION + RUNTIME COMPATIBILITY
        timer.begin("COMPATIBILITY");
        VersionCompatibilityManager.CompatReport compat =
                VersionCompatibilityManager.check(metas(validated), gameVersion);
        List<ModContainer> compatible = new ArrayList<>();
        for (ModContainer container : validated) {
            if (compat.rejected(container.id)) {
                String reason = compat.reason(container.id);
                container.drop("COMPATIBILITY", reason);
                dropped.add(new ModDrop(container.id, container.path.toString(), "COMPATIBILITY", reason));
                continue;
            }
            RuntimeCompatibilityValidation.RuntimeCheck check =
                    RuntimeCompatibilityValidation.check(container.metadata);
            if (check.note != null) {
                container.warn(check.note);
            }
            if (!check.accepted) {
                container.drop("COMPATIBILITY", check.reason);
                dropped.add(new ModDrop(container.id, container.path.toString(), "COMPATIBILITY", check.reason));
                continue;
            }
            compatible.add(container);
        }
        stageLog.add("COMPATIBILITY: " + compat.summary() + ", runtime java check applied");

        // ------------------------------------------------------------ SIDE DETECTION
        SideDetection.SideReport side = SideDetection.filter(metas(compatible), env);
        List<ModContainer> sideKept = new ArrayList<>();
        for (ModContainer container : compatible) {
            boolean keep = true;
            for (String droppedEntry : side.dropped) {
                if (droppedEntry.startsWith(container.id + " ")) {
                    keep = false;
                    container.drop("SIDE_DETECTION", droppedEntry);
                    dropped.add(new ModDrop(container.id, container.path.toString(), "SIDE_DETECTION", droppedEntry));
                    break;
                }
            }
            if (keep) {
                sideKept.add(container);
            }
        }
        timer.end(side.summary());
        stageLog.add("SIDE_DETECTION: " + side.summary());

        // ---------------------------------------------------- RESOLVE_DEPENDENCIES
        timer.begin(PipelineStage.RESOLVE_DEPENDENCIES.name());
        DependencyResolver.ResolutionResult resolution = DependencyResolver.resolve(metas(sideKept));
        for (Map.Entry<String, String> e : resolution.drops.entrySet()) {
            ModContainer loser = byId(sideKept, e.getKey());
            if (loser != null && loser.isHealthy()) {
                loser.drop(PipelineStage.RESOLVE_DEPENDENCIES.name(), e.getValue());
                dropped.add(new ModDrop(e.getKey(), loser.path.toString(),
                        PipelineStage.RESOLVE_DEPENDENCIES.name(), e.getValue()));
            }
        }
        for (DependencyResolver.IncompatiblePair pair : resolution.incompatible) {
            conflicts.add(ConflictEntry.ConflictType.INCOMPATIBLE_DECLARED,
                    pair.declarerId + " declares incompatibility with installed '" + pair.otherId + "'",
                    pair.declarerId, pair.otherId);
        }
        for (String warning : resolution.warnings) {
            LOG.warn(warning);
        }
        List<ModContainer> resolved = new ArrayList<>();
        for (ModContainer container : sideKept) {
            if (container.isHealthy()) {
                container.setState(LoadedState.DEPENDENCIES_RESOLVED);
                resolved.add(container);
            }
        }
        timer.end(resolved.size() + " resolvable, " + resolution.missing.size() + " missing, "
                + resolution.cycles.size() + " cycle(s)");
        stageLog.add("RESOLVE_DEPENDENCIES: " + resolution.missing.size() + " missing dependency problem(s), "
                + resolution.mismatches.size() + " requirement mismatch(es), "
                + resolution.cycles.size() + " cycle(s)");

        // -------------------------------------------------------------------- SORT
        timer.begin(PipelineStage.SORT.name());
        List<ModContainer> sorted = new ArrayList<>();
        for (String id : resolution.sortedIds) {
            ModContainer container = byId(resolved, id);
            if (container != null) {
                container.setState(LoadedState.SORTED);
                sorted.add(container);
            }
        }
        timer.end("order: " + sorted);
        stageLog.add("SORT: topological order = " + ids(sorted));

        // ------------------------------------------------------------- LOAD_CLASSES
        timer.begin(PipelineStage.LOAD_CLASSES.name());
        NestedJarDependencySupport jij = new NestedJarDependencySupport(cacheDir.resolve("jij"));
        PackageOwnerRegistry packageOwner = new PackageOwnerRegistry();
        ClassLoader parentLoader = ModLoadingPipeline.class.getClassLoader();
        for (ModContainer container : sorted) {
            NestedJarDependencySupport.JijResult jijResult = jij.process(container.id, container.path);
            for (String conflict : jij.conflicts()) {
                conflicts.add(ConflictEntry.ConflictType.NESTED_JAR_VERSION, conflict, container.id);
            }
            List<URL> urls = new ArrayList<>();
            urls.add(toUrl(container.path));
            for (Path nested : jijResult.extracted) {
                urls.add(toUrl(nested));
            }
            ClassTransformationFramework transformations = ClassTransformationFramework.forMod(container.metadata);
            for (String note : transformations.notes()) {
                container.warn(note);
            }
            ModClassLoader loader = new ModClassLoader(container.id,
                    urls.toArray(new URL[0]), parentLoader, packageOwner, transformations);
            container.setClassLoader(loader);
            container.setTransformations(transformations);
            for (String pkg : contentsOf(discovery, container.path).packages) {
                packageOwner.claim(container.id, pkg);
            }
            for (String conflict : packageOwner.conflicts()) {
                conflicts.add(ConflictEntry.ConflictType.PACKAGE_OVERLAP, conflict, container.id);
            }
            container.setState(LoadedState.CLASSES_LOADED);
        }
        timer.end(sorted.size() + " classloader(s), " + jij.inventory());
        stageLog.add("LOAD_CLASSES: " + sorted.size() + " mod classloader(s), " + jij.inventory());

        // register all sorted mods so lookups work during entrypoint init
        for (ModContainer container : sorted) {
            registry.register(container);
        }

        // ----------------------------------------------- INSTANTIATE_ENTRYPOINTS
        timer.begin(PipelineStage.INSTANTIATE_ENTRYPOINTS.name());
        EntrypointSystem entrypoints = new EntrypointSystem(crash, env);
        for (ModContainer container : sorted) {
            if (!container.isHealthy()) {
                continue;
            }
            entrypoints.construct(container, EntrypointSystem.SIDE_MAIN);
            entrypoints.construct(container, EntrypointSystem.SIDE_CLIENT);
            entrypoints.construct(container, EntrypointSystem.SIDE_SERVER);
            if (container.isHealthy()) {
                container.setState(LoadedState.ENTRYPOINTS_INSTANTIATED);
            }
        }
        timer.end(constructedNote(sorted));
        stageLog.add("INSTANTIATE_ENTRYPOINTS: main/client/server entrypoints constructed per environment " + env);

        // ------------------------------------------------- WIRE THE PUBLIC MODDING API
        OnyxApi.install(eventBus, apiRegistry, commands, env,
                id -> {
                    ModContainer container = registry.get(id);
                    return container == null ? null : container.adapter();
                },
                id -> new net.onyx.loader.config.JsonModConfig(effectiveConfigRoot.resolve(id + ".json")));

        // ---------------------------------------------------------------- LIFECYCLE
        timer.begin(PipelineStage.LIFECYCLE.name());
        ModLifecycleManager lifecycle = new ModLifecycleManager(entrypoints, crash, sorted);
        ModInitializationManager initManager = new ModInitializationManager(lifecycle);
        boolean parallelInit = Boolean.parseBoolean(System.getProperty("onyx.init.parallel", "false"));
        ModInitializationManager.InitReport initReport = initManager.runStartup(sorted, parallelInit);
        timer.end(initReport.mode);
        stageLog.add("LIFECYCLE: init mode=" + initReport.mode + ", " + lifecycle.stateSummary());

        // -------------------------------------------------------------- DIAGNOSTICS
        DiagnosticsReport diagnostics = buildDiagnostics(modsDir, cacheDir, env, discovery, parsed,
                sorted, dropped, conflicts, timer, perf, eventBus, lifecycle, initReport, side, compat);
        diagnostics.write(cacheDir);

        LOG.info(stageLog.size() + " pipeline stage(s) completed; "
                + loadedCount(sorted) + " mod(s) loaded, " + dropped.size() + " dropped");
        LOG.info(crash.summary());

        return new PipelineResult(sorted, dropped, conflicts, stageLog, timer, registry,
                eventBus, commands, apiRegistry, diagnostics, lifecycle, discovery, initReport, side, compat);
    }

    // ------------------------------------------------------------------ helpers

    private static JarContents contentsOf(ModDiscoverySystem.DiscoveryResult discovery, Path path) {
        for (ModDiscoverySystem.DiscoveredJar jar : discovery.accepted) {
            if (jar.path.equals(path)) {
                return jar.contents;
            }
        }
        return new JarContents(path, -1, -1, "", false, null, new ArrayList<>(),
                java.util.Collections.emptySet(), java.util.Collections.emptySet(), new ArrayList<>(), "not tracked");
    }

    private static ModContainer byId(List<ModContainer> containers, String id) {
        if (id == null) {
            return null;
        }
        for (ModContainer container : containers) {
            if (id.equals(container.id)) {
                return container;
            }
        }
        return null;
    }

    private static ModContainer byPath(List<ModContainer> containers, Path path) {
        for (ModContainer container : containers) {
            if (container.path.equals(path)) {
                return container;
            }
        }
        return null;
    }

    private static String conflictReasonFor(ConflictReport conflicts, String modId) {
        for (String line : conflicts.formatted()) {
            if (line.contains("'" + modId + "'")) {
                return line;
            }
        }
        return "conflict detected";
    }

    private static List<ModMetadata> metas(List<ModContainer> containers) {
        List<ModMetadata> metas = new ArrayList<>();
        for (ModContainer container : containers) {
            metas.add(container.metadata);
        }
        return metas;
    }

    private static List<String> ids(List<ModContainer> containers) {
        List<String> ids = new ArrayList<>();
        for (ModContainer container : containers) {
            ids.add(container.id);
        }
        return ids;
    }

    private static int loadedCount(List<ModContainer> containers) {
        int n = 0;
        for (ModContainer container : containers) {
            if (container.state().isStartedOrBeyond()) {
                n++;
            }
        }
        return n;
    }

    private static String constructedNote(List<ModContainer> sorted) {
        int total = 0;
        for (ModContainer container : sorted) {
            total += container.mainEntrypoints.size() + container.clientEntrypoints.size()
                    + container.serverEntrypoints.size();
        }
        return total + " entrypoint object(s)";
    }

    private static URL toUrl(Path path) {
        try {
            return path.toUri().toURL();
        } catch (MalformedURLException e) {
            throw new IllegalStateException("bad mod path: " + path, e);
        }
    }

    private static DiagnosticsReport buildDiagnostics(Path modsDir, Path cacheDir, ModEnvironment env,
                                                      ModDiscoverySystem.DiscoveryResult discovery,
                                                      List<ModContainer> parsed, List<ModContainer> sorted,
                                                      List<ModDrop> dropped, ConflictReport conflicts,
                                                      StageTimer timer, ModLoadingPerformanceOptimizer perf,
                                                      OnyxEventBus eventBus, ModLifecycleManager lifecycle,
                                                      ModInitializationManager.InitReport initReport,
                                                      SideDetection.SideReport side,
                                                      VersionCompatibilityManager.CompatReport compat) {
        DiagnosticsReport report = new DiagnosticsReport();
        report.setEnvironment(env.name(), modsDir.toString(),
                RuntimeCompatibilityValidation.runtimeDescription());
        report.setCounts(discovery.accepted.size(), parsed.size(), sorted.size(),
                loadedCount(sorted), failedCount(sorted), dropped.size());

        List<String> loadedIds = new ArrayList<>();
        Map<String, String> failedWithReason = new LinkedHashMap<>();
        for (ModContainer container : sorted) {
            if (container.state().isStartedOrBeyond()) {
                loadedIds.add(container.id + " " + container.metadata.version);
            } else if (container.state() == LoadedState.FAILED && !container.errors.isEmpty()) {
                failedWithReason.put(container.id, container.errors.get(container.errors.size() - 1));
            }
        }
        report.setLoaded(loadedIds);
        report.setFailed(failedWithReason);

        List<Map<String, String>> droppedList = new ArrayList<>();
        for (ModDrop drop : dropped) {
            Map<String, String> entry = new LinkedHashMap<>();
            entry.put("mod", drop.modId);
            entry.put("path", drop.path);
            entry.put("stage", drop.stage);
            entry.put("reason", drop.reason);
            droppedList.add(entry);
        }
        report.setDropped(droppedList);
        report.setConflicts(conflicts);

        List<Map<String, Object>> timings = new ArrayList<>();
        for (StageTimer.Entry e : timer.entries()) {
            timings.add(DiagnosticsReport.timing(e.stage, e.millis, e.note));
        }
        report.setStageTimings(timings);
        report.setExtra("performance", perf.report());
        report.setExtra("eventBus", eventBus.statsReport());
        report.setExtra("lifecycleStates", lifecycle.stateSummary());
        report.setExtra("init", initReport.mode + ", levels=" + initReport.levels);
        report.setExtra("sideDetection", side.summary());
        report.setExtra("compatibility", compat.summary());
        report.setExtra("cacheFile", cacheDir.resolve("mods-cache.json").toString());
        report.setExtra("mappingsStatus", "MappingResolutionSystem ready; full game mapping integration is a later phase");
        return report;
    }

    private static int failedCount(List<ModContainer> containers) {
        int n = 0;
        for (ModContainer container : containers) {
            if (container.state() == LoadedState.FAILED) {
                n++;
            }
        }
        return n;
    }
}
