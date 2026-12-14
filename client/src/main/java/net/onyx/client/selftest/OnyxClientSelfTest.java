package net.onyx.client.selftest;

import net.onyx.api.event.OnKeyPress;
import net.onyx.client.capture.ScreenshotManager;
import net.onyx.client.editor.HudProfileStore;
import net.onyx.client.hud.HudElement;
import net.onyx.client.hud.HudManager;
import net.onyx.client.hud.HudRenderEnv;
import net.onyx.client.hud.element.WaypointsHud;
import net.onyx.client.module.Module;
import net.onyx.client.module.ModuleCategory;
import net.onyx.client.module.ModuleManager;
import net.onyx.client.module.ModuleToggledEvent;
import net.onyx.client.module.builtin.ServerRulesGuard;
import net.onyx.client.module.setting.BoolSetting;
import net.onyx.client.module.setting.ColorSetting;
import net.onyx.client.module.setting.ModeSetting;
import net.onyx.client.module.setting.SliderSetting;
import net.onyx.client.notify.NotificationManager;
import net.onyx.client.perf.PerformanceGuard;
import net.onyx.client.render.RecordingRenderContext;
import net.onyx.client.render.VanillaRenderAdapter;
import net.onyx.client.runtime.ClientRuntime;
import net.onyx.client.theme.ClientTheme;
import net.onyx.client.util.Json;
import net.onyx.loader.api.OnyxLogger;

import java.nio.file.Files;
import java.nio.file.Path;
import java.awt.Rectangle;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * ONYX Native Client self-test - runs the whole client against a real
 * (standalone) event bus and verifies every required behavior. Prints
 * [PASS]/[FAIL] per check and exits non-zero when anything failed.
 *
 * <p>No JUnit, no internet - plain JDK only.</p>
 */
public final class OnyxClientSelfTest {

    private static final OnyxLogger LOG = OnyxLogger.get("onyx-client-selftest");

    private static int passed;
    private static int failed;
    private static Path workDir;
    private static ClientRuntime rt;
    private static RecordingRenderContext ctx;

