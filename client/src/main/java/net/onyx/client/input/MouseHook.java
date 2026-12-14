package net.onyx.client.input;

import com.sun.jna.platform.win32.WinDef.LRESULT;
import com.sun.jna.platform.win32.WinDef.WPARAM;
import com.sun.jna.platform.win32.WinUser.HHOOK;
import com.sun.jna.platform.win32.WinUser.LowLevelMouseProc;
import com.sun.jna.platform.win32.WinUser.MSLLHOOKSTRUCT;
import net.onyx.client.overlay.Win32;

import java.util.Iterator;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

/**
 * Global (WH_MOUSE_LL) mouse hook of the ONYX overlay.
 *
 * <p>Counts real left/right button presses over a sliding one-second
 * window (true CPS), tracks the cursor position and the pressed buttons,
 * and reports everything as GLFW mouse-button codes (0 = left, 1 = right,
 * 2 = middle, 3/4 = X1/X2). The hook NEVER swallows events - every call is
 * forwarded with {@code CallNextHookEx}.</p>
 *
 * <p>CPS is available both as a direct query ({@link #leftCount(long)},
 * {@link #rightCount(long)}) and as a push ({@link CpsConsumer#consumeCps})
 * fired on every button press.</p>
 */
public final class MouseHook {

    /** Receives a CPS snapshot (called from the hook thread on each press). */
    public interface CpsConsumer {
        void consumeCps(int leftCount, int rightCount);
    }

    /** Receives mapped button events (GLFW codes). */
    public interface MouseButtonListener {
        void onMouseButton(int glfwButton, boolean down, int screenX, int screenY, long timestampMillis);
    }

    /** CPS window, identical to {@code CpsTracker}. */
    public static final long CPS_WINDOW_MILLIS = 1000;

    private final ConcurrentLinkedDeque<Long> leftPresses = new ConcurrentLinkedDeque<>();
    private final ConcurrentLinkedDeque<Long> rightPresses = new ConcurrentLinkedDeque<>();

    private final MouseButtonListener buttonListener;
    private final CpsConsumer cpsConsumer;
    private final LongSupplier overlayHwndSupplier;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile HHOOK hookHandle;
    private volatile int threadId;
    private Thread thread;

    /** Live cursor state (physical screen pixels), written by the hook thread. */
    private volatile int screenX;
    private volatile int screenY;
    private volatile boolean leftDown;
    private volatile boolean rightDown;

    /** Wheel accumulator in notches (positive = up); drained per frame. */
    private final Object wheelLock = new Object();
    private float wheelAccum;

    public MouseHook(MouseButtonListener buttonListener, CpsConsumer cpsConsumer,
                     LongSupplier overlayHwndSupplier) {
        this.buttonListener = buttonListener;
        this.cpsConsumer = cpsConsumer;
        this.overlayHwndSupplier = overlayHwndSupplier;
    }

    // ------------------------------------------------------------ lifecycle

