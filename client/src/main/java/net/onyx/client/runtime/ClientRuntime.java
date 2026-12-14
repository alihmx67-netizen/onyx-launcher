package net.onyx.client.runtime;

import net.onyx.api.OnyxApi;
import net.onyx.api.event.EventBus;
import net.onyx.api.event.OnClientTick;
import net.onyx.api.event.OnGameStart;
import net.onyx.api.event.OnGameStop;
import net.onyx.api.event.OnKeyPress;
import net.onyx.api.event.OnRender;
import net.onyx.client.capture.ScreenshotManager;
import net.onyx.client.config.ClientConfig;
import net.onyx.client.editor.HudEditor;
import net.onyx.client.editor.HudProfileStore;
import net.onyx.client.event.MouseClick;
import net.onyx.client.gui.ClickGui;
import net.onyx.client.gui.InGameMenu;
import net.onyx.client.gui.KeybindManager;
import net.onyx.client.hud.HudElement;
import net.onyx.client.hud.HudManager;
import net.onyx.client.hud.HudRenderEnv;
import net.onyx.client.hud.NullDataProvider;
import net.onyx.client.hud.element.ArmorStatusHud;
import net.onyx.client.hud.element.CoordinatesHud;
import net.onyx.client.hud.element.CpuHud;
import net.onyx.client.hud.element.CpsHud;
import net.onyx.client.hud.element.CustomCrosshairHud;
import net.onyx.client.hud.element.DirectionHud;
import net.onyx.client.hud.element.FpsHud;
import net.onyx.client.hud.element.GpuHud;
import net.onyx.client.hud.element.HotbarHud;
import net.onyx.client.hud.element.KeystrokesHud;
import net.onyx.client.hud.element.MemoryHud;
import net.onyx.client.hud.element.MinimapHud;
import net.onyx.client.hud.element.PingHud;
import net.onyx.client.hud.element.PerformanceMonitorHud;
import net.onyx.client.hud.element.PotionEffectsHud;
import net.onyx.client.hud.element.ServerInfoHud;
import net.onyx.client.hud.element.SessionInfoHud;
import net.onyx.client.hud.element.WaypointsHud;
import net.onyx.client.module.Module;
import net.onyx.client.module.ModuleCategory;
import net.onyx.client.module.ModuleManager;
import net.onyx.client.module.ModuleToggledEvent;
import net.onyx.client.module.builtin.CleanMemoryModule;
import net.onyx.client.module.builtin.ClientDebugModule;
import net.onyx.client.module.builtin.FreelookModule;
import net.onyx.client.module.builtin.ServerRulesGuard;
import net.onyx.client.module.builtin.ZoomModule;
import net.onyx.client.notify.NotificationManager;
import net.onyx.client.perf.PerformanceGuard;
import net.onyx.client.render.RenderContext;
import net.onyx.client.theme.ClientTheme;
import net.onyx.client.tracking.CpsTracker;
import net.onyx.client.tracking.KeystrokeTracker;
import net.onyx.client.util.Json;
import net.onyx.loader.api.OnyxLogger;
import net.onyx.loader.api.Priority;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The client's central runtime: builds every manager, subscribes the event
 * listeners and provides the render/save entry points.
 *
 * <p>Runs in two modes with the exact same code:
 * <ul>
 *   <li>under the ONYX loader, wired to {@code OnyxApi.getEventBus()} by
 *       {@code OnyxClientMod}, and</li>
 *   <li>standalone (self-test, tooling) with an injected bus and config
 *       directory.</li>
 * </ul></p>
 */
public final class ClientRuntime {

    private final EventBus bus;
    private final Path configDir;
    private final OnyxLogger log;

