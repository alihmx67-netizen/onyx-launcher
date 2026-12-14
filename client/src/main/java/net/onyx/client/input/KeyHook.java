package net.onyx.client.input;

import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinUser.HHOOK;
import com.sun.jna.platform.win32.WinUser.KBDLLHOOKSTRUCT;
import com.sun.jna.platform.win32.WinUser.LowLevelKeyboardProc;
import net.onyx.client.overlay.Win32;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

/**
 * Global (WH_KEYBOARD_LL) keyboard hook of the ONYX overlay.
 *
 * <p>Observes real key events at the operating-system level and reports
 * them as GLFW key codes (the client's native code vocabulary). The hook
 * NEVER swallows input: every event is forwarded with
 * {@code CallNextHookEx}, so the game and every other application keep
 * receiving their normal keystrokes.</p>
 *
 * <p>Keys are ignored (not reported, still passed through) while the
 * foreground window is the overlay window itself, so the overlay never
 * double-handles input aimed at it.</p>
 */
public final class KeyHook {

    /** Receives mapped key events (GLFW codes). */
    public interface KeyListener {
        void onKey(int glfwKeyCode, boolean down, long timestampMillis);
    }

    private static final int GLFW_KEY_UNKNOWN = -1;

    private final KeyListener listener;
    private final LongSupplier overlayHwndSupplier;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile HHOOK hookHandle;
    private volatile int threadId;
    private Thread thread;

    public KeyHook(KeyListener listener, LongSupplier overlayHwndSupplier) {
        this.listener = listener;
        this.overlayHwndSupplier = overlayHwndSupplier;
    }

    // ------------------------------------------------------------- mapping

    /**
     * Maps a Win32 virtual-key code to the GLFW key code the client uses
     * everywhere (config, keybinds, HUD). Unmapped keys return
     * {@code -1} and are skipped. The extended flag distinguishes the
     * left/right variants of shift/ctrl/alt and the arrow/numpad keys.
     */
    public static int mapVkToGlfw(int vk, boolean extended) {
        if (vk <= 0) {
            return GLFW_KEY_UNKNOWN;
        }
        // letters and digits are identical in both schemes
        if ((vk >= 0x30 && vk <= 0x39) || (vk >= 0x41 && vk <= 0x5A)) {
            return vk;
        }
        switch (vk) {
            case 0x01: return 0;   // VK_LBUTTON -> GLFW mouse left
            case 0x02: return 1;   // VK_RBUTTON -> GLFW mouse right
            case 0x04: return 2;   // VK_MBUTTON -> GLFW mouse middle
            case 0x05: return 3;   // VK_XBUTTON1
            case 0x06: return 4;   // VK_XBUTTON2
            case 0x08: return 259; // backspace
            case 0x09: return 258; // tab
            case 0x0D: return 257; // enter
            case 0x13: return 284; // pause
            case 0x14: return 280; // caps lock
            case 0x1B: return 256; // escape
            case 0x20: return 32;  // space
            case 0x21: return 266; // page up
            case 0x22: return 267; // page down
            case 0x23: return 269; // end
            case 0x24: return 268; // home
            case 0x25: return extended ? 263 : GLFW_KEY_UNKNOWN; // left arrow
            case 0x26: return extended ? 265 : GLFW_KEY_UNKNOWN; // up arrow
            case 0x27: return extended ? 262 : GLFW_KEY_UNKNOWN; // right arrow
            case 0x28: return extended ? 264 : GLFW_KEY_UNKNOWN; // down arrow
            case 0x2C: return 283; // print screen
            case 0x2D: return 260; // insert
            case 0x2E: return 261; // delete
            case 0x5B: return 343; // left windows
            case 0x5C: return 347; // right windows
            case 0x5D: return 348; // menu (application key)
            case 0x6A: return 332; // numpad multiply
            case 0x6B: return 334; // numpad add
            case 0x6D: return 333; // numpad subtract
            case 0x6E: return 330; // numpad decimal
            case 0x6F: return 331; // numpad divide
            case 0x90: return 282; // num lock
            case 0x91: return 281; // scroll lock
            case 0xA0: return extended ? GLFW_KEY_UNKNOWN : 340; // VK_LSHIFT
            case 0xA1: return extended ? 344 : GLFW_KEY_UNKNOWN; // VK_RSHIFT
            case 0xA2: return extended ? GLFW_KEY_UNKNOWN : 341; // VK_LCONTROL
            case 0xA3: return extended ? 345 : GLFW_KEY_UNKNOWN; // VK_RCONTROL
            case 0xA4: return extended ? GLFW_KEY_UNKNOWN : 342; // VK_LMENU
            case 0xA5: return extended ? 346 : GLFW_KEY_UNKNOWN; // VK_RMENU
            case 0xBA: return 59;  // semicolon
            case 0xBB: return 61;  // equals
            case 0xBC: return 44;  // comma
            case 0xBD: return 45;  // minus
            case 0xBE: return 46;  // period
            case 0xBF: return 47;  // slash
            case 0xC0: return 96;  // grave accent
            case 0xDB: return 91;  // left bracket
            case 0xDC: return 92;  // backslash
            case 0xDD: return 93;  // right bracket
            case 0xDE: return 39;  // apostrophe
            default: {
                if (vk >= 0x60 && vk <= 0x69) { // numpad 0..9
                    return 320 + (vk - 0x60);
                }
                if (vk >= 0x70 && vk <= 0x87) { // F1..F24
                    return 290 + (vk - 0x70);
                }
                return GLFW_KEY_UNKNOWN;
            }
        }
    }

    // ----------------------------------------------------------- lifecycle

    /** Installs the hook and starts its message pump thread (daemon). */
    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        Win32.User32Core user32 = Win32.user32();
        LowLevelKeyboardProc proc = (nCode, wParam, info) -> {
            try {
                if (nCode >= 0 && info != null && running.get()) {
                    handleKeyEvent(user32, info);
                }
            } catch (Throwable ignored) {
                // a listener bug must never break keyboard input system-wide
            }
            // forward the original hook-data pointer: input must never be swallowed
            return user32.CallNextHookEx(null, nCode, wParam, info.getPointer());
        };
        thread = new Thread(() -> {
            try {
                hookHandle = user32.SetWindowsHookExW(Win32.WH_KEYBOARD_LL, proc, null, 0);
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
        }, "onyx-overlay-keyhook");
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

    // ------------------------------------------------------------ internals

    private void handleKeyEvent(Win32.User32Core user32, KBDLLHOOKSTRUCT info) {
        boolean up = (info.flags & Win32.LLKHF_UP) != 0;
        boolean extended = (info.flags & Win32.LLKHF_EXTENDED) != 0;
        int glfw = mapVkToGlfw(info.vkCode, extended);
        if (glfw < 0) {
            return; // no GLFW equivalent in the client's vocabulary
        }
        if (isOverlayForeground(user32)) {
            return; // the overlay itself is the key target: do not double-handle
        }
        listener.onKey(glfw, !up, System.currentTimeMillis());
    }

    private boolean isOverlayForeground(Win32.User32Core user32) {
        long overlay = overlayHwndSupplier == null ? 0L : overlayHwndSupplier.getAsLong();
        if (overlay == 0L) {
            return false;
        }
        HWND foreground = user32.GetForegroundWindow();
        return foreground != null && com.sun.jna.Pointer.nativeValue(foreground.getPointer()) == overlay;
    }
}
