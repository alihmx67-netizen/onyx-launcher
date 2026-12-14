package net.onyx.client.overlay;

import net.onyx.api.event.OnKeyPress;
import net.onyx.client.event.MouseClick;
import net.onyx.client.input.GlobalInputHook;
import net.onyx.client.input.HookedMouseInput;
import net.onyx.client.perf.PerformanceGuard;
import net.onyx.client.runtime.ClientRuntime;
import net.onyx.loader.api.OnyxLogger;

import java.awt.Rectangle;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;

/**
 * Assembly of the cross-version overlay: window tracking + transparent
 * always-on-top window + global input hooks + the real client runtime.
 *
 * <p>One {@code onyx-overlay-render} daemon thread drives everything at a
 * quiet ~60 fps: it syncs the overlay bounds with the tracked game window,
 * syncs click-through with the Click GUI state, drains the hook queues
 * into the event bus (real CPS / keystrokes / GUI input) and renders the
 * full HUD through {@link AwtRenderContext} into
 * {@link ClientRuntime#renderFrame}. While the game is hidden (or the
 * window vanished) it draws one final clear frame and then parks instead
 * of burning CPU.</p>
 */
public final class OverlayRuntime {

    private static final OnyxLogger LOG = OnyxLogger.get("onyx-overlay");
    /** Input queue caps: a flood of events can never grow the memory unbounded. */
    private static final int QUEUE_CAPACITY = 512;
    /** Idle interval when the game is hidden. */
    private static final long HIDDEN_PARK_MILLIS = 100L;
    /** Grace period before a vanished window ends the session. */
    private static final long SESSION_END_GRACE_MILLIS = 10_000L;

    /** Test seam: force the JNA-availability answer (null = auto-detect). */
    private static volatile Boolean jnaPresentOverride;

    private static volatile OverlayRuntime active;

    private final ClientRuntime runtime;
    private final OverlayConfig config;
    private final GameWindowTracker tracker;
    private final OverlayWindow overlay;
    private final GlobalInputHook hooks;
    private final HookedDataProvider provider;
    private final HookedMouseInput mouseInput = new HookedMouseInput();

    private final BlockingQueue<int[]> keyQueue = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
    private final BlockingQueue<int[]> clickQueue = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
    private final AtomicBoolean running = new AtomicBoolean(false);
    private Thread renderThread;

    private boolean sessionStarted;
    private long missingSinceMillis;
    private boolean installedProvider;
    private volatile long lastFrameIntervalNanos = 16_000_000L; // ~60 fps

    private OverlayRuntime(ClientRuntime runtime, OverlayConfig config) {
        this.runtime = runtime;
        this.config = config;
        this.tracker = new GameWindowTracker();
        this.overlay = new OverlayWindow();
        this.provider = new HookedDataProvider(runtime.data(), logsDir(config));
        this.hooks = new GlobalInputHook(
                (glfw, down, now) -> {
                    if (down) {
                        keyQueue.offer(new int[]{glfw, 1});
                    }
                },
                (glfw, down, x, y, now) -> clickQueue.offer(new int[]{glfw, down ? 1 : 0, x, y}),
                null,
                overlay::hwnd);
    }

    // ----------------------------------------------------------------- start

    /**
     * Starts the overlay for the given runtime. Returns false (with an
     * explicit log line) when the process is not a real game process, the
     * property switch is off, or JNA is unavailable - the client stays
     * fully functional (registry, HUD state, self-test) without drawing.
     */
    public static synchronized boolean start(ClientRuntime runtime, OnyxLogger log) {
        if (active != null) {
            return true; // already running
        }
        if (runtime == null) {
            return false;
        }
        OnyxLogger logger = log == null ? LOG : log;
        if (!OverlayConfig.shouldStartInThisProcess()) {
            logger.info("overlay not started (real-game gate: onyx.gameMainClass="
                    + System.getProperty(OverlayConfig.GAME_MAIN_CLASS_PROPERTY)
                    + ", selftest=" + System.getProperty(OverlayConfig.SELFTEST_PROPERTY) + ")");
            return false;
        }
        OverlayConfig config = OverlayConfig.fromSystemProperties();
        if (!config.enabled()) {
            logger.info("overlay disabled by " + OverlayConfig.ENABLED_PROPERTY + "=false");
            return false;
        }
        if (!isJnaPresent()) {
            logger.warn("overlay disabled: JNA missing - the client stays fully "
                    + "functional (registry/config/HUD state) but draws nothing");
            return false;
        }
        try {
            OverlayRuntime instance = new OverlayRuntime(runtime, config);
            instance.launch();
            active = instance;
            logger.info("ONYX overlay started: " + config + ", mode=" + instance.overlay.renderMode()
                    + ", status=" + instance.overlay.status());
            return true;
        } catch (Throwable t) {
            // NoClassDefFoundError (JNA), AWT headless, anything else: never fatal
            logger.error("overlay failed to start - client continues without drawing", t);
            return false;
        }
    }

