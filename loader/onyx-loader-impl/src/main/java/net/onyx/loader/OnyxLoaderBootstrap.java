package net.onyx.loader;

import net.onyx.api.OnyxApi;
import net.onyx.api.event.OnGameStart;
import net.onyx.loader.api.ModEnvironment;
import net.onyx.loader.api.OnyxLogger;
import net.onyx.loader.classload.ParentLastClassLoader;
import net.onyx.loader.classload.PackageOwnerRegistry;
import net.onyx.loader.devmode.DeveloperMode;
import net.onyx.loader.env.ModEnvironmentDetector;
import net.onyx.loader.pipeline.ModLoadingPipeline;
import net.onyx.loader.pipeline.PipelineResult;
import net.onyx.loader.util.FileUtil;
import net.onyx.loader.util.JsonUtils;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Method;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * ONYXLoaderBootstrap - the critical entry point of the native loader.
 *
 * <p>1. Reads system properties: {@code onyx.modsDir}, {@code onyx.gameMainClass},
 * {@code onyx.environment}, {@code onyx.gameArgsJson}, {@code onyx.gameClasspath},
 * {@code onyx.gameVersion}, {@code onyx.cacheDir}, {@code onyx.configDir}.
 * 2. Runs the complete mod loading pipeline.
 * 3. Then invokes the game main class (e.g. {@code net.minecraft.client.main.Main})
 * <b>through its own {@link ParentLastClassLoader}</b> built from
 * {@code onyx.gameClasspath} (separated by {@code File.pathSeparator}) and
 * passes the game args.</p>
 *
 * <p>This proves the loader is truly standalone: it boots first, then hands
 * control to the game inside its own classloading architecture.
 * <b>Honest note:</b> connecting loader events to real game internals
 * requires a dedicated game adapter layer (later phase, documented).</p>
 */
public final class OnyxLoaderBootstrap {

    private static final OnyxLogger LOG = OnyxLogger.get("onyx-bootstrap");

    private OnyxLoaderBootstrap() {
    }

    public static void main(String[] args) {
        System.exit(run(args));
    }

    /** Real entry logic; returns a process exit code (no System.exit). */
    public static int run(String[] args) {
        long startNanos = System.nanoTime();
        OnyxLoaderVersion.printBanner();
        LOG.info("devmode: " + DeveloperMode.describe());

        Path modsDir = java.nio.file.Paths.get(System.getProperty("onyx.modsDir", "mods")).toAbsolutePath().normalize();
        Path cacheDir = java.nio.file.Paths.get(System.getProperty("onyx.cacheDir", ".onyx-cache")).toAbsolutePath().normalize();
        Path configDir = java.nio.file.Paths.get(System.getProperty("onyx.configDir", "config")).toAbsolutePath().normalize();
        String gameMainClass = System.getProperty("onyx.gameMainClass");
        String gameClasspath = System.getProperty("onyx.gameClasspath");
        if (gameClasspath == null || gameClasspath.trim().isEmpty()) {
            // External-launcher mode: the launcher already assembled the full classpath.
            gameClasspath = System.getProperty("java.class.path");
        }
        String gameArgsJson = System.getProperty("onyx.gameArgsJson", "");
        String gameVersion = System.getProperty("onyx.gameVersion");

        ModEnvironment env = ModEnvironmentDetector.detect(args);
        LOG.info("mods dir: " + modsDir);
        LOG.info("cache dir: " + cacheDir);

        PipelineResult result;
        try {
            result = ModLoadingPipeline.run(modsDir, cacheDir, env, gameVersion, configDir);
        } catch (Throwable t) {
            LOG.error("pipeline crashed", t);
            writeBootstrapCrashReport(cacheDir, "pipeline", t);
            return 1;
        }
        for (String line : result.stageLog) {
            LOG.info(line);
        }
        LOG.info(result.diagnostics.toText());
        if (DeveloperMode.enabled()) {
            LOG.info(result.timer.format());
        }

        if (gameMainClass == null || gameMainClass.trim().isEmpty()
                || System.getProperty("onyx.loaderOnly", "false").equalsIgnoreCase("true")) {
            LOG.info("loader-only mode complete ("
                    + (System.nanoTime() - startNanos) / 1_000_000 + " ms); shutting down mods");
            result.eventBus.post(new OnGameStart());
            result.lifecycle.shutdown();
            result.eventBus.post(new net.onyx.api.event.OnGameStop());
            return 0;
        }

        // ------------------------------------------------------------ game launch
        // Arguments: explicit JSON array when provided (ONYX launcher mode),
        // otherwise the real program arguments (external-launcher mode).
        String[] gameArgs = parseGameArgs(gameArgsJson);
        if (gameArgs.length == 0 && args != null && args.length > 0) {
            gameArgs = args;
        }
        result.eventBus.post(new OnGameStart());
        try {
            launchGame(gameMainClass, gameClasspath, gameArgs, cacheDir);
        } catch (Throwable t) {
            LOG.error("game launch failed", t);
            writeBootstrapCrashReport(cacheDir, "game-launch", t);
            result.lifecycle.shutdown();
            result.eventBus.post(new net.onyx.api.event.OnGameStop());
            return 1;
        }
        result.lifecycle.shutdown();
        result.eventBus.post(new net.onyx.api.event.OnGameStop());
        return 0;
    }

