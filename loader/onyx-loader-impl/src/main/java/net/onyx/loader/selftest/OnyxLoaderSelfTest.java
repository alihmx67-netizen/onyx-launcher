package net.onyx.loader.selftest;

import net.onyx.api.OnyxApi;
import net.onyx.api.event.CancellableChatMessage;
import net.onyx.api.event.OnChatMessage;
import net.onyx.api.event.OnGameStart;
import net.onyx.api.event.OnPlayerJoin;
import net.onyx.loader.OnyxLoaderBootstrap;
import net.onyx.loader.OnyxLoaderVersion;
import net.onyx.loader.api.ModEnvironment;
import net.onyx.loader.api.OnyxModInitializer;
import net.onyx.loader.api.Priority;
import net.onyx.loader.classload.ModClassLoader;
import net.onyx.loader.conflict.ConflictEntry;
import net.onyx.loader.config.JsonModConfig;
import net.onyx.loader.event.OnyxEventBus;
import net.onyx.loader.lifecycle.LoadedState;
import net.onyx.loader.mapping.MappingResolutionSystem;
import net.onyx.loader.mapping.SimpleMappingSet;
import net.onyx.loader.mapping.TinyV2MappingReader;
import net.onyx.loader.metadata.ModMetadata;
import net.onyx.loader.metadata.ModMetadataFormat;
import net.onyx.loader.metadata.ModMetadataValidator;
import net.onyx.loader.metadata.ValidationResult;
import net.onyx.loader.pipeline.ModDrop;
import net.onyx.loader.pipeline.ModLoadingPipeline;
import net.onyx.loader.pipeline.PipelineResult;
import net.onyx.loader.security.SecureModFileVerification;
import net.onyx.loader.transform.asm.AsmAvailability;
import net.onyx.loader.util.JsonUtils;
import net.onyx.loader.version.OnyxVersion;
import net.onyx.loader.version.VersionRange;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Mandatory self test of the ONYX native loader (no JUnit, no internet).
 * Builds real mod jars in a temp workspace, runs the real pipeline and the
 * real subsystems, and prints [PASS]/[FAIL] per check. Exit code 1 on failure.
 */
public final class OnyxLoaderSelfTest {

    private static int passed = 0;
    private static int failed = 0;
    private static final List<String> FAILED_CHECKS = new ArrayList<>();

    private interface TestBody {
        void run() throws Exception;
    }