    /** Stops a running overlay (idempotent, used by the shutdown hook). */
    public static synchronized void stop() {
        OverlayRuntime instance = active;
        active = null;
        if (instance != null) {
            instance.shutdown();
            LOG.info("ONYX overlay stopped");
        }
    }

    /** Whether an overlay runtime is currently active. */
    public static boolean isActive() {
        return active != null;
    }

    /** Test seam for the "Native Liberty" path (simulate missing JNA). */
    public static void setJnaPresentOverride(Boolean present) {
        jnaPresentOverride = present;
    }

    /** JNA availability: both the core and the platform jar must be loadable. */
    public static boolean isJnaPresent() {
        Boolean override = jnaPresentOverride;
        if (override != null) {
            return override;
        }
        return OverlayRuntime.class.getResource("/com/sun/jna/Native.class") != null
                && OverlayRuntime.class.getResource("/com/sun/jna/platform/win32/User32.class") != null;
    }

    // ---------------------------------------------------------------- launch

    private void launch() {
        runtime.setDataProvider(provider);
        installedProvider = true;

        runtime.guard().setHudScaleMultiplier(config.scale());
        runtime.setScreenSize(1280f, 720f); // corrected on the first tracked frame

        // track first (captures a snapshot synchronously) so the overlay can
        // appear directly over the game window instead of flashing at (0,0)
        tracker.start();
        GameWindowTracker.WindowSnapshot initial = tracker.currentSnapshot();
        double preScale = OverlayWindow.detectDeviceScale(null);
        Rectangle initialBounds = initial != null && initial.clientRect() != null
                ? toLogical(initial.clientRect(), preScale)
                : new Rectangle(0, 0, 1280, 720);
        overlay.show(initialBounds);
        hooks.start();

        running.set(true);
        Runtime.getRuntime().addShutdownHook(new Thread(OverlayRuntime::stop, "onyx-overlay-shutdown"));
        renderThread = new Thread(this::renderLoop, "onyx-overlay-render");
        renderThread.setDaemon(true);
        renderThread.start();
    }

