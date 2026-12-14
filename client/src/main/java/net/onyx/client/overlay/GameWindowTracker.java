package net.onyx.client.overlay;

import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.POINT;
import com.sun.jna.platform.win32.WinDef.RECT;
import net.onyx.client.perf.PerformanceGuard;

import java.awt.Rectangle;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Tracks the game window of THIS process via Win32 (JNA User32):
 * {@code EnumWindows} + {@code GetWindowThreadProcessId} matched against
 * the JVM pid, polled every {@link #POLL_MILLIS} ms by the daemon thread
 * {@code onyx-overlay-tracker}.
 *
 * <p>Selection heuristic (honest, documented): among the process's
 * top-level windows the visible, non-minimized, non-toolwindow window with
 * the largest client area wins; longer titles win ties. The overlay window
 * itself is always excluded.</p>
 *
 * <p>Every poll refreshes the {@code onyx.gameHidden} property
 * ({@link PerformanceGuard#GAME_HIDDEN_PROPERTY}) so the existing
 * performance guard stays the single source of truth for "the game is
 * not on screen right now".</p>
 */
public final class GameWindowTracker {

    /** Poll interval (~250 ms as specced). */
    public static final long POLL_MILLIS = 250L;

    /**
     * Current JVM pid without {@code ProcessHandle} (Java 9+): parse
     * {@code ManagementFactory.getRuntimeMXBean().getName()} which is
     * {@code "<pid>@<host>"} per the MXBean spec.
     */
    private static long currentProcessId() {
        try {
            String name = java.lang.management.ManagementFactory.getRuntimeMXBean().getName();
            int at = name.indexOf('@');
            return Long.parseLong(at >= 0 ? name.substring(0, at) : name);
        } catch (Throwable t) {
            return 0L; // unknown pid -> the tracker then scans ALL processes
        }
    }

    /** Minimum plausible client area of a game window (filters helper windows). */
    private static final int MIN_CLIENT_WIDTH = 200;
    private static final int MIN_CLIENT_HEIGHT = 150;

    /** Immutable snapshot of the currently tracked game window (Java 8 form of a record). */
    public static final class WindowSnapshot {
        private final long hwnd;
        private final String title;
        private final Rectangle clientRect;
        private final boolean visible;
        private final boolean minimized;
        private final long capturedAtMillis;

        public WindowSnapshot(long hwnd, String title, Rectangle clientRect,
                              boolean visible, boolean minimized, long capturedAtMillis) {
            this.hwnd = hwnd;
            this.title = title;
            this.clientRect = clientRect;
            this.visible = visible;
            this.minimized = minimized;
            this.capturedAtMillis = capturedAtMillis;
        }

        public long hwnd() {
            return hwnd;
        }

        public String title() {
            return title;
        }

        public Rectangle clientRect() {
            return clientRect;
        }

        public boolean visible() {
            return visible;
        }

        public boolean minimized() {
            return minimized;
        }

        public long capturedAtMillis() {
            return capturedAtMillis;
        }

        /** Whether the overlay may draw over this window right now. */
        public boolean drawable() {
            return visible && !minimized && clientRect != null
                    && clientRect.width > 0 && clientRect.height > 0;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof WindowSnapshot)) {
                return false;
            }
            WindowSnapshot other = (WindowSnapshot) o;
            return this.hwnd == other.hwnd
                    && java.util.Objects.equals(this.title, other.title)
                    && java.util.Objects.equals(this.clientRect, other.clientRect)
                    && this.visible == other.visible
                    && this.minimized == other.minimized
                    && this.capturedAtMillis == other.capturedAtMillis;
        }

        @Override
        public int hashCode() {
            int result = 31 + (int) (hwnd ^ (hwnd >>> 32));
            result = 31 * result + (title == null ? 0 : title.hashCode());
            result = 31 * result + (clientRect == null ? 0 : clientRect.hashCode());
            result = 31 * result + (visible ? 1 : 0);
            result = 31 * result + (minimized ? 1 : 0);
            result = 31 * result + (int) (capturedAtMillis ^ (capturedAtMillis >>> 32));
            return result;
        }

        @Override
        public String toString() {
            return "WindowSnapshot[hwnd=" + hwnd + ", title=" + title + ", clientRect=" + clientRect
                    + ", visible=" + visible + ", minimized=" + minimized
                    + ", capturedAtMillis=" + capturedAtMillis + "]";
        }
    }

    private final long processId;
    private final long pollMillis;
    private final Consumer<WindowSnapshot> changeListener;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile WindowSnapshot current;
    private Thread thread;

    public GameWindowTracker() {
        this(null);
    }

    public GameWindowTracker(Consumer<WindowSnapshot> changeListener) {
        this(currentProcessId(), POLL_MILLIS, changeListener);
    }

    public GameWindowTracker(long processId, long pollMillis, Consumer<WindowSnapshot> changeListener) {
        this.processId = processId;
        this.pollMillis = Math.max(50L, pollMillis);
        this.changeListener = changeListener;
    }

    // ------------------------------------------------------------- lifecycle

    /** Starts the polling thread and captures the first snapshot synchronously. */
    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        refresh(); // first capture on the caller thread (deterministic start)
        thread = new Thread(this::pollLoop, "onyx-overlay-tracker");
        thread.setDaemon(true);
        thread.start();
    }

    /** Stops the polling thread (idempotent) and clears the hidden flag. */
    public void stop() {
        running.set(false);
        if (thread != null) {
            thread.interrupt();
            try {
                thread.join(2_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            thread = null;
        }
        System.clearProperty(PerformanceGuard.GAME_HIDDEN_PROPERTY);
    }

    public boolean isRunning() {
        return running.get();
    }

    /** Latest snapshot (may be null when no game window is present). */
    public WindowSnapshot currentSnapshot() {
        return current;
    }

    /** Number of the current poll cycle (cheap heartbeat for diagnostics). */
    public long pollCount() {
        return pollCount;
    }

    private volatile long pollCount;

    private void pollLoop() {
        while (running.get()) {
            try {
                Thread.sleep(pollMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
            if (!running.get()) {
                break;
            }
            refresh();
        }
    }

    /** One enumeration pass: find the game window, diff, notify, update the hidden flag. */
    public void refresh() {
        WindowSnapshot next = findGameWindow();
        WindowSnapshot previous = current;
        pollCount++;
        current = next;
        applyHiddenProperty(next);
        if (changeListener != null && changed(previous, next)) {
            try {
                changeListener.accept(next);
            } catch (RuntimeException ignored) {
                // listener failures must not kill the tracker
            }
        }
    }

    private static boolean changed(WindowSnapshot a, WindowSnapshot b) {
        if (a == null || b == null) {
            return a != b;
        }
        return a.hwnd() != b.hwnd()
                || OverlayConfig.rectChanged(a.clientRect(), b.clientRect())
                || a.visible() != b.visible()
                || a.minimized() != b.minimized();
    }

    private static void applyHiddenProperty(WindowSnapshot snapshot) {
        boolean hidden = snapshot == null || !snapshot.drawable();
        System.setProperty(PerformanceGuard.GAME_HIDDEN_PROPERTY, Boolean.toString(hidden));
    }

    // ------------------------------------------------------- window lookup

    /**
     * The current game window of this process (largest visible client
     * area), or null when none qualifies. Excludes the overlay window.
     */
    public WindowSnapshot findGameWindow() {
        return findGameWindow(processId, 0L);
    }

    /**
     * Core lookup: enumerates top-level windows of {@code ownerPid}
     * ({@code ownerPid <= 0} = any process) and returns the best candidate.
     * {@code excludeHwnd} (overlay window) is always skipped.
     */
    public static WindowSnapshot findGameWindow(long ownerPid, long excludeHwnd) {
        Win32.User32Core user32 = Win32.user32();
        Candidate best = new Candidate();
        boolean[] done = {false};
        user32.EnumWindows((hwnd, userData) -> {
            if (done[0]) {
                return false;
            }
            try {
                long handle = Pointer.nativeValue(hwnd.getPointer());
                if (handle == 0L || handle == excludeHwnd) {
                    return true;
                }
                if (ownerPid > 0) {
                    com.sun.jna.ptr.IntByReference pidRef = new com.sun.jna.ptr.IntByReference();
                    user32.GetWindowThreadProcessId(hwnd, pidRef);
                    if (pidRef.getValue() != ownerPid) {
                        return true;
                    }
                }
                if (!user32.IsWindowVisible(hwnd) || user32.IsIconic(hwnd)) {
                    return true;
                }
                int exStyle = user32.GetWindowLongW(hwnd, Win32.GWL_EXSTYLE);
                if ((exStyle & Win32.WS_EX_TOOLWINDOW) != 0) {
                    return true;
                }
                String title = windowTitle(user32, hwnd);
                if (title == null || title.trim().isEmpty()) {
                    return true;
                }
                Rectangle client = clientRectOf(user32, hwnd);
                if (client == null || client.width < MIN_CLIENT_WIDTH
                        || client.height < MIN_CLIENT_HEIGHT) {
                    return true;
                }
                long area = (long) client.width * client.height;
                if (area > best.area || (area == best.area && title.length() > best.title.length())) {
                    best.area = area;
                    best.title = title;
                    best.snapshot = new WindowSnapshot(handle, title, client,
                            true, false, System.currentTimeMillis());
                }
            } catch (Throwable ignored) {
                // a broken window handle must not abort the enumeration
            }
            return true;
        }, null);
        return best.snapshot;
    }

    /**
     * Searches ALL processes for a visible top-level window with EXACTLY
     * this title (used to locate the overlay's own HWND). Returns the
     * first match excluding {@code excludeHwnd}, or null.
     */
    public static WindowSnapshot findByTitle(String exactTitle, long excludeHwnd) {
        if (exactTitle == null || exactTitle.trim().isEmpty()) {
            return null;
        }
        Win32.User32Core user32 = Win32.user32();
        HWND[] found = {null};
        user32.EnumWindows((hwnd, userData) -> {
            long handle = Pointer.nativeValue(hwnd.getPointer());
            if (handle == 0L || handle == excludeHwnd) {
                return true;
            }
            try {
                if (!user32.IsWindowVisible(hwnd)) {
                    return true;
                }
                if (!exactTitle.equals(windowTitle(user32, hwnd))) {
                    return true;
                }
                found[0] = hwnd;
                return false; // stop at the first exact match
            } catch (Throwable ignored) {
                return true;
            }
        }, null);
        HWND match = found[0];
        if (match == null) {
            return null;
        }
        return new WindowSnapshot(Pointer.nativeValue(match.getPointer()),
                exactTitle, clientRectOf(user32, match),
                user32.IsWindowVisible(match), user32.IsIconic(match),
                System.currentTimeMillis());
    }

    /**
     * Searches ALL processes for a visible top-level window whose title
     * contains {@code titleFragment} (case-insensitive; used by the smoke
     * test to find Notepad). Returns the best (largest) match or null.
     */
    public static WindowSnapshot findWindowByTitleFragment(String titleFragment, long excludeHwnd) {
        if (titleFragment == null || titleFragment.trim().isEmpty()) {
            return null;
        }
        String needle = titleFragment.toLowerCase();
        Win32.User32Core user32 = Win32.user32();
        Candidate best = new Candidate();
        user32.EnumWindows((hwnd, userData) -> {
            long handle = Pointer.nativeValue(hwnd.getPointer());
            if (handle == 0L || handle == excludeHwnd) {
                return true;
            }
            try {
                if (!user32.IsWindowVisible(hwnd) || user32.IsIconic(hwnd)) {
                    return true;
                }
                int exStyle = user32.GetWindowLongW(hwnd, Win32.GWL_EXSTYLE);
                if ((exStyle & Win32.WS_EX_TOOLWINDOW) != 0) {
                    return true;
                }
                String title = windowTitle(user32, hwnd);
                if (title == null || !title.toLowerCase().contains(needle)) {
                    return true;
                }
                Rectangle client = clientRectOf(user32, hwnd);
                if (client == null || client.width < 50 || client.height < 50) {
                    return true;
                }
                long area = (long) client.width * client.height;
                if (area > best.area) {
                    best.area = area;
                    best.title = title;
                    best.snapshot = new WindowSnapshot(handle, title, client,
                            true, false, System.currentTimeMillis());
                }
            } catch (Throwable ignored) {
                // keep enumerating
            }
            return true;
        }, null);
        return best.snapshot;
    }

    /**
     * Client area of a window in screen coordinates:
     * {@code GetClientRect} (size) + {@code ClientToScreen} (origin).
     */
    public static Rectangle clientRectOf(Win32.User32Core user32, HWND hwnd) {
        RECT client = new RECT();
        if (!user32.GetClientRect(hwnd, client)) {
            return null;
        }
        int width = client.right - client.left;
        int height = client.bottom - client.top;
        if (width <= 0 || height <= 0) {
            return null;
        }
        POINT origin = new POINT();
        origin.x = 0;
        origin.y = 0;
        if (!user32.ClientToScreen(hwnd, origin)) {
            return null;
        }
        return new Rectangle(origin.x, origin.y, width, height);
    }

    /** Window title (wide API); empty string when unreadable. */
    public static String windowTitle(Win32.User32Core user32, HWND hwnd) {
        try {
            int length = user32.GetWindowTextLengthW(hwnd);
            if (length <= 0) {
                return "";
            }
            char[] buffer = new char[Math.min(length + 1, 1024)];
            int read = user32.GetWindowTextW(hwnd, buffer, buffer.length);
            if (read <= 0) {
                return "";
            }
            return new String(buffer, 0, read);
        } catch (Throwable t) {
            return "";
        }
    }

    /** Current rect of a native handle (screen coordinates), or null. */
    public static Rectangle rectOf(Win32.User32Core user32, long hwnd) {
        if (hwnd == 0L) {
            return null;
        }
        RECT rect = new RECT();
        if (!user32.GetWindowRect(new HWND(new Pointer(hwnd)), rect)) {
            return null;
        }
        return new Rectangle(rect.left, rect.top, rect.right - rect.left, rect.bottom - rect.top);
    }

    /** Mutable best-candidate holder for the enumeration callbacks. */
    private static final class Candidate {
        long area = -1;
        String title = "";
        WindowSnapshot snapshot;
    }
}
