package net.onyx.installer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Installs ONYX Native into a third-party launcher (Fabric-style).
 *
 * <ul>
 *   <li>writes a standard version manifest into {@code versions/onyx-<mc>/};</li>
 *   <li>copies the self-contained loader jar into {@code libraries/net/onyx/...};</li>
 *   <li>places the official client mod into the game {@code mods} folder;</li>
 *   <li>for the official launcher: adds a profile to {@code launcher_profiles.json}
 *       <b>after a timestamped backup</b>;</li>
 *   <li>for Prism/MultiMC: creates a ready instance folder with component patches.</li>
 * </ul>
 *
 * Never deletes anything that is not an ONYX file, never touches the network.
 */
public final class ProfileInstaller {

    public static final String LOADER_VERSION = "2.0.0";
    public static final String LOADER_UID = "net.onyx";
    public static final String LOADER_COORDS = "net.onyx:onyx-loader:" + LOADER_VERSION;
    public static final String LOADER_JAR_NAME = "onyx-loader-" + LOADER_VERSION + ".jar";
    public static final String LOADER_JAR_PATH = "net/onyx/onyx-loader/" + LOADER_VERSION + "/" + LOADER_JAR_NAME;
    public static final String MAIN_CLASS = "net.onyx.loader.OnyxLoaderBootstrap";

    public enum Target {
        OFFICIAL("official"), PRISM("prism"), MULTIMC("multimc"), CUSTOM("custom");

        public final String id;

        Target(String id) {
            this.id = id;
        }

        public static Target of(String id) {
            for (Target t : values()) {
                if (t.id.equals(id)) {
                    return t;
                }
            }
            return CUSTOM;
        }
    }

    private ProfileInstaller() {
    }

    /** The standard version manifest a foreign launcher installs as a game version. */
    public static Map<String, Object> buildVersionJson(String mcVersion) {
        return buildVersionJson(mcVersion, true);
    }

    public static Map<String, Object> buildVersionJson(String mcVersion, boolean includeClient) {
        Map<String, Object> json = new LinkedHashMap<String, Object>();
        String id = "onyx-" + mcVersion;
        json.put("id", id);
        json.put("inheritsFrom", mcVersion);
        json.put("type", "release");
        json.put("time", now());
        json.put("releaseTime", now());
        json.put("mainClass", MAIN_CLASS);

        Map<String, Object> artifact = new LinkedHashMap<String, Object>();
        artifact.put("path", LOADER_JAR_PATH);
        Map<String, Object> downloads = new LinkedHashMap<String, Object>();
        downloads.put("artifact", artifact);
        Map<String, Object> library = new LinkedHashMap<String, Object>();
        library.put("name", LOADER_COORDS);
        library.put("downloads", downloads);
        List<Object> libraries = new ArrayList<Object>();
        libraries.add(library);
        json.put("libraries", libraries);

        List<Object> jvm = new ArrayList<Object>();
        jvm.add("-Donyx.gameMainClass=net.minecraft.client.main.Main");
        jvm.add("-Donyx.platformMods=" + (includeClient ? "onyx_client" : ""));
        jvm.add("-Donyx.gameVersion=" + mcVersion);
        jvm.add("-Donyx.gameArgsJson=");
        jvm.add("-Donyx.environment=client");
        Map<String, Object> arguments = new LinkedHashMap<String, Object>();
        arguments.put("jvm", jvm);
        json.put("arguments", arguments);
        return json;
    }

    private static String now() {
        return new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX").format(new java.util.Date());
    }

    /** Performs the install; returns a human readable step log. */
    public static List<String> install(Target target, Path root, String mcVersion, Path fatJar, Path clientJar) throws IOException {
        return install(target, root, mcVersion, fatJar, clientJar, true);
    }

