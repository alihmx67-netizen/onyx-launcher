package net.onyx.client;

import net.onyx.api.OnyxApi;
import net.onyx.loader.api.ModEnvironment;
import net.onyx.loader.api.OnyxMod;
import net.onyx.loader.api.OnyxModInitializer;

/**
 * ONYX Native Client - official client mod entrypoint.
 *
 * <p>Registered in {@code onyx.mod.json} for the {@code main} and
 * {@code client} entrypoints. On initialization it:
 * <ol>
 *   <li>builds the {@link net.onyx.client.runtime.ClientRuntime} (HUD
 *       elements, modules, Click GUI, themes, notifications, guard...),</li>
 *   <li>loads the saved configuration,</li>
 *   <li>registers the {@code /onyxclient} command and</li>
 *   <li>hands rendering over to the {@link net.onyx.client.render.VanillaRenderAdapter}
 *       as soon as the game-adapter layer binds a real renderer.</li>
 * </ol></p>
 *
 * <p><b>Honest status:</b> all functionality works at the Client API level
 * (state, logic, config, self-test). Drawing inside the Minecraft window
 * and live game data (FPS/ping/...) require the game-adapter layer -
 * documented as a later phase in the client README.</p>
 */
public final class OnyxClientMod implements OnyxModInitializer {

    private static volatile OnyxClientMod instance;
    private static volatile net.onyx.client.runtime.ClientRuntime runtime;

    private final net.onyx.client.render.VanillaRenderAdapter vanillaAdapter =
            new net.onyx.client.render.VanillaRenderAdapter();

    @Override
    public void onInitialize(OnyxMod mod) {
        if (mod.environment() != ModEnvironment.CLIENT) {
            mod.logger().warn("onyx_client is a client mod - skipping initialization on "
                    + mod.environment());
            return;
        }
        if (instance != null) {
            mod.logger().warn("onyx_client already initialized - ignoring second entrypoint call");
            return;
        }
        instance = this;

        mod.logger().info("ONYX Native Client v" + mod.version() + " initializing (loader API wired)");

        runtime = net.onyx.client.runtime.ClientRuntime.forMod(
                mod.configDir().root(), mod.logger());
        // The runtime itself subscribes OnKeyPress/OnRender/OnClientTick/
        // OnGameStart/OnGameStop on the loader bus (single subscription each).
        // The OnRender listener draws only once the game-adapter layer binds a
        // real renderer; until then frames are skipped with an honest note.
        runtime.setRenderContextSupplier(() ->
                vanillaAdapter.isBound() ? vanillaAdapter.context() : null);

        OnyxApi.getCommands().register("onyxclient", args -> clientStatus());

        // Cross-version overlay: in a real game process (launcher sets
        // -Donyx.gameMainClass) the client draws over the game window through
        // a native always-on-top AWT overlay + global JNA input hooks. It
        // self-disables with a clear warning when JNA is missing (Native
        // Liberty) and never starts in self-test/tooling processes.
        if (net.onyx.client.overlay.OverlayRuntime.start(runtime, mod.logger())) {
            mod.logger().info("ONYX overlay active - drawing over the game window "
                    + "(cross-version, no in-engine hook)");
        }

        runtime.saveAll(); // write a fresh, complete config on first start
        mod.logger().info("ONYX Native Client ready - " + runtime.modules().count()
                + " modules, " + runtime.hud().count() + " HUD elements. Press Right Shift (default) "
                + "to open the Minecraft-style menu (Mod Menu / Shaders).");
    }

    /** Status text for the /onyxclient command. */
    private static String clientStatus() {
        net.onyx.client.runtime.ClientRuntime current = runtime;
        if (current == null) {
            return "onyx_client is not initialized";
        }
        return "ONYX Client v1.0.0 - modules: " + current.modules().count()
                + " (enabled: " + current.modules().all().stream().filter(m -> m.isEnabled()).count()
                + "), hud elements: " + current.hud().count()
                + ", theme: " + current.themes().currentTheme()
                + ", renderer: " + (instance != null && instance.vanillaAdapter.isBound()
                ? "bound" : "adapter pending")
                + ", overlay: " + (net.onyx.client.overlay.OverlayRuntime.isActive()
                ? "active" : "off");
    }

    /** The initialized entrypoint, or {@code null} before initialization. */
    public static OnyxClientMod get() {
        return instance;
    }

    /** The client runtime, or {@code null} before initialization. */
    public static net.onyx.client.runtime.ClientRuntime clientRuntime() {
        return runtime;
    }
}