    private final ModuleManager modules;
    private final HudManager hud = new HudManager();
    private final HudEditor editor;
    private final KeybindManager keybinds = new KeybindManager();
    private final ClientTheme themes = new ClientTheme();
    private final NotificationManager notifications = new NotificationManager();
    private final ScreenshotManager screenshots;
    private final PerformanceGuard guard = new PerformanceGuard();
    private final CpsTracker cps = new CpsTracker();
    private final KeystrokeTracker keystrokes = new KeystrokeTracker();
    private final ClientConfig config;
    private final HudProfileStore profiles;
    private final ClickGui gui;
    private final InGameMenu menu;

    private volatile ClientDataProviderHolder dataHolder = new ClientDataProviderHolder();
    private volatile long sessionStartMillis;
    private volatile boolean sessionActive;
    private volatile float screenWidth = 1280.0f;
    private volatile float screenHeight = 720.0f;
    private volatile java.util.function.Supplier<RenderContext> renderContextSupplier = () -> null;

    private ServerRulesGuard rulesGuard;
    private net.onyx.client.module.builtin.ScreenshotToolModule screenshotTool;

    /** Small holder so the provider reference stays effectively immutable. */
    private static final class ClientDataProviderHolder {
        net.onyx.client.hud.ClientDataProvider provider = NullDataProvider.INSTANCE;
    }

    public ClientRuntime(EventBus bus, Path configDir, OnyxLogger log) {
        this.bus = bus;
        this.configDir = configDir == null ? java.nio.file.Paths.get(".") : configDir;
        this.log = log == null ? OnyxLogger.get("onyx-client") : log;
        this.modules = new ModuleManager(bus);
        this.editor = new HudEditor(hud, guard);
        this.screenshots = new ScreenshotManager(this.configDir);
        this.config = new ClientConfig(this.configDir);
        this.profiles = new HudProfileStore(this.configDir);
        this.gui = new ClickGui(this);
        this.menu = new InGameMenu(this);

        registerDefaultHudElements();
        registerDefaultModules();
        wireBuiltinModules();
        subscribe();
        loadAll();
    }

    // -------------------------------------------------------------- setup

    private void registerDefaultHudElements() {
        registerHud(new FpsHud(), 0.02, 0.02);
        registerHud(new CpsHud(), 0.02, 0.06);
        registerHud(new PingHud(), 0.02, 0.10);
        registerHud(new CoordinatesHud(), 0.02, 0.14);
        registerHud(new DirectionHud(), 0.02, 0.175);
        registerHud(new KeystrokesHud(), 0.90, 0.60);
        registerHud(new ArmorStatusHud(), 0.90, 0.50);
        registerHud(new PotionEffectsHud(), 0.90, 0.30);
        registerHud(new MemoryHud(), 0.02, 0.70);
        registerHud(new CpuHud(), 0.02, 0.745);
        registerHud(new GpuHud(), 0.02, 0.79);
        registerHud(new SessionInfoHud(), 0.85, 0.02);
        registerHud(new ServerInfoHud(), 0.85, 0.08);
        registerHud(new WaypointsHud(), 0.22, 0.02);
        registerHud(new MinimapHud(), 0.86, 0.80);
        registerHud(new CustomCrosshairHud(), 0.495, 0.495);
        registerHud(new HotbarHud(), 0.31, 0.92);
        registerHud(new PerformanceMonitorHud(), 0.75, 0.02);
    }

    private void registerHud(HudElement element, double x, double y) {
        element.setX(x);
        element.setY(y);
        hud.register(element);
    }

    private void registerDefaultModules() {
        modules.register(new FreelookModule());
        modules.register(new ZoomModule());
        modules.register(new CleanMemoryModule());
        rulesGuard = new ServerRulesGuard();
        modules.register(rulesGuard);
        screenshotTool = new net.onyx.client.module.builtin.ScreenshotToolModule();
        modules.register(screenshotTool);
        modules.register(new ClientDebugModule());
    }

    private void wireBuiltinModules() {
        rulesGuard.bindNotifications(notifications);
        screenshotTool.bind(screenshots, notifications);
    }