    /**
     * Performs the install; returns a human readable step log.
     *
     * @param includeClient when false the loader is installed WITHOUT the ONYX
     *                      client mod (loader-only, the installer default).
     */
    public static List<String> install(Target target, Path root, String mcVersion, Path fatJar,
            Path clientJar, boolean includeClient) throws IOException {
        List<String> log = new ArrayList<String>();
        if (!Files.exists(root) || !Files.isDirectory(root)) {
            throw new IOException("target folder does not exist: " + root);
        }
        if (!Files.exists(fatJar)) {
            throw new IOException("loader jar not found: " + fatJar);
        }
        if (includeClient && !Files.exists(clientJar)) {
            throw new IOException("client mod not found: " + clientJar);
        }
        if (!Files.isDirectory(root.resolve("versions").resolve(mcVersion))) {
            throw new IOException("Minecraft " + mcVersion + " is not installed in this launcher "
                    + "(missing versions/" + mcVersion + "). Launch it once first.");
        }

        String id = "onyx-" + mcVersion;

        // 1) version manifest
        Path versionDir = root.resolve("versions").resolve(id);
        Files.createDirectories(versionDir);
        Path versionJson = versionDir.resolve(id + ".json");
        writeText(versionJson, MiniJson.write(buildVersionJson(mcVersion, includeClient)));
        log.add("wrote " + versionJson);

        // 2) loader jar under its maven path
        Path lib = root.resolve("libraries").resolve(Paths.get(LOADER_JAR_PATH));
        Files.createDirectories(lib.getParent());
        Files.copy(fatJar, lib, StandardCopyOption.REPLACE_EXISTING);
        log.add("copied loader -> " + lib);

        // 3) optional client mod
        if (includeClient) {
            Path mods = target == Target.PRISM || target == Target.MULTIMC
                    ? root.resolve("instances").resolve("ONYX Native " + mcVersion).resolve("mods")
                    : root.resolve("mods");
            Files.createDirectories(mods);
            Files.copy(clientJar, mods.resolve("onyx-client.jar"), StandardCopyOption.REPLACE_EXISTING);
            log.add("copied client mod -> " + mods.resolve("onyx-client.jar"));
        } else {
            log.add("loader-only install: ONYX client mod not installed");
        }

        // 4) launcher-specific wiring
        if (target == Target.OFFICIAL) {
            log.addAll(patchOfficialProfiles(root, mcVersion, id, includeClient));
        } else if (target == Target.PRISM || target == Target.MULTIMC) {
            log.addAll(writeLauncherInstance(root, mcVersion, id, includeClient));
        } else {
            log.add("select version '" + id + "' in your launcher to play with ONYX Native");
        }
        return log;
    }

    /** Official launcher: add a profile after a timestamped backup. */
    @SuppressWarnings("unchecked")
    static List<String> patchOfficialProfiles(Path root, String mcVersion, String id) throws IOException {
        return patchOfficialProfiles(root, mcVersion, id, true);
    }

    @SuppressWarnings("unchecked")
    static List<String> patchOfficialProfiles(Path root, String mcVersion, String id, boolean includeClient) throws IOException {
        List<String> log = new ArrayList<String>();
        Path profilesFile = root.resolve("launcher_profiles.json");
        Map<String, Object> rootJson;
        if (Files.exists(profilesFile)) {
            String backup = "launcher_profiles.json.onyx-backup-" + System.currentTimeMillis();
            Files.copy(profilesFile, root.resolve(backup), StandardCopyOption.REPLACE_EXISTING);
            log.add("backup -> " + backup);
            Object parsed = MiniJson.parse(new String(Files.readAllBytes(profilesFile), "UTF-8"));
            if (!(parsed instanceof Map)) {
                throw new IOException("launcher_profiles.json is not a JSON object");
            }
            rootJson = (Map<String, Object>) parsed;
        } else {
            rootJson = new LinkedHashMap<String, Object>();
        }

        Map<String, Object> profiles = (Map<String, Object>) rootJson.get("profiles");
        if (profiles == null) {
            profiles = new LinkedHashMap<String, Object>();
            rootJson.put("profiles", profiles);
        }

        Map<String, Object> profile = new LinkedHashMap<String, Object>();
        profile.put("name", "ONYX Native " + mcVersion);
        profile.put("type", "custom");
        profile.put("lastVersionId", id);
        profile.put("gameDir", ".");
        profile.put("javaArgs", "-Donyx.gameMainClass=net.minecraft.client.main.Main "
                + "-Donyx.platformMods=" + (includeClient ? "onyx_client" : "") + " "
                + "-Donyx.gameVersion=" + mcVersion + " "
                + "-Donyx.gameArgsJson= -Donyx.environment=client");
        profiles.put("onyx-" + mcVersion, profile);

        writeText(profilesFile, MiniJson.write(rootJson));
        log.add("added profile 'ONYX Native " + mcVersion + "' to launcher_profiles.json");
        return log;
    }