    public static void main(String[] args) throws Exception {
        // Marks THIS process as a self-test run: the overlay start gate
        // (onyx.overlay.selftest) must forbid the overlay here, always.
        System.setProperty(net.onyx.client.overlay.OverlayConfig.SELFTEST_PROPERTY, "true");

        workDir = Files.createTempDirectory("onyx-client-selftest");
        rt = ClientRuntime.standalone(workDir, new net.onyx.client.event.SimpleEventBus(),
                OnyxLogger.get("onyx-client"));
        // The runtime guard's default budget (2.5 ms) is a real-game production
        // rule; on a cold JVM the first selftest frames can legitimately exceed
        // it, which would make full-render assertions flaky. The budget feature
        // itself is verified deterministically in testPerformanceGuard with an
        // injected clock.
        rt.guard().setFrameBudgetMillis(10_000);
        ctx = new RecordingRenderContext(1280, 720);
        rt.renderFrame(ctx, 0); // warm render -> bounds available for hit-testing

        printBanner();
        rt.renderFrame(ctx, 0); // warm render -> bounds available for hit-testing

        run("registration (elements + modules)", OnyxClientSelfTest::testRegistration);
        run("cheat module rejected by policy", OnyxClientSelfTest::testCheatRejection);
        run("toggle fires ModuleToggledEvent", OnyxClientSelfTest::testToggleEvent);
        run("CPS counts two real presses", OnyxClientSelfTest::testCps);
        run("HUD drag + persistence", OnyxClientSelfTest::testDragAndPersistence);
        run("HUD profiles + import/export", OnyxClientSelfTest::testProfiles);
        run("ClickGUI search/setting/keybind", OnyxClientSelfTest::testClickGui);
        run("in-game menu (Mod Menu + Shaders)", () -> {
            try {
                testInGameMenu();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        run("theme switch changes drawn colors", OnyxClientSelfTest::testThemes);
        run("notifications order + eviction", OnyxClientSelfTest::testNotifications);
        run("automatic scale rules", OnyxClientSelfTest::testAutoScale);
        run("performance guard (hidden/budget/cull)", OnyxClientSelfTest::testPerformanceGuard);
        run("ServerRulesGuard warns", OnyxClientSelfTest::testServerRulesGuard);
        run("full settings JSON save/restore", OnyxClientSelfTest::testFullSettingsRoundTrip);
        run("honest scaffolds behave honestly", OnyxClientSelfTest::testHonestScaffolds);

        // ---- cross-version overlay (net.onyx.client.overlay + .input) ----
        run("overlay config + rect math", OnyxClientSelfTest::testOverlayConfig);
        run("VK->GLFW key mapping", OnyxClientSelfTest::testKeyMapping);
        run("HookedDataProvider live hook values", OnyxClientSelfTest::testHookedDataProvider);
        run("MouseClick event flow reaches CpsHud", OnyxClientSelfTest::testMouseClickEventFlow);
        run("AwtRenderContext draws real pixels (headless)", OnyxClientSelfTest::testAwtRenderContextHeadless);
        run("overlay start gates + Native Liberty", OnyxClientSelfTest::testOverlayRuntimeGates);

        LOG.info("");
        LOG.info("==== Self test summary: " + passed + " PASS, " + failed + " FAIL ====");
        if (failed > 0) {
            System.exit(1);
        }
        System.exit(0);
    }

    // ================================================================= tests

    private static void testRegistration() {
        check("all 18 HUD elements registered", rt.hud().count() == 18);
        String[] expectedElements = {
                "fps", "cps", "ping", "coordinates", "keystrokes", "armor_status", "potion_effects",
                "direction", "memory", "cpu", "gpu", "session_info", "server_info", "waypoints",
                "minimap", "custom_crosshair", "hotbar", "performance_monitor"
        };
        boolean allPresent = true;
        for (String id : expectedElements) {
            if (rt.hud().byId(id) == null) {
                allPresent = false;
                LOG.error("missing hud element: " + id);
            }
        }
        check("every expected element id present", allPresent);
        check("hud lookup by name works", rt.hud().byName("FPS") != null);

        check("6 default modules registered", rt.modules().count() == 6);
        check("freelook registered (RENDER)", rt.modules().byId("freelook") != null);
        check("zoom registered (RENDER)", rt.modules().byId("zoom") != null);
        check("clean_memory registered (PERFORMANCE)", rt.modules().byId("clean_memory") != null);
        check("server_rules_guard registered (UTILITY)", rt.modules().byId("server_rules_guard") != null);
        check("screenshot_tool registered (UTILITY)", rt.modules().byId("screenshot_tool") != null);
        check("client_debug registered (CLIENT)", rt.modules().byId("client_debug") != null);
        check("module lookup by name (case-insensitive)", rt.modules().byName("FREELOOK") != null);
        check("duplicate element id rejected", rejects(() -> rt.hud().register(new net.onyx.client.hud.element.FpsHud())));
        check("banned module category detected by policy",
                ModuleManager.reasonIfBanned("x", "Y", "combat") != null);
        check("allowed categories accepted by policy",
                ModuleManager.reasonIfBanned("zoom", "Zoom", "RENDER") == null);
    }

    private static void testCheatRejection() {
        boolean rejected = false;
        String message = null;
        try {
            rt.modules().register(new Module("killaura_mod", "KillAura", "cheat", ModuleCategory.RENDER,
                    java.util.Collections.emptyList()));
        } catch (IllegalArgumentException e) {
            rejected = true;
            message = e.getMessage();
        }
        check("killaura module registration throws", rejected);
        check("rejection message explains the ban",
                message != null && message.contains("banned") && message.contains("policy"));
        check("ESP-named module rejected", rejects(
                () -> rt.modules().register(new Module("esp_helper", "ESP Helper", "", ModuleCategory.RENDER,
                        java.util.Collections.emptyList()))));
        check("xray-named module rejected", rejects(
                () -> rt.modules().register(new Module("xray_tool", "XRay Tool", "", ModuleCategory.RENDER,
                        java.util.Collections.emptyList()))));
        check("cheat module not present after rejections", rt.modules().count() == 6);
    }

    private static void testToggleEvent() {
        Module zoom = rt.modules().byId("zoom");
        boolean[] fired = {false};
        rt.bus().subscribe(ModuleToggledEvent.class, event -> {
            if (event.module() == zoom && event.isEnabled()) {
                fired[0] = true;
            }
        });
        rt.modules().toggle(zoom);
        check("toggle enabled the module", zoom.isEnabled());
        check("ModuleToggledEvent fired with enabled=true", fired[0]);
        rt.modules().toggle(zoom);
        check("second toggle disabled the module", !zoom.isEnabled());
        check("event bus reports subscriptions", rt.bus().totalSubscriptions() > 0);
    }

    private static void testCps() {
        rt.cps().clear();
        rt.bus().post(new OnKeyPress(0));
        rt.bus().post(new OnKeyPress(0));
        check("CPS tracker counts two left presses",
                rt.cps().leftCount(System.currentTimeMillis()) == 2);
        ctx.clear();
        rt.renderFrame(ctx, 0);
        check("CPS HUD renders the counted value", ctx.hasText("L: 2"));
        check("right CPS stays 0 (no right presses)", rt.cps().rightCount(System.currentTimeMillis()) == 0);
    }

    private static void testDragAndPersistence() {
        HudElement fps = rt.hud().byId("fps");
        float[] bounds = fps.lastBounds();
        check("fps bounds computed by warm render", bounds[2] > 0 && bounds[3] > 0);

        double xBefore = fps.x();
        double yBefore = fps.y();
        rt.editor().setActive(true);

        net.onyx.client.input.SimulatedMouse mouse =
                new net.onyx.client.input.SimulatedMouse(bounds[0] + 6, bounds[1] + 4);
        mouse.pressLeft();
        rt.editor().handleMouse(mouse, 1280, 720);
        check("press selects the element", rt.editor().selected() == fps);

        mouse.moveTo(bounds[0] + 6 + 200, bounds[1] + 4 + 100);
        rt.editor().handleMouse(mouse, 1280, 720);
        mouse.releaseLeft();
        rt.editor().handleMouse(mouse, 1280, 720);
        rt.editor().setActive(false);

        check("drag changed x", Math.abs(fps.x() - xBefore) > 0.05);
        check("drag changed y", Math.abs(fps.y() - yBefore) > 0.05);
        check("position clamped to 0..1", fps.x() >= 0 && fps.x() <= 1 && fps.y() >= 0 && fps.y() <= 1);

        rt.saveAll();

        ClientRuntime reloaded = ClientRuntime.standalone(workDir,
                new net.onyx.client.event.SimpleEventBus(), OnyxLogger.get("onyx-client"));
        HudElement fpsReloaded = reloaded.hud().byId("fps");
        check("position survives save/load", fpsReloaded.x() == fps.x() && fpsReloaded.y() == fps.y());
    }

    private static void testProfiles() {
        HudProfileStore store = rt.profiles();
        check("default profile captured on save", store.profileNames().contains("default"));

        HudElement ping = rt.hud().byId("ping");
        double pingXOriginal = ping.x();

        ping.setX(0.5);
        store.captureProfile("wide", rt.hud());
        check("wide profile captured", store.profileNames().contains("wide"));

        store.applyProfile("default", rt.hud());
        check("applying default restores original layout", ping.x() == pingXOriginal);

        store.applyProfile("wide", rt.hud());
        check("applying wide moves the element", Math.abs(ping.x() - 0.5) < 1e-9);

        String exported = store.exportProfileJson("wide");
        check("export produces JSON", exported.contains("\"profile\"") && exported.contains("\"elements\""));
        store.importProfileJson("imported", exported);
        check("import registers the profile", store.profileNames().contains("imported"));
        store.applyProfile("imported", rt.hud());
        check("imported profile applies the same layout", Math.abs(ping.x() - 0.5) < 1e-9);

        rt.saveAll();
        HudProfileStore fresh = new HudProfileStore(workDir);
        try {
            fresh.load();
        } catch (java.io.IOException e) {
            throw new RuntimeException("profile store load failed", e);
        }
        check("profiles persisted to hud-profiles.json",
                fresh.profileNames().containsAll(java.util.Arrays.asList("default", "wide", "imported")));

        // leave a clean state
        store.applyProfile("default", rt.hud());
        ping.setX(pingXOriginal);
    }

    private static void testClickGui() {
        rt.gui().setOpen(true);
        rt.gui().setSearch("free");

        float[] freelookRow = rt.gui().moduleRowRect("freelook");
        check("search filter keeps freelook", freelookRow != null);
        check("search filter hides zoom", rt.gui().moduleRowRect("zoom") == null);

        // click the freelook row (avoid the gear zone on the right)
        net.onyx.client.input.SimulatedMouse mouse =
                new net.onyx.client.input.SimulatedMouse(freelookRow[0] + 10, freelookRow[1] + 6);
        mouse.pressLeft();
        rt.gui().handleMouse(mouse);
        mouse.releaseLeft();
        rt.gui().handleMouse(mouse);
        check("clicking a row toggles the module", rt.modules().byId("freelook").isEnabled());

        rt.gui().setSearch("");

        // open the zoom settings via the gear zone
        float[] zoomRow = rt.gui().moduleRowRect("zoom");
        mouse.moveTo(zoomRow[0] + zoomRow[2] - 15, zoomRow[1] + 6);
        mouse.pressLeft();
        rt.gui().handleMouse(mouse);
        mouse.releaseLeft();
        rt.gui().handleMouse(mouse);
        check("gear click opens module settings", rt.gui().settingsModule() == rt.modules().byId("zoom"));

        // drag the zoom factor slider to its center -> factor = 6.0
        float[] sliderRow = rt.gui().settingsRowRect("zoom", "factor");
        check("slider row present in settings panel", sliderRow != null);
        float trackX = sliderRow[0] + 4;
        float trackWidth = sliderRow[2] - 8;
        float centerX = trackX + trackWidth * 0.5f;
        mouse.moveTo(centerX, sliderRow[1] + 6);
        mouse.pressLeft();
        rt.gui().handleMouse(mouse);
        mouse.moveTo(centerX + trackWidth * 0.05f, sliderRow[1] + 6); // small drag keeps ~0.55
        rt.gui().handleMouse(mouse);
        mouse.releaseLeft();
        rt.gui().handleMouse(mouse);

        SliderSetting factor = (SliderSetting) rt.modules().byId("zoom").setting("factor");
        check("slider drag changed the value", factor.get() > 2.0 && factor.get() <= 10.0
                && factor.get() != 4.0);
        check("slider respects bounds", factor.get() >= factor.min() && factor.get() <= factor.max());

        // color setting via swatch row
        float[] colorRow = rt.gui().settingsRowRect("zoom", "tint");
        mouse.moveTo(colorRow[0] + 4 + 2, colorRow[1] + 12);
        mouse.pressLeft();
        rt.gui().handleMouse(mouse);
        mouse.releaseLeft();
        rt.gui().handleMouse(mouse);
        ColorSetting tint = (ColorSetting) rt.modules().byId("zoom").setting("tint");
        check("color swatch click sets the color", tint.hex().equalsIgnoreCase("#A855F7"));

        // mode setting via < > halves
        float[] modeRow = rt.gui().settingsRowRect("zoom", "animation");
        mouse.moveTo(modeRow[0] + modeRow[2] * 0.75f, modeRow[1] + 6);
        mouse.pressLeft();
        rt.gui().handleMouse(mouse);
        mouse.releaseLeft();
        rt.gui().handleMouse(mouse);
        ModeSetting animation = (ModeSetting) rt.modules().byId("zoom").setting("animation");
        check("mode right-half cycles forward", animation.get().equals("instant"));

        // keybind via manager + real key event
        rt.keybinds().bind(300, "client_debug");
        rt.modules().byId("client_debug").setKeybind(300);
        rt.bus().post(new OnKeyPress(300));
        check("bound key toggles the module", rt.modules().byId("client_debug").isEnabled());

        // open key (right shift default) opens the Minecraft-style ONYX menu
        rt.menu().setOpen(false);
        rt.gui().setOpen(false);
        rt.bus().post(new OnKeyPress(rt.config().clickGuiKey));
        check("open key toggles the ONYX menu", rt.menu().isOpen());
        rt.menu().setOpen(false);
        rt.modules().toggle(rt.modules().byId("freelook")); // leave clean state (off)
        rt.modules().toggle(rt.modules().byId("client_debug"));
    }

    private static void testInGameMenu() throws Exception {
        String oldMods = System.getProperty("onyx.modsDir");
        String oldGame = System.getProperty("onyx.gameDir");
        String oldConfig = System.getProperty("onyx.configDir");
        String oldName = System.getProperty("onyx.instanceName");

        Path mods = Files.createTempDirectory("onyx-menu-mods");
        Path game = Files.createTempDirectory("onyx-menu-game");
        Path config = game.resolve("config");
        Path shaderpacks = game.resolve("shaderpacks");
        Files.createDirectories(config);
        Files.createDirectories(shaderpacks);
        Files.write(config.resolve("iris.properties"),
                "shaderPack=OFF\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Files.write(mods.resolve("demo-mod.jar"), new byte[] { 0 });
        Files.write(shaderpacks.resolve("Test.zip"), new byte[] { 0 });

        System.setProperty("onyx.modsDir", mods.toString());
        System.setProperty("onyx.gameDir", game.toString());
        System.setProperty("onyx.configDir", config.toString());
        System.setProperty("onyx.instanceName", "onexanetave");

        try {
            rt.menu().setOpen(true);
            check("right shift is the menu key", rt.menu().defaultOpenKey() == 344);
            check("launcher instance name reaches the menu",
                    "onexanetave".equals(rt.menu().instanceName()));

            ctx.clear();
            rt.renderFrame(ctx, 0);
            check("menu draws the Mod Menu button", ctx.texts().contains("Mod Menu"));
            check("menu draws the Shaders button", ctx.texts().contains("Shaders"));
            check("menu header shows the instance", ctx.texts().contains("onexanetave"));

            net.onyx.client.input.SimulatedMouse mouse =
                    new net.onyx.client.input.SimulatedMouse(640, 323);
            mouse.pressLeft();
            rt.menu().handleMouse(mouse, 1280, 720);
            mouse.releaseLeft();
            rt.menu().handleMouse(mouse, 1280, 720);

            ctx.clear();
            rt.renderFrame(ctx, 0);
            check("Mod Menu lists the instance jars", ctx.texts().contains("demo-mod"));

            mouse.moveTo(500, 259);
            mouse.pressLeft();
            rt.menu().handleMouse(mouse, 1280, 720);
            mouse.releaseLeft();
            rt.menu().handleMouse(mouse, 1280, 720);
            check("clicking a mod disables it",
                    Files.exists(mods.resolve("demo-mod.jar.disabled")));
            check("the enabled jar is gone",
                    !Files.exists(mods.resolve("demo-mod.jar")));

            mouse.moveTo(500, 259);
            mouse.pressLeft();
            rt.menu().handleMouse(mouse, 1280, 720);
            mouse.releaseLeft();
            rt.menu().handleMouse(mouse, 1280, 720);
            check("clicking again re-enables the mod",
                    Files.exists(mods.resolve("demo-mod.jar")));

            // back -> main -> shaders
            mouse.moveTo(799, 221);
            mouse.pressLeft();
            rt.menu().handleMouse(mouse, 1280, 720);
            mouse.releaseLeft();
            rt.menu().handleMouse(mouse, 1280, 720);

            mouse.moveTo(640, 363);
            mouse.pressLeft();
            rt.menu().handleMouse(mouse, 1280, 720);
            mouse.releaseLeft();
            rt.menu().handleMouse(mouse, 1280, 720);

            ctx.clear();
            rt.renderFrame(ctx, 0);
            check("Shaders reports the Iris engine", ctx.texts().contains("Engine: Iris"));
            check("Shaders lists installed packs", ctx.texts().contains("Test.zip"));

            mouse.moveTo(500, 289); // first real pack (row 1)
            mouse.pressLeft();
            rt.menu().handleMouse(mouse, 1280, 720);
            mouse.releaseLeft();
            rt.menu().handleMouse(mouse, 1280, 720);
            String iris = new String(Files.readAllBytes(config.resolve("iris.properties")),
                    java.nio.charset.StandardCharsets.UTF_8);
            check("clicking a pack writes the Iris selection",
                    iris.contains("shaderPack=Test.zip"));

            mouse.moveTo(500, 267); // OFF row
            mouse.pressLeft();
            rt.menu().handleMouse(mouse, 1280, 720);
            mouse.releaseLeft();
            rt.menu().handleMouse(mouse, 1280, 720);
            iris = new String(Files.readAllBytes(config.resolve("iris.properties")),
                    java.nio.charset.StandardCharsets.UTF_8);
            check("OFF clears the Iris selection", iris.contains("shaderPack=OFF"));

            rt.menu().setOpen(false);
            ctx.clear();
            rt.renderFrame(ctx, 0);
            check("closed menu shows the instance watermark",
                    ctx.texts().contains("ONYX \u00b7 onexanetave"));
        } finally {
            rt.menu().setOpen(false);
            restoreProperty("onyx.modsDir", oldMods);
            restoreProperty("onyx.gameDir", oldGame);
            restoreProperty("onyx.configDir", oldConfig);
            restoreProperty("onyx.instanceName", oldName);
        }
    }

    private static void restoreProperty(String key, String value) {
        if (value == null) {
            System.clearProperty(key);
        } else {
            System.setProperty(key, value);
        }
    }

    private static void testThemes() {
        rt.themes().setTheme(ClientTheme.ThemeId.ONYX_PURPLE);
        rt.themes().snapToCurrent();
        ctx.clear();
        rt.renderFrame(ctx, 0);
        int purpleFill = firstFillArgb(ctx);

        rt.themes().setTheme(ClientTheme.ThemeId.ONYX_CYBER);
        rt.themes().snapToCurrent();
        ctx.clear();
        rt.renderFrame(ctx, 0);
        int cyberFill = firstFillArgb(ctx);

        check("theme switch changes actually drawn colors", purpleFill != cyberFill);

        Set<Integer> panels = new HashSet<>();
        for (ClientTheme.ThemeId theme : ClientTheme.ThemeId.values()) {
            panels.add(theme.palette().panel & 0xFFFFFF);
        }
        check("all 6 themes have distinct palettes", panels.size() == 6);

        ClientTheme.Palette a = ClientTheme.ThemeId.ONYX_PURPLE.palette();
        ClientTheme.Palette b = ClientTheme.ThemeId.ONYX_CYBER.palette();
        ClientTheme.Palette mid = a.blend(b, 0.5);
        check("palette blend interpolates", mid.accent != a.accent && mid.accent != b.accent);
        check("blend endpoints are exact", a.blend(b, 0).panel == a.panel && a.blend(b, 1).panel == b.panel);
    }

    private static void testNotifications() {
        NotificationManager nm = rt.notifications();
        nm.clear();
        long t0 = 1_000_000;
        nm.push("LowP", "low priority message", NotificationManager.Priority.LOW, 5000, t0);
        nm.push("HighP", "high priority message", NotificationManager.Priority.HIGH, 5000, t0);
        nm.push("Newest", "normal priority newer", NotificationManager.Priority.NORMAL, 5000, t0 + 10);

        List<NotificationManager.Notification> ordered = nm.activeOrdered(t0 + 10);
        check("higher priority ordered first", ordered.get(0).title.equals("HighP"));
        check("newer ordered before older within same priority", ordered.get(1).title.equals("Newest"));
        check("lowest priority last", ordered.get(2).title.equals("LowP"));

        ctx.clear();
        ClientTheme.Palette palette = ClientTheme.ThemeId.ONYX_PURPLE.palette();
        nm.render(ctx, palette, t0 + 10);
        List<String> texts = ctx.texts();
        check("render draws highest priority notification first",
                !texts.isEmpty() && texts.get(0).equals("HighP"));

        int evicted = nm.tick(t0 + 6000);
        check("expired notifications evicted", evicted == 3 && nm.count() == 0);
        check("still-expiring queue empty", nm.activeOrdered(t0 + 6000).isEmpty());

        nm.push("Short", "expires quickly", NotificationManager.Priority.NORMAL, 1000, t0);
        check("not expired before its duration", nm.count() == 1);
        nm.tick(t0 + 999);
        check("respects exact duration boundary", nm.count() == 1);
        nm.tick(t0 + 1000);
        check("expired at duration boundary", nm.count() == 0);
    }

    private static void testAutoScale() {
        PerformanceGuard guard = rt.guard();
        check(">1440 height -> 1.0", guard.screenScale(2160) == 1.0);
        check("1441 height -> 1.0", guard.screenScale(1441) == 1.0);
        check("1440 height -> 0.9", guard.screenScale(1440) == 0.9);
        check("1200 height -> 0.9", guard.screenScale(1200) == 0.9);
        check("1080 height -> 0.85", guard.screenScale(1080) == 0.85);
        check("720 height -> 0.85", guard.screenScale(720) == 0.85);

        guard.setManualScale(1.25);
        check("manual scale overrides the rule", guard.screenScale(720) == 1.25
                && guard.screenScale(2160) == 1.25);
        guard.setManualScale(null);
        check("clearing the override restores the rule", guard.screenScale(2160) == 1.0);
    }

    private static void testPerformanceGuard() {
        PerformanceGuard guard = rt.guard();

        // hidden game -> nothing drawn
        guard.setGameHiddenOverride(true);
        ctx.clear();
        rt.renderFrame(ctx, 0);
        check("no drawing while the game is hidden", ctx.ops().isEmpty());
        check("hidden skip recorded", guard.hiddenSkips() > 0);
        guard.setGameHiddenOverride(false);

        ctx.clear();
        rt.renderFrame(ctx, 0);
        int fullOps = ctx.ops().size();
        check("normal frame draws content", fullOps > 0);

        // deterministic budget guard: each clock call advances 0.1 ms
        long[] tick = {0};
        PerformanceGuard budgetGuard = new PerformanceGuard(() -> {
            tick[0] += 100_000;
            return tick[0];
        });
        budgetGuard.setFrameBudgetMillis(0.5); // 500_000 ns budget
        ClientTheme.Palette palette = rt.themes().palette(0);
        HudRenderEnv env = new HudRenderEnv(1280, 720, rt.data(), palette, rt);
        ctx.clear();
        rt.hud().renderAll(ctx, env, budgetGuard);
        budgetGuard.endFrame();
        check("budget exhausts after a few elements", budgetGuard.drawnCount() < rt.hud().count());
        check("budget skips counted", budgetGuard.budgetSkippedCount() >= 5);
        check("early elements were drawn", budgetGuard.drawnCount() >= 2);
        check("budgeted frame draws fewer ops than full frame", ctx.ops().size() < fullOps);

        // offscreen cull: element fully outside the viewport
        HudElement fps = rt.hud().byId("fps");
        double fx = fps.x();
        double fy = fps.y();
        fps.setX(1.0);
        fps.setY(0.5);
        PerformanceGuard cullGuard = new PerformanceGuard(() -> 0);
        cullGuard.setFrameBudgetMillis(Long.MAX_VALUE / 2_000_000.0);
        ctx.clear();
        rt.hud().renderAll(ctx, env, cullGuard);
        check("offscreen element culled", cullGuard.culledCount() >= 1);
        check("culling saves the draw work", !ctx.texts().contains("FPS")); // FpsHud title op
        fps.setX(fx);
        fps.setY(fy);

        // element error isolation: a throwing element must not kill the frame
        HudElement booby = new HudElement("boomy_test", "Boomy (selftest)") {
            @Override
            public void renderElement(net.onyx.client.render.RenderContext c, HudRenderEnv e) {
                throw new IllegalStateException("boom (intentional self-test)");
            }
        };
        HudManager hudManager = rt.hud();
        hudManager.register(booby);
        PerformanceGuard fresh = new PerformanceGuard(() -> 0);
        fresh.setFrameBudgetMillis(1000);
        ctx.clear();
        try {
            hudManager.renderAll(ctx, env, fresh);
            check("throwing element isolated", true);
        } catch (RuntimeException e) {
            check("throwing element isolated", false);
        }
        check("error recorded by the guard", fresh.elementErrors().contains(booby.id()));
        // disable it so later renders/tests ignore it
        booby.setEnabled(false);
    }

    private static void testServerRulesGuard() {
        rt.notifications().clear();
        ServerRulesGuard guard = rt.rulesGuard();
        rt.modules().setEnabled(guard, true);

        check("rule-sensitive list contains freelook",
                ServerRulesGuard.ruleSensitiveModules().contains("freelook"));
        check("guard flags freelook as rule-sensitive", guard.isRuleSensitive("freelook"));
        check("guard does not flag zoom", !guard.isRuleSensitive("zoom"));

        rt.modules().setEnabled(rt.modules().byId("freelook"), true);
        check("enabling freelook pushed a warning", rt.notifications().count() >= 1);

        NotificationManager.Notification warning = rt.notifications()
                .activeOrdered(System.currentTimeMillis()).get(0);
        check("warning mentions the feature", warning.message.contains("Freelook"));
        check("warning tells the user to check server rules",
                warning.message.toLowerCase().contains("server"));
        check("warning has high priority",
                warning.priority == NotificationManager.Priority.HIGH);

        rt.modules().setEnabled(rt.modules().byId("freelook"), false);
        check("guard stays enabled for future warnings", guard.isEnabled());
        rt.modules().setEnabled(guard, false);
    }

    private static void testFullSettingsRoundTrip() {
        Module zoom = rt.modules().byId("zoom");
        Module cleanMem = rt.modules().byId("clean_memory");
        HudElement fps = rt.hud().byId("fps");
        WaypointsHud waypoints = (WaypointsHud) rt.hud().byId("waypoints");

        rt.modules().setEnabled(zoom, true);
        ((BoolSetting) cleanMem.setting("suggest_gc")).set(true);
        ((SliderSetting) zoom.setting("factor")).set(7.5);
        ((ModeSetting) zoom.setting("animation")).set("instant");
        ((ColorSetting) zoom.setting("tint")).setHex("#39FF14");
        rt.themes().setTheme("ONYX_CYBER");
        rt.themes().snapToCurrent();
        rt.config().clickGuiKey = 346;
        rt.keybinds().bind(301, "zoom");
        zoom.setKeybind(301);
        waypoints.addWaypoint("home", "Home", 100, 64, -200, "#39FF14");
        fps.setOpacity(0.8);
        fps.setColorHex("#00E5FF");
        fps.setFont("BOLD");
        fps.setZOrder(5);
        fps.setScale(1.5);
        rt.editor().setActive(false);

        rt.saveAll();

        // mutate everything away to prove the restore actually restores
        rt.modules().setEnabled(zoom, false);
        ((BoolSetting) cleanMem.setting("suggest_gc")).set(false);
        ((SliderSetting) zoom.setting("factor")).set(2.0);
        ((ModeSetting) zoom.setting("animation")).set("smooth");
        ((ColorSetting) zoom.setting("tint")).setHex("#FFFFFF");
        rt.themes().setTheme("ONYX_PURPLE");
        rt.themes().snapToCurrent();
        rt.config().clickGuiKey = 344;
        rt.keybinds().clear();
        waypoints.clear();
        fps.setOpacity(1.0);
        fps.setColorHex("#A855F7");
        fps.setFont("DEFAULT");
        fps.setZOrder(20);
        fps.setScale(1.0);

        rt.loadAll();

        check("module enabled state restored", zoom.isEnabled());
        check("bool setting restored", ((BoolSetting) cleanMem.setting("suggest_gc")).get());
        check("slider setting restored", ((SliderSetting) zoom.setting("factor")).get() == 7.5);
        check("mode setting restored", ((ModeSetting) zoom.setting("animation")).get().equals("instant"));
        check("color setting restored", ((ColorSetting) zoom.setting("tint")).hex().equals("#39FF14"));
        check("theme restored", rt.themes().currentTheme() == ClientTheme.ThemeId.ONYX_CYBER);
        check("click gui key restored", rt.config().clickGuiKey == 346);
        check("keybind restored", "zoom".equals(rt.keybinds().moduleIdFor(301)));
        check("waypoints restored", waypoints.waypointCount() == 1
                && waypoints.waypoints().get(0).name().equals("Home"));
        check("element opacity restored", fps.opacity() == 0.8);
        check("element color restored", fps.colorHex().equals("#00E5FF"));
        check("element font restored", fps.font().equals("BOLD"));
        check("element z-order restored", fps.zOrder() == 5);
        check("element scale restored", fps.scale() == 1.5);

        // full-settings export/import (string level)
        String exported = rt.exportAllSettings();
        check("export parses as JSON", !Json.parseObject(exported).isEmpty());
        ((SliderSetting) zoom.setting("factor")).set(3.0);
        boolean imported = rt.importAllSettings(exported);
        check("import applies the exported document", imported
                && ((SliderSetting) zoom.setting("factor")).get() == 7.5);

        check("config file exists on disk",
                Files.exists(workDir.resolve("client-config.json")));
        check("profiles file exists on disk",
                Files.exists(workDir.resolve("hud-profiles.json")));
    }

    private static void testHonestScaffolds() {
        // VanillaRenderAdapter refuses to fake-draw while unbound
        VanillaRenderAdapter adapter = new VanillaRenderAdapter();
        check("adapter starts unbound", !adapter.isBound());
        boolean refused = false;
        try {
            adapter.context().fillRect(0, 0, 1, 1, 0xFFFFFFFF);
        } catch (IllegalStateException e) {
            refused = e.getMessage().contains("not bound") && e.getMessage().contains("game-adapter");
        }
        check("unbound adapter fails fast with honest message", refused);

        // bound adapter draws through the binding (verifiable contract)
        RecordingRenderContext recorder = new RecordingRenderContext(800, 600);
        adapter.bind(new VanillaRenderAdapter.GameRendererBinding() {
            public void fillRect(float x, float y, float w, float h, int argb) {
                recorder.fillRect(x, y, w, h, argb);
            }

            public void outlineRect(float x, float y, float w, float h, int argb, float t) {
                recorder.outlineRect(x, y, w, h, argb, t);
            }

            public void gradientRect(float x, float y, float w, float h, int top, int bottom) {
                recorder.gradientRect(x, y, w, h, top, bottom);
            }

            public void drawText(float x, float y, String text, int argb, net.onyx.client.render.FontSpec f) {
                recorder.drawText(x, y, text, argb, f);
            }

            public float textWidth(String text, net.onyx.client.render.FontSpec f) {
                return recorder.textWidth(text, f);
            }

            public void drawIconPlaceholder(float x, float y, float size, String label, int argb) {
                recorder.drawIconPlaceholder(x, y, size, label, argb);
            }

            public void pushClip(float x, float y, float w, float h) {
                recorder.pushClip(x, y, w, h);
            }

            public void popClip() {
                recorder.popClip();
            }

            public void setOpacity(float opacity) {
                recorder.setOpacity(opacity);
            }

            public float getScreenWidth() {
                return 800;
            }

            public float getScreenHeight() {
                return 600;
            }

            public void drawItemStackPlaceholder(float x, float y, float size, String label) {
                recorder.drawItemStackPlaceholder(x, y, size, label);
            }
        }, 800, 600);
        check("adapter reports bound", adapter.isBound());
        adapter.context().fillRect(1, 2, 3, 4, 0xFF112233);
        check("bound adapter forwards to the real renderer", recorder.count(
                net.onyx.client.render.RecordingRenderContext.OpType.FILL_RECT) == 1);
        adapter.unbind();
        check("unbind restores the fail-fast state", !adapter.isBound());

        // NullDataProvider answers "unknown" for everything -> HUD shows dashes
        net.onyx.client.hud.ClientDataProvider provider = rt.data();
        check("default provider is the honest null provider",
                provider instanceof net.onyx.client.hud.NullDataProvider);
        check("null provider returns null fps", provider.fps() == null);
        check("null provider returns null ping", provider.pingMs() == null);

        // Minimap states the adapter-pending contract inside the element
        ctx.clear();
        rt.hud().byId("minimap").setEnabled(true);
        rt.hud().byId("minimap").renderElement(ctx, new HudRenderEnv(1280, 720, rt.data(),
                ClientTheme.ThemeId.ONYX_PURPLE.palette(), rt));
        check("minimap honestly labels itself 'adapter pending'", ctx.hasText("adapter pending"));
        check("minimap marks synthetic data", ctx.hasText("synthetic"));
        check("minimap clips its content", ctx.clipDepth() == 0); // balanced push/pop

        // ScreenshotManager: dated path inside the instance folder, capture honestly pending
        ScreenshotManager screenshots = rt.screenshots();
        Path path = screenshots.nextScreenshotPath(LocalDateTime.of(2026, 12, 10, 22, 57, 39, 890_000_000));
        check("screenshot path is inside the instance dir",
                path.startsWith(screenshots.screenshotsDir()));
        check("screenshot name is dated", path.getFileName().toString()
                .startsWith("screenshot_2026-12-10_22-57-39-890"));
        check("no capture sink bound initially", !screenshots.hasCaptureSink());
        check("capture without adapter is empty (never fakes a file)",
                !screenshots.capture().isPresent() && screenshots.lastScreenshotPath() == null);
    }

    // =========================================================== overlay tests

    private static void testOverlayConfig() {
        net.onyx.client.overlay.OverlayConfig config = net.onyx.client.overlay.OverlayConfig
                .fromSystemProperties();
        check("overlay config defaults to enabled", config.enabled());

        check("scale parses verbatim", net.onyx.client.overlay.OverlayConfig.parseScale("2.5", 1.0) == 2.5);
        check("scale clamps high to 3.0", net.onyx.client.overlay.OverlayConfig.parseScale("9", 1.0) == 3.0);
        check("scale clamps low to 0.5", net.onyx.client.overlay.OverlayConfig.parseScale("0.1", 1.0) == 0.5);
        check("scale falls back on garbage", net.onyx.client.overlay.OverlayConfig.parseScale("bogus", 1.0) == 1.0);
        check("scale handles NaN safely", net.onyx.client.overlay.OverlayConfig.clampScale(Double.NaN) == 1.0);
        check("enabled defaults true when unset", net.onyx.client.overlay.OverlayConfig.parseEnabled(null));
        check("enabled parses explicit false", !net.onyx.client.overlay.OverlayConfig.parseEnabled("false"));

        // the self-test process must never be a real-game process for the overlay
        System.setProperty("onyx.gameMainClass", "net.minecraft.client.main.Main");
        check("selftest property blocks the real-game gate",
                !net.onyx.client.overlay.OverlayConfig.isRealGameProcess());
        check("overlay start gate closed in this process",
                !net.onyx.client.overlay.OverlayConfig.shouldStartInThisProcess());
        System.clearProperty("onyx.gameMainClass");
        check("without gameMainClass the gate stays closed",
                !net.onyx.client.overlay.OverlayConfig.shouldStartInThisProcess());

        // rect interpretation
        check("null rect sanitizes to null", net.onyx.client.overlay.OverlayConfig
                .sanitize(null, null) == null);
        check("non-positive rect sanitizes to null", net.onyx.client.overlay.OverlayConfig
                .sanitize(new Rectangle(0, 0, 0, 400), null) == null);
        Rectangle game = new Rectangle(100, 50, 800, 600);
        Rectangle clean = net.onyx.client.overlay.OverlayConfig.sanitize(game, null);
        check("sane rect survives sanitizing", clean != null && clean.width == 800 && clean.height == 600);

        // element positions relative to the window
        float[] origin = net.onyx.client.overlay.OverlayConfig.elementOrigin(game, 0.25, 0.5);
        check("relative 0.25/0.5 maps to 300/350px",
                Math.abs(origin[0] - 300f) < 0.01f && Math.abs(origin[1] - 350f) < 0.01f);
        float[] corner = net.onyx.client.overlay.OverlayConfig.elementOrigin(game, 0.0, 0.0);
        check("relative origin maps to the window origin",
                corner[0] == 100f && corner[1] == 50f);

        check("rect change detector compares components",
                net.onyx.client.overlay.OverlayConfig.rectChanged(game, new Rectangle(100, 50, 800, 601))
                        && !net.onyx.client.overlay.OverlayConfig.rectChanged(game, new Rectangle(game)));
        check("null rect change detected", net.onyx.client.overlay.OverlayConfig.rectChanged(null, game));
    }

    private static void testKeyMapping() {
        check("right shift maps to GLFW 344", net.onyx.client.input.KeyHook.mapVkToGlfw(0xA1, true) == 344);
        check("left shift maps to GLFW 340", net.onyx.client.input.KeyHook.mapVkToGlfw(0xA0, false) == 340);
        check("W maps to GLFW 87", net.onyx.client.input.KeyHook.mapVkToGlfw(0x57, false) == 87);
        check("digit 1 maps to GLFW 49", net.onyx.client.input.KeyHook.mapVkToGlfw(0x31, false) == 49);
        check("left arrow maps to GLFW 263", net.onyx.client.input.KeyHook.mapVkToGlfw(0x25, true) == 263);
        check("enter maps to GLFW 257", net.onyx.client.input.KeyHook.mapVkToGlfw(0x0D, false) == 257);
        check("escape maps to GLFW 256", net.onyx.client.input.KeyHook.mapVkToGlfw(0x1B, false) == 256);
        check("left mouse button maps to GLFW 0", net.onyx.client.input.KeyHook.mapVkToGlfw(0x01, false) == 0);
        check("F1 maps to GLFW 290", net.onyx.client.input.KeyHook.mapVkToGlfw(0x70, false) == 290);
        check("numpad 5 maps to GLFW 325", net.onyx.client.input.KeyHook.mapVkToGlfw(0x65, false) == 325);
        check("unmapped VK yields -1", net.onyx.client.input.KeyHook.mapVkToGlfw(0xFF, false) == -1);
    }

    private static void testHookedDataProvider() {
        net.onyx.client.overlay.HookedDataProvider provider = new net.onyx.client.overlay.HookedDataProvider();
        long t0 = System.currentTimeMillis();
        provider.recordClick(0, t0);
        provider.recordClick(0, t0 + 100);
        provider.recordClick(0, t0 + 200);
        provider.recordClick(1, t0 + 50);
        provider.recordClick(2, t0 + 60); // middle: tracked by no CPS source
        check("CPS counts three left clicks", provider.leftCps(t0 + 250) == 3);
        check("CPS counts one right click", provider.rightCps(t0 + 250) == 1);

        net.onyx.client.overlay.HookedDataProvider windowed = new net.onyx.client.overlay.HookedDataProvider();
        windowed.recordClick(0, t0);
        check("clicks outside the 1s window are pruned", windowed.leftCps(t0 + 1500) == 0);

        provider.recordKey(87, t0);
        check("key is down inside the hold window", provider.isKeyDown(87, t0 + 50));
        check("key is up after the hold window", !provider.isKeyDown(87, t0 + 200));

        provider.setSessionActive(true, 12345L);
        check("session marked active by hooks", provider.sessionActive()
                && provider.sessionStartMillis() == 12345L);
        provider.setSessionActive(false, 0L);
        check("session ends when the window disappears", !provider.sessionActive());

        // honest pass-through of everything the hooks cannot know
        check("no invented fps", provider.fps() == null);
        check("no invented ping", provider.pingMs() == null);
        check("no invented coordinates", provider.posX() == null);
        check("no invented armor", provider.armor() == null);
        check("no invented effects", provider.effects() == null);
        check("no invented hotbar", provider.hotbarItems() == null);
        check("no invented motd", provider.serverMotd() == null);

        // server address from the instance game log
        Path instanceRoot = workDir.resolve("instroot");
        Path logs = instanceRoot.resolve("logs");
        try {
            Files.createDirectories(logs);
            Files.write(logs.resolve("onyx-game.log"),
                    ("[12:00:00] [main/INFO]: Setting user: Steve\n"
                            + "[12:00:05] [Render thread/INFO]: Connecting to mc.example.net:25565\n"
                            + "[12:00:06] some later noise line\n")
                            .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (java.io.IOException e) {
            throw new RuntimeException("log fixture write failed", e);
        }
        net.onyx.client.overlay.HookedDataProvider logProvider =
                new net.onyx.client.overlay.HookedDataProvider(
                        net.onyx.client.hud.NullDataProvider.INSTANCE, instanceRoot);
        check("game log resolved under <instance>/logs", logProvider.gameLogFile().getParent()
                .getFileName().toString().equals("logs")
                && logProvider.gameLogFile().getFileName().toString().equals("onyx-game.log"));
        check("server address parsed from the game log",
                "mc.example.net:25565".equals(logProvider.serverAddress()));

        net.onyx.client.overlay.HookedDataProvider directLogs =
                new net.onyx.client.overlay.HookedDataProvider(null, logs);
        check("logs dir accepted directly", "mc.example.net:25565".equals(directLogs.serverAddress()));

        net.onyx.client.overlay.HookedDataProvider noLogs =
                new net.onyx.client.overlay.HookedDataProvider();
        check("without onyx.instanceLogsDir the server stays a dash", noLogs.serverAddress() == null);
    }

    private static void testMouseClickEventFlow() {
        rt.cps().clear();
        rt.keystrokes().clear();
        long now = System.currentTimeMillis();
        rt.bus().post(new net.onyx.client.event.MouseClick(0, 640, 360, true, now));
        rt.bus().post(new net.onyx.client.event.MouseClick(0, 640, 360, true, now + 10));
        rt.bus().post(new net.onyx.client.event.MouseClick(1, 640, 360, false, now + 20)); // release: not counted
        check("CPS tracker fed by the MouseClick event",
                rt.cps().leftCount(System.currentTimeMillis()) == 2);
        check("mouse release events are not counted as presses",
                rt.cps().rightCount(System.currentTimeMillis()) == 0);
        check("keystroke tracker lights up LMB", rt.keystrokes().isDown(0, now + 100));

        ctx.clear();
        rt.renderFrame(ctx, 0);
        check("CpsHud renders the real CPS over the event bus", ctx.hasText("L: 2"));

        net.onyx.client.event.MouseClick event =
                new net.onyx.client.event.MouseClick(1, 10, 20, true, 777L);
        check("MouseClick payload carries button/position/time",
                event.button() == 1 && event.screenX() == 10 && event.screenY() == 20
                        && event.down() && event.timestampMillis() == 777L);
    }

    private static void testAwtRenderContextHeadless() {
        java.awt.image.BufferedImage image =
                new java.awt.image.BufferedImage(400, 300, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D bg = image.createGraphics();
        bg.setColor(new java.awt.Color(0xFF, 0x00, 0xFF, 0xFF)); // magenta background
        bg.fillRect(0, 0, 400, 300);
        bg.dispose();

        java.awt.Graphics2D graphics = image.createGraphics();
        net.onyx.client.overlay.AwtRenderContext ctx =
                new net.onyx.client.overlay.AwtRenderContext(graphics, 400, 300);

        ctx.fillRect(20, 20, 80, 60, 0xFF00FF00);
        check("opaque fillRect lands exact pixels",
                image.getRGB(60, 50) == 0xFF00FF00);
        check("fillRect bounds respected", image.getRGB(105, 50) == 0xFFFF00FF);

        ctx.gradientRect(0, 200, 100, 50, 0xFFFF0000, 0xFF0000FF);
        int top = image.getRGB(50, 204);
        int bottom = image.getRGB(50, 246);
        check("gradient interpolates top->bottom",
                (top & 0xFF) < 0x40 && ((top >> 16) & 0xFF) > 0xC0
                        && ((bottom & 0xFF) > 0xC0) && ((bottom >> 16) & 0xFF) < 0x40);

        float width = ctx.textWidth("Hello", net.onyx.client.render.FontSpec.DEFAULT);
        check("textWidth uses real font metrics", width > 0 && width != 30.0f);

        ctx.drawText(10, 100, "ONYX", 0xFFFFFFFF, net.onyx.client.render.FontSpec.BOLD);
        boolean textPixelFound = false;
        outer:
        for (int y = 100; y < 115; y++) {
            for (int x = 10; x < 60; x++) {
                if (image.getRGB(x, y) != 0xFFFF00FF) {
                    textPixelFound = true;
                    break outer;
                }
            }
        }
        check("drawText leaves real glyph pixels on the surface", textPixelFound);

        ctx.setOpacity(0.5f);
        ctx.fillRect(150, 100, 40, 40, 0xFF00FF00);
        int blended = image.getRGB(170, 120);
        check("setOpacity alpha-blends with the surface",
                blended != 0xFF00FF00 && blended != 0xFFFF00FF
                        && ((blended >> 8) & 0xFF) > 0x40 && (blended & 0xFF) < 0xF0);
        ctx.setOpacity(1.0f);

        ctx.pushClip(0, 0, 10, 10);
        ctx.fillRect(300, 0, 50, 50, 0xFF00FF00);
        ctx.popClip();
        check("pushClip limits drawing outside the clip", image.getRGB(320, 20) == 0xFFFF00FF);

        ctx.outlineRect(240, 150, 60, 40, 0xFF00E5FF, 1.0f);
        boolean interiorUntouched = image.getRGB(270, 170) == 0xFFFF00FF;
        boolean edgeTinted = isCyanish(image.getRGB(241, 170)) || isCyanish(image.getRGB(300, 170))
                || isCyanish(image.getRGB(270, 151)) || isCyanish(image.getRGB(270, 190));
        check("outlineRect draws a real border (edge tinted, interior untouched)",
                edgeTinted && interiorUntouched);

        graphics.dispose();
    }

    /** Cyan-ish detector tolerant to antialiased stroke coverage. */
    private static boolean isCyanish(int argb) {
        return argb != 0xFFFF00FF && ((argb >> 8) & 0xFF) > 0x40;
    }

    private static void testOverlayRuntimeGates() {
        // gate 1: the self-test process never starts the overlay
        check("overlay refuses to start in a selftest process",
                !net.onyx.client.overlay.OverlayRuntime.start(rt, LOG));
        check("overlay stays inactive after the refused start",
                !net.onyx.client.overlay.OverlayRuntime.isActive());

        // gate 2 (Native Liberty): a real-game process WITHOUT JNA keeps working
        System.setProperty("onyx.gameMainClass", "selftest.VirtualGame");
        net.onyx.client.overlay.OverlayRuntime.setJnaPresentOverride(Boolean.FALSE);
        try {
            check("no-JNA start returns false cleanly",
                    !net.onyx.client.overlay.OverlayRuntime.start(rt, LOG));
        } finally {
            net.onyx.client.overlay.OverlayRuntime.setJnaPresentOverride(null);
            System.clearProperty("onyx.gameMainClass");
        }
        check("overlay stays inactive after both refused starts",
                !net.onyx.client.overlay.OverlayRuntime.isActive());
        check("no-JNA run keeps the hud registry intact", rt.hud().count() >= 18
                && rt.hud().byId("fps") != null);
        check("no-JNA run keeps the module registry intact", rt.modules().count() == 6);
        ctx.clear();
        rt.renderFrame(ctx, 0);
        check("hud content still drawn without the overlay", ctx.ops().size() > 0);

        // JNA auto-detection: both jars must be on the verify classpath
        check("JNA detected on the classpath", net.onyx.client.overlay.OverlayRuntime.isJnaPresent());
    }

    // ================================================================= harness

    private static void printBanner() {
        LOG.info(" ____   _   _  __   __  ");
        LOG.info("/ _  \\ | \\ | | \\ \\ / /  ONYX Native Client v1.0.0");
        LOG.info("| | | | |  \\| |  \\ V /   self-test over Client API + real loader API classes");
        LOG.info("| |_| | | |\\  |   | |   ");
        LOG.info(" \\____/ |_| \\_|   |_|   ");
        LOG.info("");
        LOG.info("==== ONYX Client Self Test ====");
        LOG.info("workspace: " + workDir);
        LOG.info("");
    }

    private static void run(String name, Runnable test) {
        LOG.info("--- test: " + name);
        try {
            test.run();
        } catch (Throwable t) {
            failed++;
            LOG.error("[FAIL] " + name + " (unexpected exception)", t);
        }
        LOG.info("");
    }

    private static void check(String name, boolean condition) {
        if (condition) {
            passed++;
            LOG.info("[PASS] " + name);
        } else {
            failed++;
            LOG.info("[FAIL] " + name);
        }
    }

    private static boolean rejects(Runnable action) {
        try {
            action.run();
            return false;
        } catch (IllegalArgumentException expected) {
            return true;
        }
    }

    private static int firstFillArgb(RecordingRenderContext context) {
        for (net.onyx.client.render.RecordingRenderContext.DrawOp op : context.ops()) {
            if (op.type == net.onyx.client.render.RecordingRenderContext.OpType.FILL_RECT) {
                return op.argb;
            }
        }
        return 0;
    }
}