    private void subscribe() {
        bus.subscribe(OnKeyPress.class, Priority.NORMAL, event -> handleKeyPress(event.keyCode()));
        // Live mouse clicks from the overlay's global hook (net.onyx.client.event,
        // client-side event) feed the same trackers the game-adapter OnKeyPress
        // events feed in-engine: real CPS + KeystrokesHud LMB/RMB highlight.
        // Only real presses count - releases never do.
        bus.subscribe(MouseClick.class, Priority.NORMAL, event -> {
            if (!event.down()) {
                return;
            }
            long now = event.timestampMillis();
            cps.press(event.button(), now);
            keystrokes.press(event.button(), now);
        });
        bus.subscribe(OnRender.class, Priority.NORMAL, event -> renderFrame(renderContextSupplier.get(),
                event.frameTimeNanos()));
        bus.subscribe(OnClientTick.class, Priority.NORMAL, event -> tick());
        bus.subscribe(OnGameStart.class, Priority.NORMAL, event -> onGameStart());
        bus.subscribe(OnGameStop.class, Priority.NORMAL, event -> onGameStop());
        bus.subscribe(ModuleToggledEvent.class, Priority.LOW, event -> rulesGuard.onModuleToggled(event));
    }

    // ------------------------------------------------------------- accessors

    public EventBus bus() {
        return bus;
    }

    public ModuleManager modules() {
        return modules;
    }

    public HudManager hud() {
        return hud;
    }

    public HudEditor editor() {
        return editor;
    }

    public KeybindManager keybinds() {
        return keybinds;
    }

    public ClientTheme themes() {
        return themes;
    }

    public NotificationManager notifications() {
        return notifications;
    }

    public ScreenshotManager screenshots() {
        return screenshots;
    }

    public PerformanceGuard guard() {
        return guard;
    }

    public CpsTracker cps() {
        return cps;
    }

    public KeystrokeTracker keystrokes() {
        return keystrokes;
    }

    public ClickGui gui() {
        return gui;
    }

    /** Minecraft-style in-game ONYX menu (Mod Menu / Shaders). */
    public InGameMenu menu() {
        return menu;
    }

    public ClientConfig config() {
        return config;
    }

    public HudProfileStore profiles() {
        return profiles;
    }

    public Path configDir() {
        return configDir;
    }

    public OnyxLogger logger() {
        return log;
    }

    public ServerRulesGuard rulesGuard() {
        return rulesGuard;
    }

    public net.onyx.client.module.builtin.ScreenshotToolModule screenshotTool() {
        return screenshotTool;
    }

    public net.onyx.client.hud.ClientDataProvider data() {
        return dataHolder.provider;
    }

    public void setDataProvider(net.onyx.client.hud.ClientDataProvider provider) {
        dataHolder.provider = provider == null ? NullDataProvider.INSTANCE : provider;
    }

    /**
     * Installs the render-context source used by the {@code OnRender}
     * listener. The game adapter binds this to the VanillaRenderAdapter
     * once real rendering is available; the supplier returns {@code null}
     * until then and frames are skipped with an honest note.
     */
    public void setRenderContextSupplier(java.util.function.Supplier<RenderContext> supplier) {
        this.renderContextSupplier = supplier == null ? () -> null : supplier;
    }

    public java.util.function.Supplier<RenderContext> renderContextSupplier() {
        return renderContextSupplier;
    }

    public void setScreenSize(float width, float height) {
        if (width > 0 && height > 0) {
            this.screenWidth = width;
            this.screenHeight = height;
        }
    }

    public float screenWidth() {
        return screenWidth;
    }

    public float screenHeight() {
        return screenHeight;
    }

    public boolean sessionActive() {
        return sessionActive;
    }

    public long sessionStartMillis() {
        return sessionStartMillis;
    }

    // ------------------------------------------------------------ lifecycle