    /** Prism/MultiMC: an instance folder with component patches (same model Fabric uses). */
    @SuppressWarnings("unchecked")
    static List<String> writeLauncherInstance(Path root, String mcVersion, String id) throws IOException {
        return writeLauncherInstance(root, mcVersion, id, true);
    }

    @SuppressWarnings("unchecked")
    static List<String> writeLauncherInstance(Path root, String mcVersion, String id, boolean includeClient) throws IOException {
        List<String> log = new ArrayList<String>();
        Path instance = root.resolve("instances").resolve("ONYX Native " + mcVersion);
        Files.createDirectories(instance.resolve("patches"));

        // the loader as a component patch (standard version-json shape + identity)
        Map<String, Object> component = buildVersionJson(mcVersion, includeClient);
        component.put("uid", LOADER_UID);
        component.put("name", "ONYX Native");
        component.put("version", LOADER_VERSION);
        component.remove("inheritsFrom");
        writeText(instance.resolve("patches").resolve("onyx.json"), MiniJson.write(component));

        // mmc-pack.json lists the components of the instance
        Map<String, Object> minecraft = new LinkedHashMap<String, Object>();
        minecraft.put("uid", "net.minecraft");
        minecraft.put("version", mcVersion);
        Map<String, Object> onyx = new LinkedHashMap<String, Object>();
        onyx.put("uid", LOADER_UID);
        onyx.put("version", LOADER_VERSION);
        List<Object> components = new ArrayList<Object>();
        components.add(minecraft);
        components.add(onyx);
        Map<String, Object> pack = new LinkedHashMap<String, Object>();
        pack.put("components", components);
        writeText(instance.resolve("mmc-pack.json"), MiniJson.write(pack));

        StringBuilder cfg = new StringBuilder();
        cfg.append("InstanceType=OneSix\n");
        cfg.append("LogWindow=true\n");
        cfg.append("OverrideMemory=true\n");
        cfg.append("MaxMemAlloc=4096\n");
        cfg.append("MinMemAlloc=512\n");
        cfg.append("PermGen=128\n");
        writeText(instance.resolve("instance.cfg"), cfg.toString());

        // the client mod jar is placed into this instance's mods folder by install()
        log.add("created instance folder " + instance + " (restart the launcher to see it)");
        return log;
    }

    /** Removes only the files this installer created; restores the profiles backup. */
    public static List<String> uninstall(Target target, Path root, String mcVersion) throws IOException {
        List<String> log = new ArrayList<String>();
        String id = "onyx-" + mcVersion;
        deleteQuietly(root.resolve("versions").resolve(id).resolve(id + ".json"), log);
        deleteQuietly(root.resolve("libraries").resolve(Paths.get(LOADER_JAR_PATH)), log);
        if (target == Target.PRISM || target == Target.MULTIMC) {
            deleteQuietly(root.resolve("instances").resolve("ONYX Native " + mcVersion).resolve("mods").resolve("onyx-client.jar"), log);
        } else {
            deleteQuietly(root.resolve("mods").resolve("onyx-client.jar"), log);
        }
        if (target == Target.OFFICIAL) {
            Path profilesFile = root.resolve("launcher_profiles.json");
            Path backup = newestBackup(root);
            if (backup != null) {
                Files.copy(backup, profilesFile, StandardCopyOption.REPLACE_EXISTING);
                log.add("restored launcher_profiles.json from " + backup.getFileName());
            }
        }
        return log;
    }

    private static Path newestBackup(Path root) throws IOException {
        Path best = null;
        if (!Files.isDirectory(root)) {
            return null;
        }
        for (Path p : Files.newDirectoryStream(root, "launcher_profiles.json.onyx-backup-*")) {
            if (best == null || p.getFileName().toString().compareTo(best.getFileName().toString()) > 0) {
                best = p;
            }
        }
        return best;
    }

    private static void deleteQuietly(Path path, List<String> log) throws IOException {
        if (Files.exists(path)) {
            Files.delete(path);
            log.add("removed " + path);
        }
    }

    private static void writeText(Path path, String text) throws IOException {
        Files.createDirectories(path.getParent());
        Files.write(path, text.getBytes("UTF-8"));
    }
}