    /** Parses {@code onyx.gameArgsJson} (a JSON array of strings). */
    static String[] parseGameArgs(String gameArgsJson) {
        try {
            Object parsed = JsonUtils.parse(gameArgsJson == null ? "[]" : gameArgsJson);
            List<Object> list = JsonUtils.asList(parsed);
            List<String> args = new ArrayList<>();
            if (list != null) {
                for (Object o : list) {
                    String s = JsonUtils.asString(o);
                    if (s != null) {
                        args.add(s);
                    }
                }
            }
            return args.toArray(new String[0]);
        } catch (RuntimeException e) {
            LOG.warn("invalid onyx.gameArgsJson (" + e.getMessage() + ") - using no game args");
            return new String[0];
        }
    }

    /** Launches the game main class inside a ParentLastClassLoader. */
    static void launchGame(String gameMainClass, String gameClasspath, String[] gameArgs, Path cacheDir) throws Exception {
        List<URL> urls = new ArrayList<>();
        if (gameClasspath != null && !gameClasspath.trim().isEmpty()) {
            for (String element : gameClasspath.split(java.util.regex.Pattern.quote(File.pathSeparator))) {
                if (element.trim().isEmpty()) {
                    continue;
                }
                Path path = java.nio.file.Paths.get(element).toAbsolutePath().normalize();
                if (!Files.exists(path)) {
                    LOG.warn("game classpath element does not exist: " + path);
                    continue;
                }
                urls.add(path.toUri().toURL());
            }
        }
        LOG.info("launching game " + gameMainClass + " with " + urls.size()
                + " classpath element(s) in a ParentLastClassLoader");
        PackageOwnerRegistry owner = new PackageOwnerRegistry();
        ParentLastClassLoader gameLoader = new ParentLastClassLoader("onyx-game",
                urls.toArray(new URL[0]), OnyxLoaderBootstrap.class.getClassLoader(), owner);
        Class<?> mainClass = Class.forName(gameMainClass, true, gameLoader);
        Method main = mainClass.getMethod("main", String[].class);
        main.invoke(null, (Object) gameArgs);
        try {
            gameLoader.close();
        } catch (Exception e) {
            LOG.warn("game classloader close failed: " + e);
        }
    }

    private static void writeBootstrapCrashReport(Path cacheDir, String phase, Throwable t) {
        try {
            Path dir = cacheDir.resolve("crash-reports");
            FileUtil.ensureDirectory(dir);
            StringWriter stack = new StringWriter();
            t.printStackTrace(new PrintWriter(stack));
            FileUtil.writeString(dir.resolve("bootstrap-" + phase + "-"
                            + FileUtil.timestamp(System.currentTimeMillis()) + ".txt"),
                    "ONYX bootstrap crash in phase " + phase + "\n\n" + stack);
        } catch (RuntimeException ignored) {
            // cannot report a failure to report
        }
    }

    /** Ensures the API was wired (used by tooling). */
    public static boolean apiWired() {
        return OnyxApi.isInitialized();
    }
}