    private void shutdown() {
        running.set(false);
        try {
            hooks.stop();
        } catch (Throwable ignored) {
            // unhook failures on shutdown are cosmetic
        }
        try {
            tracker.stop();
        } catch (Throwable ignored) {
            // same
        }
        Thread thread = renderThread;
        renderThread = null;
        if (thread != null) {
            LockSupport.unpark(thread);
            thread.interrupt();
            try {
                thread.join(2_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        try {
            overlay.close();
        } catch (Throwable ignored) {
            // window already gone
        }
        System.clearProperty(PerformanceGuard.GAME_HIDDEN_PROPERTY);
        runtime.guard().setHudScaleMultiplier(1.0d);
        if (installedProvider) {
            runtime.setDataProvider(null); // back to NullDataProvider
        }
        if (sessionStarted) {
            sessionStarted = false;
            runtime.onGameStop(); // saves the config honestly through the normal path
        }
    }

    // ------------------------------------------------------------- render loop

    private void renderLoop() {
        long lastFrameStart = System.nanoTime();
        Rectangle lastRect = null;
        boolean clearedWhileHidden = false;
        while (running.get()) {
            try {
                GameWindowTracker.WindowSnapshot snapshot = tracker.currentSnapshot();
                boolean gameHidden = snapshot == null || !snapshot.drawable();

                if (gameHidden) {
                    System.setProperty(PerformanceGuard.GAME_HIDDEN_PROPERTY, "true");
                    if (!clearedWhileHidden) {
                        // one final transparent frame, then park (no CPU burn)
                        overlay.publishTransparentFrame();
                        clearedWhileHidden = true;
                    }
                    noteWindowMissing(snapshot);
                    parkNanos(TimeUnit.MILLISECONDS.toNanos(HIDDEN_PARK_MILLIS));
                    continue;
                }
                clearedWhileHidden = false;
                System.setProperty(PerformanceGuard.GAME_HIDDEN_PROPERTY, "false");
                noteWindowPresent(snapshot);

                lastFrameStart = System.nanoTime();
                Rectangle clientRect = snapshot.clientRect();
                if (OverlayConfig.rectChanged(clientRect, lastRect)) {
                    lastRect = new Rectangle(clientRect);
                    overlay.setBounds(toLogical(clientRect, overlay.deviceScale()));
                    // the render space is the physical client area (1:1 with
                    // the window's pixels) so HUD percentages, Click GUI
                    // layout and hook mouse coordinates share one space
                    runtime.setScreenSize(clientRect.width, clientRect.height);
                }

                syncClickThrough();
                drainInputQueues();
                updateMouseInput(snapshot);

                if (runtime.menu().isOpen()) {
                    runtime.menu().handleMouse(mouseInput, clientRect.width, clientRect.height);
                } else if (runtime.editor().isActive()) {
                    runtime.editor().handleMouse(mouseInput, clientRect.width, clientRect.height);
                } else if (runtime.gui().isOpen()) {
                    runtime.gui().handleMouse(mouseInput);
                }

                overlay.renderFrame(this::renderOneFrame);

                // Interactive UI needs 60 fps; a passive HUD repaints at 30 fps
                // to keep the transparent overlay cheap and protect game fps.
                boolean interactive = runtime.menu().isOpen()
                        || runtime.gui().isOpen()
                        || runtime.editor().isActive();
                long target = TimeUnit.MILLISECONDS.toNanos(interactive ? 16 : 33);
                long frameNanos = System.nanoTime() - lastFrameStart;
                if (frameNanos > target) {
                    lastFrameIntervalNanos = Math.min(50_000_000L, frameNanos + 2_000_000L);
                } else {
                    lastFrameIntervalNanos = target;
                }
                parkNanos(Math.max(1_000_000L, lastFrameIntervalNanos - frameNanos));
            } catch (Throwable t) {
                LOG.error("overlay frame error (continuing)", t);
                parkNanos(TimeUnit.MILLISECONDS.toNanos(250));
            }
        }
    }

    /** One full client frame into the overlay's render buffer. */
    private void renderOneFrame(AwtRenderContext context, int width, int height) {
        runtime.renderFrame(context, System.nanoTime());
    }

    private void syncClickThrough() {
        boolean interactive = runtime.menu().isOpen()
                || runtime.gui().isOpen()
                || runtime.editor().isActive();
        if (overlay.isClickThrough() == interactive) {
            // interactive -> not click-through; closed -> click-through
            overlay.setClickThrough(!interactive);
        }
    }

    // ------------------------------------------------------------- input drain

    private void drainInputQueues() {
        int[] key;
        while ((key = keyQueue.poll()) != null) {
            int glfw = key[0];
            long now = System.currentTimeMillis();
            provider.recordKey(glfw, now);
            runtime.bus().post(new OnKeyPress(glfw));
        }
        int[] click;
        while ((click = clickQueue.poll()) != null) {
            int glfw = click[0];
            boolean down = click[1] == 1;
            long now = System.currentTimeMillis();
            if (down) {
                provider.recordClick(glfw, now);
            }
            runtime.bus().post(new MouseClick(glfw, click[2], click[3], down, now));
        }
    }

    /** Converts hook screen coordinates into overlay-client (physical) coordinates. */
    private void updateMouseInput(GameWindowTracker.WindowSnapshot snapshot) {
        Rectangle client = snapshot.clientRect();
        int screenX = hooks.mouseHook().screenX();
        int screenY = hooks.mouseHook().screenY();
        float x = (float) (screenX - client.x);
        float y = (float) (screenY - client.y);
        x = Math.max(0f, Math.min(client.width, x));
        y = Math.max(0f, Math.min(client.height, y));
        mouseInput.update(x, y, hooks.mouseHook().leftDown(), hooks.mouseHook().rightDown(),
                hooks.mouseHook().drainWheelDelta());
    }

    // ---------------------------------------------------------------- session

    private void noteWindowPresent(GameWindowTracker.WindowSnapshot snapshot) {
        missingSinceMillis = 0L;
        if (!sessionStarted) {
            sessionStarted = true;
            long now = System.currentTimeMillis();
            provider.setSessionActive(true, now);
            runtime.onGameStart();
            LOG.info("overlay session started over window \"" + snapshot.title() + "\" "
                    + snapshot.clientRect());
        }
    }

    private void noteWindowMissing(GameWindowTracker.WindowSnapshot snapshot) {
        if (!sessionStarted) {
            return;
        }
        long now = System.currentTimeMillis();
        if (missingSinceMillis == 0L) {
            missingSinceMillis = now;
            return;
        }
        if (now - missingSinceMillis >= SESSION_END_GRACE_MILLIS) {
            sessionStarted = false;
            missingSinceMillis = 0L;
            provider.setSessionActive(false, 0L);
            runtime.onGameStop();
            LOG.info("overlay session ended (game window gone)");
        }
    }

    // ----------------------------------------------------------------- helpers

    private static void parkNanos(long nanos) {
        if (nanos > 0) {
            LockSupport.parkNanos(nanos);
        }
    }

    /** Physical screen rect -> logical AWT rect (device scale aware). */
    static Rectangle toLogical(Rectangle physical, double scale) {
        if (physical == null || scale <= 0.01 || scale == 1.0d) {
            return physical == null ? null : new Rectangle(physical);
        }
        return new Rectangle(
                (int) Math.round(physical.x / scale),
                (int) Math.round(physical.y / scale),
                (int) Math.round(physical.width / scale),
                (int) Math.round(physical.height / scale));
    }

    private static java.nio.file.Path logsDir(OverlayConfig config) {
        String raw = config.instanceLogsDir();
        return raw == null || raw.trim().isEmpty() ? null : java.nio.file.Paths.get(raw);
    }

    /** The active instance (diagnostics), or null. */
    public static OverlayRuntime activeInstance() {
        return active;
    }

    public OverlayWindow window() {
        return overlay;
    }

    public GameWindowTracker tracker() {
        return tracker;
    }

    public HookedDataProvider provider() {
        return provider;
    }

    public GlobalInputHook hooks() {
        return hooks;
    }
}