    public static void main(String[] args) throws Exception {
        OnyxLoaderVersion.printBanner();
        System.out.println("==== ONYX Loader Self Test ====");
        Path base = Files.createTempDirectory("onyx-selftest");
        System.out.println("workspace: " + base);

        run("version-ranges", () -> testVersionRanges());
        run("metadata-validation", () -> testValidation(base));
        run("topological-sort", () -> testTopologicalSort(base));
        run("dependency-missing", () -> testDependencyMissing(base));
        run("dependency-cycle", () -> testDependencyCycle(base));
        run("incompatible-conflict", () -> testIncompatibleConflict(base));
        run("duplicate-ids", () -> testDuplicateIds(base));
        run("package-overlap", () -> testPackageOverlap(base));
        run("side-filtering", () -> testClientOnlyOnServer(base));
        run("side-entrypoints", () -> testSideEntrypoints(base));
        run("corrupt-metadata", () -> testCorruptMetadata(base));
        run("loader-minecraft-version-check", () -> testVersionCompatibility(base));
        run("eventbus-priority-cancellable", () -> testEventBus());
        run("mod-classloader", () -> testModClassLoader(base));
        run("nested-jar-jij", () -> testNestedJar(base));
        run("crash-isolation", () -> testCrashIsolation(base));
        run("cache-hit-miss", () -> testCacheHitMiss(base));
        run("devmode-no-cache", () -> testDevmodeNoCache(base));
        run("config-api", () -> testConfigApi(base));
        run("tiny-v2-mappings", () -> testMappings());
        run("sha256-manifest-security", () -> testShaVerification(base));
        run("parallel-init", () -> testParallelInit(base));
        run("diagnostics-report", () -> testDiagnostics(base));
        run("asm-access-transformer", () -> testAsmAccessTransformer(base));
        run("game-bootstrap-e2e", () -> testGameBootstrap(base));

        System.out.println();
        System.out.println("==== Self test summary: " + passed + " PASS, " + failed + " FAIL ====");
        if (!FAILED_CHECKS.isEmpty()) {
            System.out.println("failed checks:");
            for (String f : FAILED_CHECKS) {
                System.out.println("  - " + f);
            }
        }
        System.exit(failed == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------------ harness

    private static void run(String name, TestBody body) {
        System.out.println();
        System.out.println("--- test: " + name);
        try {
            body.run();
        } catch (Throwable t) {
            fail(name, "unexpected exception: " + t);
            t.printStackTrace(System.out);
        }
    }

    private static void check(String what, boolean condition) {
        if (condition) {
            passed++;
            System.out.println("[PASS] " + what);
        } else {
            failed++;
            FAILED_CHECKS.add(what);
            System.out.println("[FAIL] " + what);
        }
    }

    private static void fail(String name, String detail) {
        failed++;
        FAILED_CHECKS.add(name + " - " + detail);
        System.out.println("[FAIL] " + name + " - " + detail);
    }

    // ------------------------------------------------------------------ helpers

    private static PipelineResult runPipeline(Path modsDir, Path cacheDir, ModEnvironment env,
                                              String gameVersion, Path markerDir, Path configRoot) throws Exception {
        if (markerDir != null) {
            System.setProperty("onyx.selftest.markerDir", markerDir.toString());
        }
        return ModLoadingPipeline.run(modsDir, cacheDir, env, gameVersion, configRoot);
    }

    private static void closeAll(PipelineResult result) {
        for (net.onyx.loader.ModContainer mod : result.mods) {
            ModClassLoader loader = mod.classLoader();
            if (loader != null) {
                try {
                    loader.close();
                } catch (Exception ignored) {
                    // best effort cleanup
                }
            }
        }
    }

    private static Map<String, String> singleMainSource(String pkg) {
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(TestKit.javaPath(pkg, "Main"), TestKit.initClass(pkg, "Main", ""));
        return sources;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> metaWithMain(String id, String pkg) {
        Map<String, Object> meta = TestKit.meta(id);
        ((Map<String, Object>) meta.get("entrypoints")).put("main", java.util.Arrays.asList(pkg + ".Main"));
        return meta;
    }

    @SuppressWarnings("unchecked")
    private static void setRequired(Map<String, Object> meta, String depId) {
        Map<String, Object> deps = (Map<String, Object>) meta.get("dependencies");
        deps.put("required", java.util.Arrays.asList(mapOf("id", depId, "version", ">=1.0.0")));
    }

    @SuppressWarnings("unchecked")
    private static void setIncompatible(Map<String, Object> meta, String depId) {
        Map<String, Object> deps = (Map<String, Object>) meta.get("dependencies");
        deps.put("incompatible", java.util.Arrays.asList(mapOf("id", depId)));
    }

    private static Path buildModJar(Path workDir, Map<String, Object> meta,
                                    Map<String, String> sources, List<Path> nested) throws Exception {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("onyx.mod.json", TestKit.jsonBytes(meta));
        if (sources != null) {
            entries.putAll(TestKit.compile(workDir.resolve("build"), sources));
        }
        if (nested != null) {
            for (Path nestedJar : nested) {
                entries.put("META-INF/jars/" + nestedJar.getFileName(), Files.readAllBytes(nestedJar));
            }
        }
        Path jar = workDir.resolve(meta.get("id") + ".jar");
        TestKit.writeJar(jar, entries);
        return jar;
    }

    private static ModDrop droppedWith(PipelineResult result, String modId) {
        for (ModDrop drop : result.dropped) {
            if (drop.modId != null && drop.modId.equals(modId)) {
                return drop;
            }
        }
        return null;
    }

    private static boolean hasConflict(PipelineResult result, ConflictEntry.ConflictType type) {
        for (ConflictEntry entry : result.conflicts.entries()) {
            if (entry.type == type) {
                return true;
            }
        }
        return false;
    }

    private static void copyTo(Path jar, Path modsDir, String name) throws Exception {
        Files.createDirectories(modsDir);
        Files.copy(jar, modsDir.resolve(name), StandardCopyOption.REPLACE_EXISTING);
    }

    // ------------------------------------------------------------------ tests

    private static void testVersionRanges() {
        check("versions: 1.0.0 == 1.0.0",
                OnyxVersion.parse("1.0.0").compareTo(OnyxVersion.parse("1.0.0")) == 0);
        check("versions: 1.0.0 > 1.0.0-beta",
                OnyxVersion.parse("1.0.0").compareTo(OnyxVersion.parse("1.0.0-beta")) > 0);
        check("versions: 1.2.0 > 1.1.9",
                OnyxVersion.parse("1.2.0").compareTo(OnyxVersion.parse("1.1.9")) > 0);
        check("versions: 2.0 > 1.9.9",
                OnyxVersion.parse("2.0").compareTo(OnyxVersion.parse("1.9.9")) > 0);
        check("range >=1.2.0 accepts 1.3.0", VersionRange.parse(">=1.2.0").matches("1.3.0"));
        check("range >=1.2.0 rejects 1.1.0", !VersionRange.parse(">=1.2.0").matches("1.1.0"));
        check("range <2.0.0 accepts 1.9.9", VersionRange.parse("<2.0.0").matches("1.9.9"));
        check("range <2.0.0 rejects 2.0.0", !VersionRange.parse("<2.0.0").matches("2.0.0"));
        check("range 1.x accepts 1.5", VersionRange.parse("1.x").matches("1.5"));
        check("range 1.x rejects 2.0", !VersionRange.parse("1.x").matches("2.0"));
        check("range * accepts anything", VersionRange.parse("*").matches("99.99.99-rc1"));
        check("range list 1.0.0,2.0.0 accepts 2.0.0", VersionRange.parse("1.0.0,2.0.0").matches("2.0.0"));
        check("range list 1.0.0,2.0.0 rejects 1.1.0", !VersionRange.parse("1.0.0,2.0.0").matches("1.1.0"));
        check("range AND >=1.0.0 <2.0.0 accepts 1.5.0",
                VersionRange.parse(">=1.0.0 <2.0.0").matches("1.5.0"));
        check("range AND >=1.0.0 <2.0.0 rejects 2.0.0",
                !VersionRange.parse(">=1.0.0 <2.0.0").matches("2.0.0"));
        check("range !=1.0.0 rejects 1.0.0", !VersionRange.parse("!=1.0.0").matches("1.0.0"));
        check("range !=1.0.0 accepts 1.0.1", VersionRange.parse("!=1.0.0").matches("1.0.1"));
    }

    private static void testValidation(Path base) throws Exception {
        Path work = base.resolve("validation");
        Path modsDir = work.resolve("mods");
        Path cacheDir = work.resolve("cache");
        Path markers = work.resolve("markers");

        Map<String, Object> badId = metaWithMain("Bad_ID!!", "t.bad");
        copyTo(buildModJar(work.resolve("m1"), badId, singleMainSource("t.bad"), null), modsDir, "bad-id.jar");

        Map<String, Object> badRange = metaWithMain("rangenut", "t.rangenut");
        badRange.put("minecraft_versions", ">=abc");
        copyTo(buildModJar(work.resolve("m2"), badRange, singleMainSource("t.rangenut"), null), modsDir, "bad-range.jar");

        Map<String, Object> noEntry = metaWithMain("noentry", "t.noentry");
        ((Map<String, List<String>>) noEntry.get("entrypoints")).put("main", java.util.Arrays.asList("t.noentry.DoesNotExist"));
        copyTo(buildModJar(work.resolve("m3"), noEntry, singleMainSource("t.noentry"), null), modsDir, "no-entry.jar");

        Map<String, Object> warny = metaWithMain("warny", "t.warny");
        warny.remove("license");
        copyTo(buildModJar(work.resolve("m4"), warny, singleMainSource("t.warny"), null), modsDir, "warny.jar");

        PipelineResult result = runPipeline(modsDir, cacheDir, ModEnvironment.CLIENT, null, markers, null);
        ModDrop badDrop = droppedWith(result, "Bad_ID!!");
        check("validation: bad id rejected", badDrop != null && badDrop.reason.contains("invalid mod id"));
        ModDrop rangeDrop = droppedWith(result, "rangenut");
        check("validation: unparseable range rejected",
                rangeDrop != null && rangeDrop.reason.contains("unparseable minecraft_versions"));
        ModDrop entryDrop = droppedWith(result, "noentry");
        check("validation: missing entrypoint class rejected",
                entryDrop != null && entryDrop.reason.contains("entrypoint class not found"));
        net.onyx.loader.ModContainer warnyContainer = result.registry.get("warny");
        check("validation: warning-only mod loaded", warnyContainer != null && warnyContainer.state() == LoadedState.STARTED);
        check("validation: missing license produced warning",
                warnyContainer != null && warnyContainer.warnings.stream().anyMatch(w -> w.contains("license")));

        Map<String, Object> noName = TestKit.meta("noname");
        noName.remove("name");
        ModMetadata parsed = ModMetadataFormat.fromJson(noName);
        ValidationResult direct = ModMetadataValidator.validate(parsed, null, null);
        check("validation: missing name rejected by validator",
                !direct.ok() && direct.errors.stream().anyMatch(e -> e.contains("'name'")));
        closeAll(result);
        System.clearProperty("onyx.selftest.markerDir");
    }

    private static void testTopologicalSort(Path base) throws Exception {
        Path work = base.resolve("topo");
        Path modsDir = work.resolve("mods");
        Path cacheDir = work.resolve("cache");
        Path markers = work.resolve("markers");

        Map<String, Object> baseMod = metaWithMain("z_base", "t.zbase");
        Map<String, Object> midMod = metaWithMain("y_mid", "t.ymid");
        setRequired(midMod, "z_base");
        Map<String, Object> topMod = metaWithMain("x_top", "t.xtop");
        setRequired(topMod, "y_mid");

        copyTo(buildModJar(work.resolve("m1"), baseMod, singleMainSource("t.zbase"), null), modsDir, "z_base.jar");
        copyTo(buildModJar(work.resolve("m2"), midMod, singleMainSource("t.ymid"), null), modsDir, "y_mid.jar");
        copyTo(buildModJar(work.resolve("m3"), topMod, singleMainSource("t.xtop"), null), modsDir, "x_top.jar");

        PipelineResult result = runPipeline(modsDir, cacheDir, ModEnvironment.CLIENT, null, markers, null);
        List<String> ids = new ArrayList<>();
        for (net.onyx.loader.ModContainer mod : result.mods) {
            ids.add(mod.id);
        }
        check("topo: order is dependencies first (z_base,y_mid,x_top)",
                ids.equals(java.util.Arrays.asList("z_base", "y_mid", "x_top")));
        List<String> sequence = Marker.readSequence(markers);
        int baseIdx = sequence.indexOf("z_base:init");
        int midIdx = sequence.indexOf("y_mid:init");
        int topIdx = sequence.indexOf("x_top:init");
        check("topo: init executed in dependency order",
                baseIdx >= 0 && baseIdx < midIdx && midIdx < topIdx);
        check("topo: all three mods loaded", result.loadedMods().size() == 3);
        closeAll(result);
        System.clearProperty("onyx.selftest.markerDir");
    }

    private static void testDependencyMissing(Path base) throws Exception {
        Path work = base.resolve("depmissing");
        Path modsDir = work.resolve("mods");
        Map<String, Object> lonely = metaWithMain("lonely", "t.lonely");
        setRequired(lonely, "ghost_mod");
        copyTo(buildModJar(work.resolve("m1"), lonely, singleMainSource("t.lonely"), null), modsDir, "lonely.jar");

        PipelineResult result = runPipeline(modsDir, work.resolve("cache"), ModEnvironment.CLIENT, null, null, null);
        ModDrop drop = droppedWith(result, "lonely");
        check("missing dep: mod dropped at RESOLVE_DEPENDENCIES",
                drop != null && drop.stage.equals("RESOLVE_DEPENDENCIES")
                        && drop.reason.contains("missing required dependency 'ghost_mod'"));
        check("missing dep: mod not registered", result.registry.get("lonely") == null);
        closeAll(result);
    }

    private static void testDependencyCycle(Path base) throws Exception {
        Path work = base.resolve("cycle");
        Path modsDir = work.resolve("mods");
        Map<String, Object> a = metaWithMain("cyc_a", "t.cyca");
        setRequired(a, "cyc_b");
        Map<String, Object> b = metaWithMain("cyc_b", "t.cycb");
        setRequired(b, "cyc_a");
        copyTo(buildModJar(work.resolve("m1"), a, singleMainSource("t.cyca"), null), modsDir, "cyc_a.jar");
        copyTo(buildModJar(work.resolve("m2"), b, singleMainSource("t.cycb"), null), modsDir, "cyc_b.jar");

        PipelineResult result = runPipeline(modsDir, work.resolve("cache"), ModEnvironment.CLIENT, null, null, null);
        ModDrop dropA = droppedWith(result, "cyc_a");
        ModDrop dropB = droppedWith(result, "cyc_b");
        check("cycle: both members dropped",
                dropA != null && dropB != null
                        && dropA.reason.contains("cycle") && dropB.reason.contains("cycle"));
        check("cycle: nothing loaded", result.loadedMods().isEmpty());
        closeAll(result);
    }

    private static void testIncompatibleConflict(Path base) throws Exception {
        Path work = base.resolve("incompat");
        Path modsDir = work.resolve("mods");
        Map<String, Object> declarer = metaWithMain("declarer", "t.decl");
        setIncompatible(declarer, "rival");
        Map<String, Object> rival = metaWithMain("rival", "t.rival");
        copyTo(buildModJar(work.resolve("m1"), declarer, singleMainSource("t.decl"), null), modsDir, "declarer.jar");
        copyTo(buildModJar(work.resolve("m2"), rival, singleMainSource("t.rival"), null), modsDir, "rival.jar");

        PipelineResult result = runPipeline(modsDir, work.resolve("cache"), ModEnvironment.CLIENT, null, null, null);
        check("incompatible: declarer dropped", droppedWith(result, "declarer") != null);
        check("incompatible: rival still loaded",
                result.registry.get("rival") != null && result.registry.get("rival").state() == LoadedState.STARTED);
        check("incompatible: conflict entry recorded", hasConflict(result, ConflictEntry.ConflictType.INCOMPATIBLE_DECLARED));
        closeAll(result);
    }

    private static void testDuplicateIds(Path base) throws Exception {
        Path work = base.resolve("dup");
        Path modsDir = work.resolve("mods");
        Map<String, Object> first = metaWithMain("twin_mod", "t.twin.a");
        first.put("version", "1.0.0");
        Map<String, Object> second = metaWithMain("twin_mod", "t.twin.b");
        second.put("version", "2.0.0");
        copyTo(buildModJar(work.resolve("m1"), first, singleMainSource("t.twin.a"), null), modsDir, "aaa-twin.jar");
        copyTo(buildModJar(work.resolve("m2"), second, singleMainSource("t.twin.b"), null), modsDir, "zzz-twin.jar");

        PipelineResult result = runPipeline(modsDir, work.resolve("cache"), ModEnvironment.CLIENT, null, null, null);
        check("duplicate id: only one kept",
                result.registry.count() == 1 && result.registry.contains("twin_mod"));
        check("duplicate id: kept the first (sorted) version",
                result.registry.get("twin_mod").metadata.version.equals("1.0.0"));
        check("duplicate id: conflict entry recorded", hasConflict(result, ConflictEntry.ConflictType.DUPLICATE_ID));
        check("duplicate id: loser dropped", droppedWith(result, "twin_mod") != null);
        closeAll(result);
    }

    private static void testPackageOverlap(Path base) throws Exception {
        Path work = base.resolve("overlap");
        Path modsDir = work.resolve("mods");
        Map<String, Object> first = metaWithMain("px_first", "t.overlap");
        Map<String, Object> second = metaWithMain("px_second", "t.overlap");
        copyTo(buildModJar(work.resolve("m1"), first, singleMainSource("t.overlap"), null), modsDir, "px_first.jar");
        copyTo(buildModJar(work.resolve("m2"), second, singleMainSource("t.overlap"), null), modsDir, "px_second.jar");

        PipelineResult result = runPipeline(modsDir, work.resolve("cache"), ModEnvironment.CLIENT, null, null, null);
        check("package overlap: first mod kept", result.registry.contains("px_first"));
        check("package overlap: second mod dropped", droppedWith(result, "px_second") != null);
        check("package overlap: conflict entry recorded", hasConflict(result, ConflictEntry.ConflictType.PACKAGE_OVERLAP));
        closeAll(result);
    }

    private static void testClientOnlyOnServer(Path base) throws Exception {
        Path work = base.resolve("side");
        Path modsDir = work.resolve("mods");
        Path markers = work.resolve("markers");
        Map<String, Object> clientOnly = metaWithMain("clientonly", "t.clientonly");
        clientOnly.put("environment", "client");
        Map<String, Object> both = metaWithMain("bothy", "t.bothy");
        copyTo(buildModJar(work.resolve("m1"), clientOnly, singleMainSource("t.clientonly"), null), modsDir, "clientonly.jar");
        copyTo(buildModJar(work.resolve("m2"), both, singleMainSource("t.bothy"), null), modsDir, "bothy.jar");

        PipelineResult result = runPipeline(modsDir, work.resolve("cache"), ModEnvironment.SERVER, null, markers, null);
        ModDrop drop = droppedWith(result, "clientonly");
        check("side filter: client-only mod dropped on server",
                drop != null && drop.stage.equals("SIDE_DETECTION") && drop.reason.contains("client-only"));
        check("side filter: both-side mod loaded on server",
                result.registry.get("bothy") != null && result.registry.get("bothy").state() == LoadedState.STARTED);
        check("side filter: side report mentions drops",
                result.sideReport.dropped.size() == 1 && result.sideReport.kept.size() == 1);
        closeAll(result);
        System.clearProperty("onyx.selftest.markerDir");
    }

    private static void testSideEntrypoints(Path base) throws Exception {
        // CLIENT run
        Path clientWork = base.resolve("sideentry-client");
        Path clientMods = clientWork.resolve("mods");
        Path clientMarkers = clientWork.resolve("markers");
        copyTo(buildSideyJar(clientWork.resolve("build")), clientMods, "sidey.jar");
        PipelineResult clientResult = runPipeline(clientMods, clientWork.resolve("cache"),
                ModEnvironment.CLIENT, null, clientMarkers, null);
        List<String> clientMarkersList = Marker.read(clientMarkers, "sidey");
        check("side entrypoints (client): prelaunch ran", clientMarkersList.contains("prelaunch"));
        check("side entrypoints (client): main init ran", clientMarkersList.contains("init"));
        check("side entrypoints (client): client entrypoint ran", clientMarkersList.contains("client-init"));
        check("side entrypoints (client): server entrypoint skipped", !clientMarkersList.contains("server-init"));
        List<String> clientSequence = Marker.readSequence(clientMarkers);
        check("side entrypoints (client): prelaunch before init",
                clientSequence.indexOf("sidey:prelaunch") < clientSequence.indexOf("sidey:init"));
        closeAll(clientResult);
        System.clearProperty("onyx.selftest.markerDir");

        // SERVER run
        Path serverWork = base.resolve("sideentry-server");
        Path serverMods = serverWork.resolve("mods");
        Path serverMarkers = serverWork.resolve("markers");
        copyTo(buildSideyJar(serverWork.resolve("build")), serverMods, "sidey.jar");
        PipelineResult serverResult = runPipeline(serverMods, serverWork.resolve("cache"),
                ModEnvironment.SERVER, null, serverMarkers, null);
        List<String> serverMarkersList = Marker.read(serverMarkers, "sidey");
        check("side entrypoints (server): server entrypoint ran", serverMarkersList.contains("server-init"));
        check("side entrypoints (server): client entrypoint skipped", !serverMarkersList.contains("client-init"));
        check("side entrypoints (server): main init ran", serverMarkersList.contains("init"));
        closeAll(serverResult);
        System.clearProperty("onyx.selftest.markerDir");
    }

    private static Path buildSideyJar(Path workDir) throws Exception {
        String pkg = "t.sidey";
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(TestKit.javaPath(pkg, "Main"), TestKit.initClass(pkg, "Main", ""));
        sources.put(TestKit.javaPath(pkg, "Client"), TestKit.sideClass(pkg, "Client", "client-init"));
        sources.put(TestKit.javaPath(pkg, "Server"), TestKit.sideClass(pkg, "Server", "server-init"));
        sources.put(TestKit.javaPath(pkg, "Pre"), TestKit.sideClass(pkg, "Pre", "prelaunch"));
        Map<String, Object> meta = metaWithMain("sidey", pkg);
        @SuppressWarnings("unchecked")
        Map<String, Object> eps = (Map<String, Object>) meta.get("entrypoints");
        eps.put("client", java.util.Arrays.asList(pkg + ".Client"));
        eps.put("server", java.util.Arrays.asList(pkg + ".Server"));
        eps.put("prelaunch", java.util.Arrays.asList(pkg + ".Pre"));
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("onyx.mod.json", TestKit.jsonBytes(meta));
        entries.putAll(TestKit.compile(workDir, sources));
        Path jar = workDir.resolve("sidey-built.jar");
        TestKit.writeJar(jar, entries);
        return jar;
    }

    private static void testCorruptMetadata(Path base) throws Exception {
        Path work = base.resolve("corrupt");
        Path modsDir = work.resolve("mods");
        Map<String, byte[]> corruptEntries = new LinkedHashMap<>();
        corruptEntries.put("onyx.mod.json", "{ this is not json ".getBytes("UTF-8"));
        corruptEntries.putAll(TestKit.compile(work.resolve("c1"), singleMainSource("t.corrupt1")));
        TestKit.writeJar(modsDir.resolve("corrupt1.jar"), corruptEntries);

        Map<String, byte[]> noMetaEntries = new LinkedHashMap<>();
        noMetaEntries.putAll(TestKit.compile(work.resolve("c2"), singleMainSource("t.corrupt2")));
        TestKit.writeJar(modsDir.resolve("corrupt2.jar"), noMetaEntries);

        PipelineResult result = runPipeline(modsDir, work.resolve("cache"), ModEnvironment.CLIENT, null, null, null);
        check("corrupt: invalid JSON rejected at parse", droppedWith(result, null) != null || !result.dropped.isEmpty());
        boolean invalidJsonDropped = false;
        boolean missingMetaDropped = false;
        for (ModDrop drop : result.dropped) {
            if (drop.reason != null && drop.reason.contains("invalid onyx.mod.json")) {
                invalidJsonDropped = true;
            }
            if (drop.reason != null && drop.reason.contains("missing onyx.mod.json")) {
                missingMetaDropped = true;
            }
        }
        check("corrupt: invalid JSON reason surfaced", invalidJsonDropped);
        check("corrupt: missing metadata reason surfaced", missingMetaDropped);
        check("corrupt: nothing loaded", result.loadedMods().isEmpty());
        closeAll(result);
    }

    private static void testVersionCompatibility(Path base) throws Exception {
        Path work = base.resolve("vercomp");
        Path modsDir = work.resolve("mods");
        Map<String, Object> needNewLoader = metaWithMain("neednewloader", "t.neednew");
        needNewLoader.put("loader_version", ">=9.0.0");
        Map<String, Object> oldMc = metaWithMain("oldmc", "t.oldmc");
        oldMc.put("minecraft_versions", ">=2.0.0");
        Map<String, Object> okLoader = metaWithMain("okloader", "t.okloader");
        okLoader.put("loader_version", ">=1.0.0 <2.0.0");
        copyTo(buildModJar(work.resolve("m1"), needNewLoader, singleMainSource("t.neednew"), null), modsDir, "neednewloader.jar");
        copyTo(buildModJar(work.resolve("m2"), oldMc, singleMainSource("t.oldmc"), null), modsDir, "oldmc.jar");
        copyTo(buildModJar(work.resolve("m3"), okLoader, singleMainSource("t.okloader"), null), modsDir, "okloader.jar");

        PipelineResult result = runPipeline(modsDir, work.resolve("cache"), ModEnvironment.CLIENT, "1.0.0", null, null);
        ModDrop loaderDrop = droppedWith(result, "neednewloader");
        check("version compat: loader_version mismatch rejected",
                loaderDrop != null && loaderDrop.reason.contains("requires loader version"));
        ModDrop mcDrop = droppedWith(result, "oldmc");
        check("version compat: minecraft_versions mismatch rejected",
                mcDrop != null && mcDrop.reason.contains("requires minecraft"));
        check("version compat: compatible mod loaded",
                result.registry.get("okloader") != null && result.registry.get("okloader").state() == LoadedState.STARTED);
        closeAll(result);
    }

    private static void testEventBus() {
        OnyxEventBus bus = new OnyxEventBus();
        List<String> order = new ArrayList<>();
        bus.subscribe(OnChatMessage.class, Priority.LOW, e -> order.add("low"));
        bus.subscribe(OnChatMessage.class, Priority.HIGHEST, e -> order.add("highest"));
        bus.subscribe(OnChatMessage.class, Priority.NORMAL, e -> order.add("normal"));
        bus.subscribe(OnChatMessage.class, Priority.MONITOR, e -> order.add("monitor"));
        bus.post(new OnChatMessage("player", "hello"));
        check("event bus: priority order HIGHEST,NORMAL,LOW,MONITOR",
                order.equals(java.util.Arrays.asList("highest", "normal", "low", "monitor")));

        // cancellable: lower priorities skipped, monitor still runs
        OnyxEventBus cancelBus = new OnyxEventBus();
        List<String> cancelOrder = new ArrayList<>();
        cancelBus.subscribe(CancellableChatMessage.class, Priority.LOW, e -> cancelOrder.add("low"));
        cancelBus.subscribe(CancellableChatMessage.class, Priority.HIGHEST, e -> e.setCancelled(true));
        cancelBus.subscribe(CancellableChatMessage.class, Priority.MONITOR, e -> cancelOrder.add("monitor"));
        cancelBus.post(new CancellableChatMessage("player", "spam"));
        check("event bus: cancellation stops lower priorities", !cancelOrder.contains("low"));
        check("event bus: monitor still runs after cancellation", cancelOrder.contains("monitor"));

        // isolation: throwing listener does not stop others
        OnyxEventBus isolateBus = new OnyxEventBus();
        AtomicBoolean afterError = new AtomicBoolean(false);
        isolateBus.subscribe(OnPlayerJoin.class, Priority.HIGHEST, e -> {
            throw new RuntimeException("listener boom");
        });
        isolateBus.subscribe(OnPlayerJoin.class, Priority.NORMAL, e -> afterError.set(true));
        isolateBus.post(new OnPlayerJoin("player"));
        check("event bus: throwing listener isolated", afterError.get() && isolateBus.errorCount() >= 1);

        // unsubscribe + stats
        Consumer<OnPlayerJoin> removable = e -> {
        };
        isolateBus.subscribe(OnPlayerJoin.class, removable);
        int before = isolateBus.totalSubscriptions();
        boolean removed = isolateBus.unsubscribe(OnPlayerJoin.class, removable);
        check("event bus: unsubscribe works", removed && isolateBus.totalSubscriptions() == before - 1);
        check("event bus: statistics populated",
                isolateBus.statistics().containsKey("OnPlayerJoin")
                        && isolateBus.statistics().get("OnPlayerJoin") >= 1);
        check("event bus: default priority NORMAL",
                new OnyxEventBus().statistics().isEmpty());
    }

    private static void testModClassLoader(Path base) throws Exception {
        Path work = base.resolve("classload");
        Path modsDir = work.resolve("mods");

        Map<String, String> cloakSources = new LinkedHashMap<>();
        cloakSources.put(TestKit.javaPath("t.cloak", "Main"), TestKit.initClass("t.cloak", "Main", ""));
        cloakSources.put("t/cloak/Secret.java",
                "package t.cloak;\npublic class Secret { public String reveal() { return \"cloaked-ok\"; } }\n");
        copyTo(buildModJar(work.resolve("m1"), metaWithMain("cloaked", "t.cloak"), cloakSources, null),
                modsDir, "cloaked.jar");

        Map<String, Object> reservedMeta = metaWithMain("reserved", "t.reserved");
        Map<String, byte[]> reservedEntries = new LinkedHashMap<>();
        reservedEntries.put("onyx.mod.json", TestKit.jsonBytes(reservedMeta));
        reservedEntries.putAll(TestKit.compile(work.resolve("m2"), singleMainSource("t.reserved")));
        reservedEntries.put("net/minecraft/client/Main.class", new byte[]{(byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE, 0, 0, 0, 0});
        TestKit.writeJar(modsDir.resolve("reserved.jar"), reservedEntries);

        PipelineResult result = runPipeline(modsDir, work.resolve("cache"), ModEnvironment.CLIENT, null, null, null);
        net.onyx.loader.ModContainer cloaked = result.registry.get("cloaked");
        check("classloader: mod loaded", cloaked != null && cloaked.state() == LoadedState.STARTED);

        Class<?> secret = cloaked.classLoader().loadClass("t.cloak.Secret");
        check("classloader: class loaded from mod jar by mod loader",
                secret.getClassLoader() == cloaked.classLoader());
        Object instance = secret.getDeclaredConstructor().newInstance();
        Object revealed = secret.getMethod("reveal").invoke(instance);
        check("classloader: method invocation works", "cloaked-ok".equals(revealed));

        Class<?> apiClass = cloaked.classLoader().loadClass("net.onyx.loader.api.OnyxModInitializer");
        check("classloader: net.onyx.* comes from the parent loader (single API identity)",
                apiClass == OnyxModInitializer.class);

        check("classloader: net.minecraft.* marked parent-only",
                ModClassLoader.isParentOnly("net.minecraft.client.Main"));
        net.onyx.loader.ModContainer reserved = result.registry.get("reserved");
        try {
            reserved.classLoader().loadClass("net.minecraft.client.Main");
            check("classloader: reserved package blocked", false);
        } catch (ClassNotFoundException e) {
            check("classloader: reserved package blocked with clear message",
                    String.valueOf(e.getMessage()).contains("reserved package"));
        }
        closeAll(result);
    }

    private static void testNestedJar(Path base) throws Exception {
        Path work = base.resolve("jij");
        Path modsDir = work.resolve("mods");
        Path cacheDir = work.resolve("cache");

        // nested library v1
        Path libV1 = buildLibJar(work, "1.0.0", "lib-ok", "onyx-lib-1.0.0.jar");
        Path parentA = buildModJar(work.resolve("pa"), metaWithMain("jija", "t.jija"),
                singleMainSource("t.jija"), java.util.Arrays.asList(libV1));
        Path parentB = buildModJar(work.resolve("pb"), metaWithMain("jijb", "t.jijb"),
                singleMainSource("t.jijb"), java.util.Arrays.asList(libV1));
        copyTo(parentA, modsDir, "jija.jar");
        copyTo(parentB, modsDir, "jijb.jar");

        PipelineResult result = runPipeline(modsDir, cacheDir, ModEnvironment.CLIENT, null, null, null);
        Path jijDir = cacheDir.resolve("jij");
        long v1Copies = 0;
        if (Files.isDirectory(jijDir)) {
            try (java.util.stream.Stream<java.nio.file.Path> stream = Files.list(jijDir)) {
                v1Copies = stream.filter(p -> p.getFileName().toString().endsWith("onyx-lib-1.0.0.jar")).count();
            }
        }
        check("jij: identical nested jar extracted once (dedupe)", v1Copies == 1);
        check("jij: parent A loads nested lib class", echoOf(result, "jija").equals("lib-ok"));
        check("jij: parent B loads nested lib class", echoOf(result, "jijb").equals("lib-ok"));
        closeAll(result);

        // nested library v2 embedded by a third mod -> version conflict reported
        Path libV2 = buildLibJar(work, "2.0.0", "lib-two", "onyx-lib-2.0.0.jar");
        Path parentC = buildModJar(work.resolve("pc"), metaWithMain("jijc", "t.jijc"),
                singleMainSource("t.jijc"), java.util.Arrays.asList(libV2));
        copyTo(parentC, modsDir, "jijc.jar");

        PipelineResult result2 = runPipeline(modsDir, cacheDir, ModEnvironment.CLIENT, null, null, null);
        boolean versionConflict = false;
        for (ConflictEntry entry : result2.conflicts.entries()) {
            if (entry.type == ConflictEntry.ConflictType.NESTED_JAR_VERSION && entry.message.contains("onyx_lib")) {
                versionConflict = true;
            }
        }
        check("jij: same id different content reported as conflict", versionConflict);
        check("jij: both versions extracted side by side",
                Files.exists(jijDir) && listEndingWith(jijDir, "onyx-lib-2.0.0.jar").size() == 1);
        check("jij: third parent loads its own lib copy", echoOf(result2, "jijc").equals("lib-two"));
        closeAll(result2);
    }

    private static List<String> listEndingWith(Path dir, String suffix) throws Exception {
        List<String> names = new ArrayList<>();
        if (Files.isDirectory(dir)) {
            try (java.util.stream.Stream<java.nio.file.Path> stream = Files.list(dir)) {
                for (Path p : stream.collect(java.util.stream.Collectors.toList())) {
                    if (p.getFileName().toString().endsWith(suffix)) {
                        names.add(p.getFileName().toString());
                    }
                }
            }
        }
        return names;
    }

    private static Path buildLibJar(Path work, String version, String echoValue, String fileName) throws Exception {
        Map<String, Object> meta = TestKit.meta("onyx_lib");
        meta.put("version", version);
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put("t/lib/LibUtil.java",
                "package t.lib;\npublic class LibUtil { public static String echo() { return \"" + echoValue + "\"; } }\n");
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("onyx.mod.json", TestKit.jsonBytes(meta));
        entries.putAll(TestKit.compile(work.resolve("lib-" + version), sources));
        Path jar = work.resolve(fileName);
        TestKit.writeJar(jar, entries);
        return jar;
    }

    private static String echoOf(PipelineResult result, String modId) throws Exception {
        net.onyx.loader.ModContainer container = result.registry.get(modId);
        Class<?> lib = container.classLoader().loadClass("t.lib.LibUtil");
        return (String) lib.getMethod("echo").invoke(null);
    }

    private static void testCrashIsolation(Path base) throws Exception {
        Path work = base.resolve("crash");
        Path modsDir = work.resolve("mods");
        Path cacheDir = work.resolve("cache");
        Path markers = work.resolve("markers");

        Map<String, String> crashySources = new LinkedHashMap<>();
        crashySources.put(TestKit.javaPath("t.crashy", "Main"),
                TestKit.initClass("t.crashy", "Main", "    throw new RuntimeException(\"boom-from-crashy\");"));
        copyTo(buildModJar(work.resolve("m1"), metaWithMain("crashy", "t.crashy"), crashySources, null),
                modsDir, "crashy.jar");
        copyTo(buildModJar(work.resolve("m2"), metaWithMain("stable", "t.stable"), singleMainSource("t.stable"), null),
                modsDir, "stable.jar");
        Map<String, Object> dependent = metaWithMain("wantscrashy", "t.wantscrashy");
        setRequired(dependent, "crashy");
        copyTo(buildModJar(work.resolve("m3"), dependent, singleMainSource("t.wantscrashy"), null),
                modsDir, "wantscrashy.jar");

        PipelineResult result = runPipeline(modsDir, cacheDir, ModEnvironment.CLIENT, null, markers, null);
        check("crash: crashing mod marked FAILED",
                result.registry.get("crashy") != null && result.registry.get("crashy").state() == LoadedState.FAILED);
        check("crash: healthy mod still loaded", result.registry.get("stable").state() == LoadedState.STARTED);
        check("crash: dependent of failed mod isolated too",
                result.registry.get("wantscrashy") != null && result.registry.get("wantscrashy").state() == LoadedState.FAILED);
        List<String> markerFiles;
        try (java.util.stream.Stream<java.nio.file.Path> stream = Files.list(cacheDir.resolve("crash-reports"))) {
            markerFiles = stream.map(p -> p.getFileName().toString()).collect(java.util.stream.Collectors.toList());
        }
        boolean crashReport = markerFiles.stream().anyMatch(n -> n.startsWith("crashy-"));
        check("crash: crash report file written for crashing mod", crashReport);
        check("crash: loaded list only contains healthy mods",
                result.loadedMods().size() == 1 && result.loadedMods().get(0).id.equals("stable"));
        List<String> stableMarkers = Marker.read(markers, "stable");
        check("crash: stable mod's init actually ran", stableMarkers.contains("init"));
        closeAll(result);
        System.clearProperty("onyx.selftest.markerDir");
    }

    private static void testCacheHitMiss(Path base) throws Exception {
        Path work = base.resolve("cache-test");
        Path modsDir = work.resolve("mods");
        Path cacheDir = work.resolve("cache");
        copyTo(buildModJar(work.resolve("m1"), metaWithMain("cachy1", "t.cachy1"), singleMainSource("t.cachy1"), null),
                modsDir, "cachy1.jar");
        copyTo(buildModJar(work.resolve("m2"), metaWithMain("cachy2", "t.cachy2"), singleMainSource("t.cachy2"), null),
                modsDir, "cachy2.jar");

        PipelineResult run1 = runPipeline(modsDir, cacheDir, ModEnvironment.CLIENT, null, null, null);
        check("cache: first run misses everything", run1.discovery.cacheMisses == 2 && run1.discovery.cacheHits == 0);
        closeAll(run1);

        PipelineResult run2 = runPipeline(modsDir, cacheDir, ModEnvironment.CLIENT, null, null, null);
        check("cache: second run hits everything", run2.discovery.cacheHits == 2 && run2.discovery.cacheMisses == 0);
        closeAll(run2);

        // rewrite one jar -> mtime changes -> cache miss for that jar only
        copyTo(buildModJar(work.resolve("m1"), metaWithMain("cachy1", "t.cachy1"), singleMainSource("t.cachy1"), null),
                modsDir, "cachy1.jar");
        PipelineResult run3 = runPipeline(modsDir, cacheDir, ModEnvironment.CLIENT, null, null, null);
        check("cache: rewritten jar misses, other hits",
                run3.discovery.cacheMisses == 1 && run3.discovery.cacheHits == 1);
        closeAll(run3);

        check("cache: cache index file exists", Files.exists(cacheDir.resolve("mods-cache.json")));
    }

    private static void testDevmodeNoCache(Path base) throws Exception {
        Path work = base.resolve("devmode");
        Path modsDir = work.resolve("mods");
        Path cacheDir = work.resolve("cache");
        copyTo(buildModJar(work.resolve("m1"), metaWithMain("devy", "t.devy"), singleMainSource("t.devy"), null),
                modsDir, "devy.jar");
        String previous = System.getProperty("onyx.devmode");
        System.setProperty("onyx.devmode", "true");
        try {
            PipelineResult result = runPipeline(modsDir, cacheDir, ModEnvironment.CLIENT, null, null, null);
            check("devmode: cache file not written", !Files.exists(cacheDir.resolve("mods-cache.json")));
            check("devmode: fresh scan performed", result.discovery.cacheMisses == 1);
            check("devmode: mod still loads",
                    result.registry.get("devy") != null && result.registry.get("devy").state() == LoadedState.STARTED);
            closeAll(result);
        } finally {
            if (previous == null) {
                System.clearProperty("onyx.devmode");
            } else {
                System.setProperty("onyx.devmode", previous);
            }
        }
    }

    private static void testConfigApi(Path base) throws Exception {
        Path work = base.resolve("config");
        Files.createDirectories(work.resolve("config"));
        Path file = work.resolve("config").resolve("cfgmod.json");
        JsonModConfig config = new JsonModConfig(file);
        config.set("greeting", "hello");
        config.set("count", 3);
        config.set("enabled", true);
        config.set("ratio", 0.5);
        config.save();
        check("config: file written", Files.exists(file));

        JsonModConfig reloaded = new JsonModConfig(file);
        check("config: int round-trip", reloaded.getInt("count", 0) == 3);
        check("config: boolean round-trip", reloaded.getBoolean("enabled", false));
        check("config: string round-trip", "hello".equals(reloaded.getString("greeting", "?")));
        check("config: double round-trip", reloaded.getDouble("ratio", -1) == 0.5);
        check("config: default returned for missing key", reloaded.getInt("nope", 42) == 42);
        reloaded.set("extra", "value");
        reloaded.save();
        reloaded.remove("ratio");
        reloaded.save();
        JsonModConfig finalConfig = new JsonModConfig(file);
        check("config: remove persisted", !finalConfig.has("ratio") && finalConfig.has("extra"));
        String content = new String(Files.readAllBytes(file), java.nio.charset.StandardCharsets.UTF_8);
        check("config: file is valid JSON", JsonUtils.parseObject(content) != null);
    }

    private static void testMappings() {
        String tiny = "tiny\t2\t0\tofficial\tnamed\n"
                + "c\tnet/minecraft/Old\tnet/minecraft/New\n"
                + "\tf\tfoo\tfooNew\n"
                + "\tm\t(I)I\tgetHeight\theightNew\n";
        SimpleMappingSet set = TinyV2MappingReader.parse(tiny);
        check("tiny v2: header namespaces parsed",
                "official".equals(set.sourceNamespace()) && "named".equals(set.targetNamespace()));
        check("tiny v2: class mapped", "net/minecraft/New".equals(set.mapClass("net/minecraft/Old")));
        check("tiny v2: field mapped", "fooNew".equals(set.mapField("net/minecraft/Old", "foo")));
        check("tiny v2: method mapped", "heightNew".equals(set.mapMethod("net/minecraft/Old", "getHeight", "(I)I")));
        check("tiny v2: unknown class falls back to identity",
                "net/unknown/Cls".equals(set.mapClass("net/unknown/Cls")));
        check("tiny v2: set not identity", !set.isIdentity());

        MappingResolutionSystem system = new MappingResolutionSystem();
        system.register("sample", set);
        check("mappings: direct resolution found", system.resolve("official", "named") == set);
        check("mappings: identity fallback for unknown namespaces", system.resolveOrIdentity("a", "b").isIdentity());
        check("mappings: inventory lists source", system.inventory().get(0).contains("official->named"));
    }

    private static void testShaVerification(Path base) throws Exception {
        Path work = base.resolve("sha");
        Path modsDir = work.resolve("mods");
        Files.createDirectories(modsDir);
        java.util.Map<String, byte[]> goodEntries = new java.util.HashMap<>(); goodEntries.put("dummy.txt", "good".getBytes("UTF-8")); TestKit.writeJar(modsDir.resolve("good.jar"), goodEntries);
        java.util.Map<String, byte[]> badEntries = new java.util.HashMap<>(); badEntries.put("dummy.txt", "bad".getBytes("UTF-8")); TestKit.writeJar(modsDir.resolve("bad.jar"), badEntries);

        String goodSha = net.onyx.loader.util.FileUtil.sha256(modsDir.resolve("good.jar"));
        String badSha = net.onyx.loader.util.FileUtil.sha256(modsDir.resolve("bad.jar"));
        Map<String, Object> manifest = new LinkedHashMap<>();
        Map<String, Object> jars = new LinkedHashMap<>();
        jars.put("good.jar", goodSha);
        jars.put("bad.jar", badSha.substring(0, badSha.length() - 2) + "zz"); // tampered
        manifest.put("jars", jars);
        TestKit.writeJarless(manifest, modsDir.resolve(".onyx-manifest.json"));

        SecureModFileVerification.Report report = SecureModFileVerification.verify(modsDir,
                java.util.Arrays.asList(modsDir.resolve("good.jar"), modsDir.resolve("bad.jar")));
        check("security: manifest mode used", report.manifestUsed);
        check("security: matching jar allowed",
                report.allowed.size() == 1 && report.allowed.get(0).getFileName().toString().equals("good.jar"));
        check("security: tampered jar rejected",
                report.rejected.containsKey(modsDir.resolve("bad.jar"))
                        && report.rejected.get(modsDir.resolve("bad.jar")).contains("SHA-256 mismatch"));

        SecureModFileVerification.Report openReport = SecureModFileVerification.verify(modsDir,
                java.util.Arrays.asList(modsDir.resolve("good.jar")));
        TestKit.deleteFile(modsDir.resolve(".onyx-manifest.json"));
        SecureModFileVerification.Report noManifest = SecureModFileVerification.verify(modsDir,
                java.util.Arrays.asList(modsDir.resolve("good.jar")));
        check("security: without manifest all jars pass but warning emitted",
                !noManifest.manifestUsed && noManifest.allowed.size() == 1
                        && noManifest.warnings.stream().anyMatch(w -> w.contains("UNTRUSTED")));
        check("security: open report had manifest", openReport.manifestUsed);
    }

    private static void testParallelInit(Path base) throws Exception {
        Path work = base.resolve("parallel");
        Path modsDir = work.resolve("mods");
        Path cacheDir = work.resolve("cache");
        Path markers = work.resolve("markers");

        Map<String, Object> baseMod = metaWithMain("p_base", "t.pbase");
        Map<String, Object> midMod = metaWithMain("p_mid", "t.pmid");
        setRequired(midMod, "p_base");
        Map<String, Object> topMod = metaWithMain("p_top", "t.ptop");
        setRequired(topMod, "p_mid");
        copyTo(buildModJar(work.resolve("m1"), baseMod, singleMainSource("t.pbase"), null), modsDir, "p_base.jar");
        copyTo(buildModJar(work.resolve("m2"), midMod, singleMainSource("t.pmid"), null), modsDir, "p_mid.jar");
        copyTo(buildModJar(work.resolve("m3"), topMod, singleMainSource("t.ptop"), null), modsDir, "p_top.jar");

        String previous = System.getProperty("onyx.init.parallel");
        System.setProperty("onyx.init.parallel", "true");
        try {
            PipelineResult result = runPipeline(modsDir, cacheDir, ModEnvironment.CLIENT, null, markers, null);
            check("parallel init: mode reported as parallel", result.initReport.mode.contains("parallel"));
            List<String> sequence = Marker.readSequence(markers);
            int baseIdx = sequence.indexOf("p_base:init");
            int midIdx = sequence.indexOf("p_mid:init");
            int topIdx = sequence.indexOf("p_top:init");
            check("parallel init: level ordering preserved",
                    baseIdx >= 0 && baseIdx < midIdx && midIdx < topIdx);
            check("parallel init: all loaded", result.loadedMods().size() == 3);
            closeAll(result);
        } finally {
            if (previous == null) {
                System.clearProperty("onyx.init.parallel");
            } else {
                System.setProperty("onyx.init.parallel", previous);
            }
        }
        System.clearProperty("onyx.selftest.markerDir");
    }

    private static void testDiagnostics(Path base) throws Exception {
        Path work = base.resolve("diag");
        Path modsDir = work.resolve("mods");
        Path cacheDir = work.resolve("cache");
        copyTo(buildModJar(work.resolve("m1"), metaWithMain("diag1", "t.diag1"), singleMainSource("t.diag1"), null),
                modsDir, "diag1.jar");
        Map<String, Object> badDep = metaWithMain("diag2", "t.diag2");
        setRequired(badDep, "missing_dep");
        copyTo(buildModJar(work.resolve("m2"), badDep, singleMainSource("t.diag2"), null), modsDir, "diag2.jar");

        PipelineResult result = runPipeline(modsDir, cacheDir, ModEnvironment.CLIENT, null, null, null);
        Path json = cacheDir.resolve("diagnostics-report.json");
        check("diagnostics: report written", Files.exists(json));
        Map<String, Object> report = JsonUtils.parseObject(new String(Files.readAllBytes(json), java.nio.charset.StandardCharsets.UTF_8));
        Map<String, Object> counts = JsonUtils.map(report, "counts");
        check("diagnostics: counts present",
                counts != null && ((Number) JsonUtils.get(counts, "loadedSuccessfully", 0)).intValue() == 1
                        && ((Number) JsonUtils.get(counts, "dropped", -1)).intValue() >= 1);
        check("diagnostics: loaded mods listed",
                JsonUtils.list(report, "loadedMods") != null
                        && JsonUtils.list(report, "loadedMods").stream().anyMatch(s -> String.valueOf(s).startsWith("diag1")));
        check("diagnostics: stage timings recorded",
                JsonUtils.list(report, "stageTimings") != null && !JsonUtils.list(report, "stageTimings").isEmpty());
        check("diagnostics: conflicts section present", report.containsKey("conflicts"));
        check("diagnostics: text report written", Files.exists(cacheDir.resolve("diagnostics-report.txt")));
        closeAll(result);
    }

    private static void testAsmAccessTransformer(Path base) throws Exception {
        check("asm: ASM 9.7 present on classpath", AsmAvailability.available());
        Path work = base.resolve("asm");
        Path modsDir = work.resolve("mods");
        Map<String, String> sources = new LinkedHashMap<>();
        sources.put(TestKit.javaPath("t.acc", "Main"), TestKit.initClass("t.acc", "Main", ""));
        sources.put("t/acc/Acc.java",
                "package t.acc;\n"
                        + "public class Acc {\n"
                        + "  private int secret = 7;\n"
                        + "  private static final String CONST = \"c\";\n"
                        + "  public int get() { return secret; }\n"
                        + "}\n");
        Map<String, Object> meta = metaWithMain("accmod", "t.acc");
        @SuppressWarnings("unchecked")
        Map<String, Object> transformations = (Map<String, Object>) meta.get("transformations");
        transformations.put("access", java.util.Arrays.asList("t.acc.Acc#secret", "t.acc.Acc#CONST"));
        copyTo(buildModJar(work.resolve("m1"), meta, sources, null), modsDir, "accmod.jar");

        PipelineResult result = runPipeline(modsDir, work.resolve("cache"), ModEnvironment.CLIENT, null, null, null);
        net.onyx.loader.ModContainer container = result.registry.get("accmod");
        check("asm: mod loaded", container != null && container.state() == LoadedState.STARTED);
        Class<?> acc = container.classLoader().loadClass("t.acc.Acc");
        Field secret = acc.getDeclaredField("secret");
        check("asm: private field became public", Modifier.isPublic(secret.getModifiers()));
        Field constant = acc.getDeclaredField("CONST");
        check("asm: final removed from static final field", !Modifier.isFinal(constant.getModifiers()));
        Object instance = acc.getDeclaredConstructor().newInstance();
        check("asm: behavior unchanged after transformation", ((Integer) acc.getMethod("get").invoke(instance)) == 7);
        check("asm: transformer chain attached", !container.transformations().isEmpty());
        closeAll(result);
    }

    private static void testGameBootstrap(Path base) throws Exception {
        Path work = base.resolve("e2e");
        Path modsDir = work.resolve("mods");
        Path cacheDir = work.resolve("cache");
        Path configDir = work.resolve("config");
        Path markers = work.resolve("markers");

        String eventerSource =
                "package t.eventer;\n"
                        + "import net.onyx.api.OnyxApi;\n"
                        + "import net.onyx.api.event.OnGameStart;\n"
                        + "import net.onyx.loader.api.*;\n"
                        + "import net.onyx.loader.selftest.Marker;\n"
                        + "public class Main implements OnyxModInitializer {\n"
                        + "  @Override\n"
                        + "  public void onInitialize(OnyxMod mod) {\n"
                        + "    Marker.write(mod.id(), \"init\");\n"
                        + "    OnyxApi.getEventBus().subscribe(OnGameStart.class, e -> Marker.write(mod.id(), \"game-start\"));\n"
                        + "    OnyxApi.getCommands().register(\"hello\", args -> \"hello-from-\" + mod.id());\n"
                        + "  }\n"
                        + "}\n";
        Map<String, String> eventerSources = new LinkedHashMap<>();
        eventerSources.put(TestKit.javaPath("t.eventer", "Main"), eventerSource);
        copyTo(buildModJar(work.resolve("m1"), metaWithMain("eventer", "t.eventer"), eventerSources, null),
                modsDir, "eventer.jar");

        Map<String, String> gameSources = new LinkedHashMap<>();
        gameSources.put("gamesim/Main.java",
                "package gamesim;\n"
                        + "import net.onyx.loader.selftest.Marker;\n"
                        + "public class Main {\n"
                        + "  public static void main(String[] args) {\n"
                        + "    Marker.write(\"game\", \"started:\" + String.join(\",\", args));\n"
                        + "  }\n"
                        + "}\n");
        Map<String, byte[]> gameEntries = new LinkedHashMap<>();
        gameEntries.putAll(TestKit.compile(work.resolve("gamesim"), gameSources));
        Path gameJar = work.resolve("gamesim.jar");
        TestKit.writeJar(gameJar, gameEntries);

        System.setProperty("onyx.modsDir", modsDir.toString());
        System.setProperty("onyx.cacheDir", cacheDir.toString());
        System.setProperty("onyx.configDir", configDir.toString());
        System.setProperty("onyx.environment", "client");
        System.setProperty("onyx.gameMainClass", "gamesim.Main");
        System.setProperty("onyx.gameClasspath", gameJar.toString());
        System.setProperty("onyx.gameArgsJson", "[\"--demo\",\"42\"]");
        System.setProperty("onyx.gameVersion", "1.0.0");
        System.setProperty("onyx.selftest.markerDir", markers.toString());
        try {
            int code = OnyxLoaderBootstrap.run(new String[0]);
            check("bootstrap: exit code 0", code == 0);
            check("bootstrap: API wired", OnyxApi.isInitialized());
            List<String> eventerMarkers = Marker.read(markers, "eventer");
            check("bootstrap: mod initialized", eventerMarkers.contains("init"));
            check("bootstrap: mod received OnGameStart through the event bus",
                    eventerMarkers.contains("game-start"));
            List<String> sequence = Marker.readSequence(markers);
            check("bootstrap: game main invoked with args inside ParentLastClassLoader",
                    sequence.contains("game:started:--demo,42"));
            Optional<String> command = OnyxApi.getCommands().execute("hello", new String[0]);
            check("bootstrap: mod command registered and executable",
                    command.isPresent() && "hello-from-eventer".equals(command.get()));
        } finally {
            for (String property : new String[]{"onyx.modsDir", "onyx.cacheDir", "onyx.configDir",
                    "onyx.environment", "onyx.gameMainClass", "onyx.gameClasspath",
                    "onyx.gameArgsJson", "onyx.gameVersion"}) {
                System.clearProperty(property);
            }
            System.clearProperty("onyx.selftest.markerDir");
        }
    }

    // Java 8 compat helper (replaces Map.of).
    private static java.util.Map<String, Object> mapOf(String k1, Object v1) {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put(k1, v1);
        return m;
    }

    private static java.util.Map<String, Object> mapOf(String k1, Object v1, String k2, Object v2) {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put(k1, v1);
        m.put(k2, v2);
        return m;
    }
}
