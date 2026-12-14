package net.onyx.client.input;

import java.util.function.LongSupplier;

/**
 * Facade over the two global (WH_KEYBOARD_LL / WH_MOUSE_LL) hooks of the
 * ONYX overlay. Owns the message-pump threads ({@code onyx-overlay-keyhook}
 * / {@code onyx-overlay-mousehook}), installs both hooks on start and
 * unhooks both cleanly on stop.
 *
 * <p>Native Liberty: constructing this class is JNA-free; calling
 * {@link #start()} requires JNA (the caller checks availability first -
 * see {@code OverlayRuntime}).</p>
 */
public final class GlobalInputHook {

    private final KeyHook keyHook;
    private final MouseHook mouseHook;

    public GlobalInputHook(KeyHook.KeyListener keyListener,
                           MouseHook.MouseButtonListener mouseListener,
                           MouseHook.CpsConsumer cpsConsumer,
                           LongSupplier overlayHwndSupplier) {
        this.keyHook = new KeyHook(keyListener, overlayHwndSupplier);
        this.mouseHook = new MouseHook(mouseListener, cpsConsumer, overlayHwndSupplier);
    }

    /** Installs both hooks and starts both pump threads. */
    public void start() {
        keyHook.start();
        mouseHook.start();
    }

    /** Unhooks both hooks and stops both pump threads (idempotent). */
    public void stop() {
        mouseHook.stop();
        keyHook.stop();
    }

    public KeyHook keyHook() {
        return keyHook;
    }

    public MouseHook mouseHook() {
        return mouseHook;
    }

    /** Both hooks are alive at the same time. */
    public boolean isRunning() {
        return keyHook.isRunning() && mouseHook.isRunning();
    }
}