    /** Fired from {@code OnGameStart}. */
    public void onGameStart() {
        sessionActive = true;
        sessionStartMillis = System.currentTimeMillis();
        log.info("game session started - HUD and client features are live (data provider: "
                + dataHolder.provider.getClass().getSimpleName() + ")");
    }

    /** Fired from {@code OnGameStop}. */
    public void onGameStop() {
        sessionActive = false;
        log.info("game session ended");
        saveAll();
    }

    /** Periodic maintenance (client tick). */
    public void tick() {
        notifications.tick(System.currentTimeMillis());
        cps.tick(System.currentTimeMillis());
    }

    // ------------------------------------------------------------ key input

    /** Handles a key press exactly like the bus listener does. */
    public void handleKeyPress(int keyCode) {
        long now = System.currentTimeMillis();

        if (menu.isOpen()) {
            if (menu.handleKeyPress(keyCode)) {
                return; // menu consumed the key (ESC/back/M/S)
            }
            if (keyCode == config.clickGuiKey) {
                menu.setOpen(false);
                return;
            }
        }

        if (gui.isOpen() && gui.handleKeyPress(keyCode)) {
            return; // GUI capture consumed the key
        }

        cps.press(keyCode, now);
        keystrokes.press(keyCode, now);

        String boundModule = keybinds.moduleIdFor(keyCode);
        if (boundModule != null) {
            Module module = modules.byId(boundModule);
            if (module != null) {
                modules.toggle(module);
                return;
            }
        }

        if (keyCode == config.clickGuiKey) {
            // The Minecraft-style menu is the primary in-game UI; the old
            // module Click GUI stays available to tooling/tests only.
            menu.toggleOpen();
        }
    }

    // -------------------------------------------------------------- rendering

    /**
     * Renders one full frame (HUD, editor overlay, GUI, notifications) into
     * the given context. {@code ctx == null} means "no renderer available
     * yet" (the real adapter will pass the bound context later): the frame
     * is skipped with an honest note, nothing is drawn.
     */
    public void renderFrame(RenderContext ctx, long frameTimeNanos) {
        guard.beginFrame();
        try {
            if (ctx == null || guard.gameHidden()) {
                guard.noteHiddenSkip();
                return;
            }
            long now = System.currentTimeMillis();
            ClientTheme.Palette palette = themes.palette(now);
            HudRenderEnv env = new HudRenderEnv(ctx.getScreenWidth(), ctx.getScreenHeight(),
                    dataHolder.provider, palette, this);
            hud.renderAll(ctx, env, guard);
            if (editor.isActive()) {
                editor.renderOverlay(ctx, palette);
            }
            if (gui.isOpen()) {
                gui.render(ctx, palette);
            }
            notifications.tick(now);
            notifications.render(ctx, palette, now);
            if (menu.isOpen()) {
                menu.render(ctx, palette);
            } else {
                menu.renderWatermark(ctx, palette);
            }
        } finally {
            guard.endFrame();
        }
    }

    // ------------------------------------------------------------ persistence

    /** Saves the client config + HUD profiles (captures the live HUD layout into the active profile). */
    public void saveAll() {
        try {
            config.theme = themes.currentTheme().name();
            config.keybinds = keybindSnapshot();
            profiles.captureProfile(config.activeHudProfile, hud);
            config.save(modules);
            profiles.save();
        } catch (IOException e) {
            throw new UncheckedIOException("saving client config failed", e);
        }
    }

    private Map<String, String> keybindSnapshot() {
        Map<String, String> snapshot = new LinkedHashMap<>();
        for (Map.Entry<Integer, String> entry : keybinds.snapshot().entrySet()) {
            snapshot.put(String.valueOf(entry.getKey()), entry.getValue());
        }
        return snapshot;
    }

