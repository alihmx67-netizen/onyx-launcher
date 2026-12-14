package net.onyx.installer.selftest;

import net.onyx.installer.MiniJson;
import net.onyx.installer.ProfileInstaller;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;

/** Headless self test of the installer logic (no JUnit, Java 8). */
public final class InstallerSelfTest {

    private static int pass = 0;
    private static int fail = 0;

    private InstallerSelfTest() {
    }

    public static void main(String[] args) throws Exception {
        check("json round-trip with escapes + unicode", testJson());
        check("version json shape", testVersionJson());
        check("official install patches profiles with backup", testOfficial());
        check("prism instance layout", testPrism());
        check("loader-only install skips client mod", testLoaderOnly());
        check("missing game version is refused", testMissingVersion());
        System.out.println("\n==== Installer self test: " + pass + " PASS, " + fail + " FAIL ====");
        System.exit(fail == 0 ? 0 : 1);
    }

    private static void check(String name, boolean ok) {
        if (ok) {
            pass++;
            System.out.println("[PASS] " + name);
        } else {
            fail++;
            System.out.println("[FAIL] " + name);
        }
    }

    private static boolean testJson() {
        String source = "{\"a\":\"x\\n\\\"\\\\é\", \"b\":[1,2.5,true,null], \"c\":{\"d\":-3}}";
        Object parsed = MiniJson.parse(source);
        String written = MiniJson.write(parsed);
        Object again = MiniJson.parse(written);
        return MiniJson.write(again).equals(written) && written.contains("\\n") && written.contains("é");
    }

    private static boolean testVersionJson() {
        Map<String, Object> json = ProfileInstaller.buildVersionJson("1.8.9");
        return "onyx-1.8.9".equals(json.get("id"))
                && "1.8.9".equals(json.get("inheritsFrom"))
                && ProfileInstaller.MAIN_CLASS.equals(json.get("mainClass"))
                && MiniJson.write(json).contains("net.onyx:onyx-loader:2.0.0");
    }

    private static Path fakeMinecraft(String mc) throws Exception {
        Path root = Files.createTempDirectory("onyx-installer-test");
        Files.createDirectories(root.resolve("versions").resolve(mc));
        Files.write(root.resolve("launcher_profiles.json"),
                ("{\"profiles\":{\"existing\":{\"name\":\"Keep Me\",\"lastVersionId\":\"" + mc + "\"}}}")
                        .getBytes("UTF-8"));
        return root;
    }

    private static Path fakeJar(String name) throws Exception {
        Path p = Files.createTempFile("onyx-fake", ".jar");
        Files.write(p, new byte[] {0x50, 0x4B, 0x05, 0x06, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0});
        return p;
    }

    @SuppressWarnings("unchecked")
    private static boolean testOfficial() throws Exception {
        Path root = fakeMinecraft("1.8.9");
        List<String> log = ProfileInstaller.install(ProfileInstaller.Target.OFFICIAL, root, "1.8.9", fakeJar("a"), fakeJar("b"));
        Path profilesFile = root.resolve("launcher_profiles.json");
        boolean backup = Files.list(root).anyMatch(p -> p.getFileName().toString().startsWith("launcher_profiles.json.onyx-backup-"));
        Map<String, Object> profiles = (Map<String, Object>) MiniJson.parse(new String(Files.readAllBytes(profilesFile), "UTF-8"));
        Map<String, Object> map = (Map<String, Object>) profiles.get("profiles");
        boolean kept = map.get("existing") != null && map.get("onyx-1.8.9") != null;
        boolean files = Files.exists(root.resolve("versions").resolve("onyx-1.8.9").resolve("onyx-1.8.9.json"))
                && Files.exists(root.resolve("libraries").resolve(Paths.get(ProfileInstaller.LOADER_JAR_PATH)))
                && Files.exists(root.resolve("mods").resolve("onyx-client.jar"));
        // uninstall restores the backup and removes only ONYX files
        ProfileInstaller.uninstall(ProfileInstaller.Target.OFFICIAL, root, "1.8.9");
        Map<String, Object> restored = (Map<String, Object>) MiniJson.parse(new String(Files.readAllBytes(profilesFile), "UTF-8"));
        Map<String, Object> restoredProfiles = (Map<String, Object>) restored.get("profiles");
        boolean restoredOk = restoredProfiles.get("existing") != null && restoredProfiles.get("onyx-1.8.9") == null;
        boolean removed = !Files.exists(root.resolve("versions").resolve("onyx-1.8.9").resolve("onyx-1.8.9.json"));
        return backup && kept && files && restoredOk && removed && !log.isEmpty();
    }

    private static boolean testPrism() throws Exception {
        Path root = fakeMinecraft("1.12.2");
        ProfileInstaller.install(ProfileInstaller.Target.PRISM, root, "1.12.2", fakeJar("c"), fakeJar("d"));
        Path instance = root.resolve("instances").resolve("ONYX Native 1.12.2");
        return Files.exists(instance.resolve("patches").resolve("onyx.json"))
                && Files.exists(instance.resolve("mmc-pack.json"))
                && Files.exists(instance.resolve("instance.cfg"))
                && Files.exists(instance.resolve("mods").resolve("onyx-client.jar"));
    }

    private static boolean testLoaderOnly() throws Exception {
        Path root = fakeMinecraft("1.20.1");
        List<String> log = ProfileInstaller.install(ProfileInstaller.Target.OFFICIAL, root, "1.20.1",
                fakeJar("g"), fakeJar("h"), false);
        Path versionJson = root.resolve("versions").resolve("onyx-1.20.1").resolve("onyx-1.20.1.json");
        String json = new String(Files.readAllBytes(versionJson), "UTF-8");
        boolean noClientJar = !Files.exists(root.resolve("mods").resolve("onyx-client.jar"));
        boolean emptyPlatformMods = json.contains("-Donyx.platformMods=") && !json.contains("onyx_client");
        boolean loaderJar = Files.exists(root.resolve("libraries").resolve(Paths.get(ProfileInstaller.LOADER_JAR_PATH)));
        return noClientJar && emptyPlatformMods && loaderJar && !log.isEmpty();
    }

    private static boolean testMissingVersion() throws Exception {
        Path root = fakeMinecraft("1.8.9");
        try {
            ProfileInstaller.install(ProfileInstaller.Target.CUSTOM, root, "1.99.9", fakeJar("e"), fakeJar("f"));
            return false;
        } catch (Exception expected) {
            return expected.getMessage() != null && expected.getMessage().contains("1.99.9");
        }
    }
}
