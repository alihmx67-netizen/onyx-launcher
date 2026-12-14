package net.onyx.client.overlay;

import net.onyx.client.event.SimpleEventBus;
import net.onyx.client.input.GlobalInputHook;
import net.onyx.client.overlay.GameWindowTracker.WindowSnapshot;
import net.onyx.client.runtime.ClientRuntime;
import net.onyx.loader.api.OnyxLogger;
import java.awt.Color;
import java.awt.Frame;
import java.awt.Rectangle;
import java.nio.file.Files;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

/**
 * Smoke test of the ONYX overlay on a real Windows desktop - no Minecraft
 * required. It proves the native pieces actually work:
 *
 * <ol>
 *   <li>finds a target window (Notepad if open, otherwise a demo
 *       {@link Frame} created in-process),</li>
 *   <li>shows the transparent always-on-top overlay over it,</li>
 *   <li>draws the real client HUD (18 elements + notifications) for ~8
 *       seconds through {@link AwtRenderContext} + {@code renderFrame},</li>
 *   <li>verifies drawn pixels with a GDI screen probe,</li>
 *   <li>toggles click-through both ways and prints the window rect,</li>
 *   <li>starts/stops the global input hooks and unhooks cleanly.</li>
 * </ol>
 *
 * <p>Run (from the onyx-launcher root, after verify-client.ps1):</p>
 * <pre>
 * java -cp "client\build\classes;loader\build\selftest\classes;client\deps\api-classes;
 *           client\libs\jna-5.14.0.jar;client\libs\jna-platform-5.14.0.jar"
 *      net.onyx.client.overlay.OverlaySmokeTest
 * </pre>
 */
public final class OverlaySmokeTest {

    private static final OnyxLogger LOG = OnyxLogger.get("onyx-overlay-smoke");
    private static final long RUN_MILLIS = 8_000L;