    /** Loads config + profiles; missing files keep current state. */
    public void loadAll() {
        try {
            boolean existed = config.load(modules);
            profiles.load();
            if (existed) {
                themes.fromJson(Json.obj("theme", config.theme));
                guard.setManualScale(config.manualScale);
                guard.setFrameBudgetMillis(config.hudBudgetMillis);
                keybinds.fromJson(keybindMapFromConfig());
                for (Map.Entry<Integer, String> entry : keybinds.snapshot().entrySet()) {
                    Module module = modules.byId(entry.getValue());
                    if (module != null) {
                        module.setKeybind(entry.getKey());
                    }
                }
                if (profiles.profileNames().contains(config.activeHudProfile)) {
                    profiles.setActiveProfile(config.activeHudProfile);
                    profiles.applyProfile(config.activeHudProfile, hud);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("loading client config failed", e);
        }
    }

    private Map<String, Object> keybindMapFromConfig() {
        Map<String, Object> map = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : config.keybinds.entrySet()) {
            map.put(entry.getKey(), entry.getValue());
        }
        return map;
    }

    // ------------------------------------------------- full settings import/export

    /**
     * Exports the complete client settings (config + HUD profiles) as a
     * JSON string. Clipboard/file integration is provided by the game
     * adapter; the API-level contract is this string.
     */
    public String exportAllSettings() {
        Map<String, Object> root = Json.obj(
                "onyxClientSettings", 1,
                "client-config", config.toJson(modules),
                "hud-profiles", profiles.toMap());
        String json = Json.writePretty(root);
        log.info("client settings exported (" + json.length() + " chars)");
        return json;
    }

    /**
     * Imports a previously exported settings string and applies it.
     *
     * @return true when the document was applied
     */
    public boolean importAllSettings(String json) {
        return importAllSettingsFromJson(json);
    }

    /** Overload used by the GUI footer button (reads the adapter clipboard later). */
    public boolean importAllSettings() {
        log.warn("import from clipboard requires the game-adapter layer - "
                + "use importAllSettings(String json) at the API level");
        return false;
    }

    private boolean importAllSettingsFromJson(String json) {
        if (json == null || json.trim().isEmpty()) {
            return false;
        }
        try {
            Map<String, Object> root = Json.parseObject(json);
            if (!root.containsKey("client-config")) {
                log.warn("import rejected: not an ONYX client settings export");
                return false;
            }
            Map<String, Object> configJson = Json.getMap(root, "client-config");
            config.apply(configJson, modules);
            profiles.restoreFrom(Json.getMap(root, "hud-profiles"));
            config.save(modules);
            profiles.save();
            // apply immediately
            themes.fromJson(Json.obj("theme", config.theme));
            guard.setManualScale(config.manualScale);
            guard.setFrameBudgetMillis(config.hudBudgetMillis);
            keybinds.fromJson(keybindMapFromConfig());
            hud.fromJson(Json.getMap(configJson, "hud"));
            if (profiles.profileNames().contains(config.activeHudProfile)) {
                profiles.setActiveProfile(config.activeHudProfile);
                profiles.applyProfile(config.activeHudProfile, hud);
            }
            log.info("client settings imported and applied");
            return true;
        } catch (java.io.IOException e) {
            log.warn("settings import failed (I/O): " + e.getMessage());
            return false;
        } catch (RuntimeException e) {
            log.warn("settings import failed: " + e.getMessage());
            return false;
        }
    }

    // -------------------------------------------------------------- standalone

    /**
     * Creates a runtime for tests/tools: injected bus, temp config dir.
     * Under the loader use {@code OnyxClientMod} instead.
     */
    public static ClientRuntime standalone(Path configDir, EventBus bus, OnyxLogger log) {
        return new ClientRuntime(bus, configDir, log);
    }

    /** Creates a runtime wired to the installed loader API (used by the mod entrypoint). */
    public static ClientRuntime forMod(Path configDir, OnyxLogger log) {
        return new ClientRuntime(OnyxApi.getEventBus(), configDir, log);
    }
}