    /** Installs the hook and starts its message pump thread (daemon). */
    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        Win32.User32Core user32 = Win32.user32();
        LowLevelMouseProc proc = (nCode, wParam, info) -> {
            try {
                if (nCode >= 0 && info != null && running.get()) {
                    handleMouseEvent(user32, wParam.intValue(), info);
                }
            } catch (Throwable ignored) {
                // a listener bug must never break mouse input system-wide
            }
            // forward the original hook-data pointer: input must never be swallowed
            return user32.CallNextHookEx(null, nCode, wParam, info.getPointer());
        };
        thread = new Thread(() -> {
            try {
                hookHandle = user32.SetWindowsHookExW(Win32.WH_MOUSE_LL, proc, null, 0);
                if (hookHandle == null) {
                    running.set(false);
                    return;
                }
                threadId = com.sun.jna.platform.win32.Kernel32.INSTANCE.GetCurrentThreadId();
                Win32.MSG msg = new Win32.MSG();
                while (running.get()) {
                    int result = user32.GetMessageW(msg, null, 0, 0);
                    if (result <= 0) {
                        break; // WM_QUIT or error -> leave the loop
                    }
                }
            } finally {
                HHOOK handle = hookHandle;
                if (handle != null) {
                    user32.UnhookWindowsHookEx(handle);
                    hookHandle = null;
                }
                running.set(false);
            }
        }, "onyx-overlay-mousehook");
        thread.setDaemon(true);
        thread.start();
    }

    /** Removes the hook and stops the pump thread (idempotent). */
    public void stop() {
        running.set(false);
        int id = threadId;
        if (id != 0) {
            Win32.user32().PostThreadMessageW(id, Win32.WM_QUIT, null, null);
        }
        if (thread != null) {
            thread.interrupt();
            try {
                thread.join(2_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            thread = null;
        }
        threadId = 0;
    }

    /** Whether the hook is currently installed. */
    public boolean isRunning() {
        return running.get();
    }

    // --------------------------------------------------------------- state

    /** Cursor x in physical screen pixels (last hook event). */
    public int screenX() {
        return screenX;
    }

    /** Cursor y in physical screen pixels (last hook event). */
    public int screenY() {
        return screenY;
    }

    /** Whether the left button is currently held. */
    public boolean leftDown() {
        return leftDown;
    }

    /** Whether the right button is currently held. */
    public boolean rightDown() {
        return rightDown;
    }

    /** Left-button presses within the last second. */
    public int leftCount(long nowMillis) {
        return count(leftPresses, nowMillis);
    }

    /** Right-button presses within the last second. */
    public int rightCount(long nowMillis) {
        return count(rightPresses, nowMillis);
    }

    /** Drains and returns the accumulated wheel delta in notches (positive = up). */
    public float drainWheelDelta() {
        synchronized (wheelLock) {
            float delta = wheelAccum;
            wheelAccum = 0f;
            return delta;
        }
    }

    private void addWheel(float notches) {
        synchronized (wheelLock) {
            wheelAccum += notches;
        }
    }

    // ------------------------------------------------------------ internals

    private void handleMouseEvent(Win32.User32Core user32, int message, MSLLHOOKSTRUCT info) {
        long now = System.currentTimeMillis();
        int x = info.pt.x;
        int y = info.pt.y;
        screenX = x;
        screenY = y;
        switch (message) {
            case Win32.WM_MOUSEMOVE: {
                // position only; nothing to count
                break;
            }
            case Win32.WM_LBUTTONDOWN: {
                leftDown = true;
                leftPresses.addLast(now);
                notifyButton(0, true, x, y, now);
                pushCps(now);
                break;
            }
            case Win32.WM_LBUTTONUP: {
                leftDown = false;
                notifyButton(0, false, x, y, now);
                break;
            }
            case Win32.WM_RBUTTONDOWN: {
                rightDown = true;
                rightPresses.addLast(now);
                notifyButton(1, true, x, y, now);
                pushCps(now);
                break;
            }
            case Win32.WM_RBUTTONUP: {
                rightDown = false;
                notifyButton(1, false, x, y, now);
                break;
            }
            case Win32.WM_MBUTTONDOWN: {
                notifyButton(2, true, x, y, now);
                break;
            }
            case Win32.WM_MBUTTONUP: {
                notifyButton(2, false, x, y, now);
                break;
            }
            case Win32.WM_XBUTTONDOWN:
            case Win32.WM_XBUTTONUP: {
                int xButton = (short) ((info.mouseData >>> 16) & 0xFFFF);
                int glfw = xButton == 1 ? 3 : xButton == 2 ? 4 : -1;
                if (glfw >= 0) {
                    notifyButton(glfw, message == Win32.WM_XBUTTONDOWN, x, y, now);
                }
                break;
            }
            case Win32.WM_MOUSEWHEEL: {
                int raw = (short) ((info.mouseData >>> 16) & 0xFFFF);
                addWheel(raw / 120.0f); // one notch = WHEEL_DELTA = 120
                break;
            }
            default: {
                // other messages are observed but not reported
            }
        }
    }

    private void notifyButton(int glfwButton, boolean down, int x, int y, long now) {
        if (buttonListener != null) {
            buttonListener.onMouseButton(glfwButton, down, x, y, now);
        }
    }

    private void pushCps(long now) {
        if (cpsConsumer != null) {
            cpsConsumer.consumeCps(leftCount(now), rightCount(now));
        }
    }

    private static int count(ConcurrentLinkedDeque<Long> presses, long nowMillis) {
        prune(presses, nowMillis);
        return presses.size();
    }

    private static void prune(ConcurrentLinkedDeque<Long> presses, long nowMillis) {
        Iterator<Long> iterator = presses.iterator();
        while (iterator.hasNext()) {
            Long at = iterator.next();
            if (at != null && nowMillis - at >= CPS_WINDOW_MILLIS) {
                iterator.remove();
            } else {
                break;
            }
        }
    }
}