    public static void main(String[] args) throws Exception {
        LOG.info("==== ONYX Overlay Smoke Test ====");

        boolean failed = false;

        if (java.awt.GraphicsEnvironment.isHeadless()) {
            LOG.error("[FAIL] headless environment - the smoke test needs a desktop session");
            System.exit(1);
            return;
        }
        if (!OverlayRuntime.isJnaPresent()) {
            LOG.error("[FAIL] JNA not on the classpath - add client\\libs\\jna-*.jar");
            System.exit(1);
            return;
        }

        // ---------------------------------------------------------- 1. target
        WindowSnapshot target = findTargetWindow();
        Frame demoTarget = null;
        if (target == null) {
            LOG.info("no Notepad window found - creating an in-process demo target frame");
            demoTarget = createDemoTarget();
            target = awaitDemoTargetRect();
        }
        if (target == null || target.clientRect() == null) {
            LOG.error("[FAIL] no drawable target window");
            System.exit(1);
            return;
        }
        LOG.info("[OK] target window: \"" + target.title() + "\" hwnd=0x"
                + Long.toHexString(target.hwnd()) + " rect=" + target.clientRect());

        // ---------------------------------------------------------- 2. runtime
        java.nio.file.Path workDir = Files.createTempDirectory("onyx-overlay-smoke");
        ClientRuntime runtime = ClientRuntime.standalone(workDir, new SimpleEventBus(),
                OnyxLogger.get("onyx-overlay-smoke"));
        runtime.guard().setFrameBudgetMillis(50.0); // real on-screen render: generous budget
        HookedDataProvider provider = new HookedDataProvider();
        runtime.setDataProvider(provider);

        // ---------------------------------------------------------- 3. overlay
        OverlayWindow overlay = new OverlayWindow();
        // use the real device scale for the initial bounds (show() refines it)
        double initialScale = OverlayWindow.detectDeviceScale(null);
        overlay.show(OverlayRuntime.toLogical(target.clientRect(), initialScale));
        LOG.info("[OK] overlay shown: hwnd=0x" + Long.toHexString(overlay.hwnd())
                + ", mode=" + overlay.renderMode() + " (" + overlay.status() + ")"
                + ", clickThrough=" + overlay.isClickThrough()
                + ", deviceScale=" + overlay.deviceScale());
        failed |= overlay.hwnd() == 0L;

        // ---------------------------------------------------------- 4. hooks
        AtomicInteger keyCount = new AtomicInteger();
        AtomicInteger clickCount = new AtomicInteger();
        GlobalInputHook hooks = new GlobalInputHook(
                (glfw, down, now) -> {
                    if (down) {
                        keyCount.incrementAndGet();
                    }
                },
                (glfw, down, x, y, now) -> {
                    if (down) {
                        clickCount.incrementAndGet();
                    }
                },
                null,
                overlay::hwnd);
        hooks.start();
        LOG.info("[OK] input hooks running: " + hooks.isRunning()
                + " (keyboard ll + mouse ll, pass-through only)");
        failed |= !hooks.isRunning();

        // ---------------------------------------------------------- 5. render loop
        long deadline = System.currentTimeMillis() + RUN_MILLIS;
        Rectangle lastRect = null;
        Rectangle lastLogical = null;
        boolean guiWasOpened = false;
        boolean guiWasClosedAgain = false;
        int probeColor = -1;
        int backgroundSample = -1;
        int drawnProbePixels = -1;
        long frameCount = 0;

        while (System.currentTimeMillis() < deadline) {
            long frameStart = System.nanoTime();
            long now = System.currentTimeMillis();
            long elapsed = RUN_MILLIS - (deadline - now);

            WindowSnapshot live = liveRect(target, demoTarget);
            if (live != null && live.clientRect() != null) {
                Rectangle rect = live.clientRect();
                if (OverlayConfig.rectChanged(rect, lastRect)) {
                    lastRect = new Rectangle(rect);
                    lastLogical = OverlayRuntime.toLogical(rect, overlay.deviceScale());
                    overlay.setBounds(lastLogical);
                    runtime.setScreenSize(rect.width, rect.height);
                }
            }

            // scenario: interactive Click GUI at 2s..4s, click-through restored at 4s
            if (elapsed >= 2_000 && elapsed < 4_000 && !runtime.gui().isOpen()) {
                runtime.gui().setOpen(true);
                guiWasOpened = true;
                LOG.info("[..] Click GUI opened -> overlay should now be interactive");
            }
            if (elapsed >= 4_000 && runtime.gui().isOpen()) {
                runtime.gui().setOpen(false);
                guiWasClosedAgain = true;
                LOG.info("[..] Click GUI closed -> click-through restored immediately");
            }

            overlay.renderFrame((ctx, w, h) -> runtime.renderFrame(ctx, System.nanoTime()));
            frameCount++;

            if (elapsed >= 1_000 && probeColor == -1 && lastRect != null) {
                // the HUD renders in PHYSICAL client pixels now: the FPS panel
                // sits at 2%/2% of the client rect; 3%/3.5% is inside it
                int probeX = lastRect.x + (int) (0.030 * lastRect.width);
                int probeY = lastRect.y + (int) (0.035 * lastRect.height);
                probeColor = OverlayWindow.screenPixel(probeX, probeY);
                // background reference: lower center-right, away from every element
                int bgX = lastRect.x + (int) (0.60 * lastRect.width);
                int bgY = lastRect.y + (int) (0.55 * lastRect.height);
                backgroundSample = OverlayWindow.screenPixel(bgX, bgY);
                // decisive strip scan across the FPS panel: count pixels that
                // differ from the background reference
                drawnProbePixels = 0;
                int offX = (int) (0.021 * lastRect.width) + 2;
                int offY = (int) (0.021 * lastRect.height) + 2;
                for (int dy = 0; dy < 16; dy++) {
                    for (int dx = 0; dx < 40; dx += 2) {
                        if (OverlayWindow.screenPixel(lastRect.x + offX + dx, lastRect.y + offY + dy)
                                != backgroundSample) {
                            drawnProbePixels++;
                        }
                    }
                }
            }

            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(16)
                    - Math.min(15_000_000L, System.nanoTime() - frameStart));
        }

        // ---------------------------------------------------------- 6. report
        LOG.info("");
        LOG.info("---- smoke report ----");
        LOG.info("target rect          : " + lastRect);
        LOG.info("overlay hwnd         : 0x" + Long.toHexString(overlay.hwnd()));
        LOG.info("overlay render mode  : " + overlay.renderMode() + " (" + overlay.status() + ")");
        LOG.info("frames rendered      : " + frameCount + " (~" + (frameCount * 1000 / RUN_MILLIS) + " fps)");
        LOG.info("click-through state  : final=" + overlay.isClickThrough()
                + ", gui opened=" + guiWasOpened + ", closed again=" + guiWasClosedAgain);
        LOG.info("screen pixel probe   : hudPanel=0x" + Integer.toHexString(probeColor)
                + ", background=0x" + Integer.toHexString(backgroundSample)
                + ", drawn strip pixels=" + drawnProbePixels + "/320");
        LOG.info("hook events observed : keys=" + keyCount.get() + ", clicks=" + clickCount.get());

        boolean probeDrawn = probeColor != -1 && probeColor != backgroundSample
                && drawnProbePixels >= 10;
        if (probeDrawn) {
            LOG.info("[OK] " + drawnProbePixels + " strip pixels differ from the background"
                    + " -> real on-screen drawing proven");
        } else {
            LOG.error("[FAIL] probe equals the background (" + probeColor + ") - nothing visible drawn");
        }
        failed |= !probeDrawn;
        failed |= !guiWasOpened || !guiWasClosedAgain;
        failed |= !overlay.isClickThrough(); // must be restored after the GUI closed
        failed |= frameCount < 100;

        // ---------------------------------------------------------- 7. cleanup
        hooks.stop();
        LOG.info("[OK] hooks unhooked: running=" + hooks.isRunning());
        failed |= hooks.isRunning();
        overlay.close();
        LOG.info("[OK] overlay closed: open=" + overlay.isOpen());
        failed |= overlay.isOpen();
        if (demoTarget != null) {
            demoTarget.dispose();
        }
        runtime.onGameStop();

        LOG.info("");
        if (failed) {
            LOG.info("==== SMOKE TEST: FAILED ====");
            System.exit(1);
        } else {
            LOG.info("==== SMOKE TEST: SUCCESS (overlay drew over \"" + target.title() + "\", clicked through, closed clean) ====");
            System.exit(0);
        }
    }

    // ---------------------------------------------------------------- helpers

    /** Notepad (any process) by title fragment; null when absent. */
    private static WindowSnapshot findTargetWindow() {
        WindowSnapshot target = GameWindowTracker.findWindowByTitleFragment("notepad", 0L);
        if (target == null) {
            target = GameWindowTracker.findWindowByTitleFragment("المفكرة", 0L);
        }
        return target;
    }

    /** In-process demo target (bright magenta so the probe is unambiguous). */
    private static Frame createDemoTarget() throws Exception {
        Frame frame = new Frame("ONYX Overlay Demo Target") {
            @Override
            public void paint(java.awt.Graphics g) {
                g.setColor(new Color(0xFF, 0x00, 0xFF));
                g.fillRect(0, 0, getWidth(), getHeight());
                g.setColor(Color.BLACK);
                g.drawString("ONYX overlay smoke target", 20, 40);
            }
        };
        frame.setBackground(new Color(0xFF, 0x00, 0xFF)); // even unpainted areas are magenta
        frame.setSize(900, 560);
        frame.setLocation(120, 120);
        frame.addNotify();
        frame.setVisible(true);
        // force the first paint synchronously (an always-on-top window may
        // cover the frame before its expose event arrives)
        java.awt.Graphics2D g = (java.awt.Graphics2D) frame.getGraphics();
        if (g != null) {
            frame.paintAll(g);
            g.dispose();
        }
        java.awt.Toolkit.getDefaultToolkit().sync();
        return frame;
    }

    /** Polls the demo target's window rect until it is enumerated (2s max). */
    private static WindowSnapshot awaitDemoTargetRect() throws Exception {
        for (int i = 0; i < 40; i++) {
            WindowSnapshot snapshot = GameWindowTracker.findByTitle("ONYX Overlay Demo Target", 0L);
            if (snapshot != null && snapshot.clientRect() != null) {
                return snapshot;
            }
            Thread.sleep(50);
        }
        return null;
    }

    /** Live client rect of the target (handles small moves during the run). */
    private static WindowSnapshot liveRect(WindowSnapshot initial, Frame demoTarget) {
        if (demoTarget != null) {
            return GameWindowTracker.findByTitle("ONYX Overlay Demo Target", 0L);
        }
        Win32.User32Core user32 = Win32.user32();
        Rectangle rect = GameWindowTracker.rectOf(user32, initial.hwnd());
        if (rect == null) {
            return null;
        }
        Rectangle client = GameWindowTracker.clientRectOf(user32,
                new com.sun.jna.platform.win32.WinDef.HWND(new com.sun.jna.Pointer(initial.hwnd())));
        if (client == null) {
            return null;
        }
        return new WindowSnapshot(initial.hwnd(), initial.title(), client, true, false,
                System.currentTimeMillis());
    }
}
