package net.onyx.client.overlay;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.LRESULT;
import com.sun.jna.platform.win32.WinDef.POINT;
import com.sun.jna.platform.win32.WinDef.RECT;
import com.sun.jna.platform.win32.WinDef.WPARAM;
import com.sun.jna.platform.win32.WinUser.HHOOK;
import com.sun.jna.platform.win32.WinUser.HOOKPROC;
import com.sun.jna.win32.StdCallLibrary;
import com.sun.jna.win32.W32APIOptions;

import java.util.List;

/**
 * The complete Win32 binding surface of the ONYX overlay (JNA).
 *
 * <p>This is the ONLY class in the client that loads the native JNA
 * libraries. Everything that must run without JNA (self-test, the honest
 * "Native Liberty" mode) simply never references the JNA-dependent
 * classes; {@code OverlayRuntime} checks availability first and logs
 * {@code overlay disabled: JNA missing} when the jars are not on the
 * classpath.</p>
 *
 * <p>Function names carry their explicit {@code W} suffix where a wide
 * variant is required, so no hidden ANSI/UNICODE mapping surprises exist.
 * String parameters are marshaled wide through
 * {@link W32APIOptions#UNICODE_OPTIONS}.</p>
 */
public final class Win32 {

    // ----------------------------------------------------------- constants

    /** Window long index: extended style. */
    public static final int GWL_EXSTYLE = -20;
    /** Window long index: style. */
    public static final int GWL_STYLE = -16;

    public static final int WS_EX_LAYERED = 0x00080000;
    public static final int WS_EX_TRANSPARENT = 0x00000020; // hit-test transparent (click-through)
    public static final int WS_EX_NOACTIVATE = 0x08000000;  // clicking never steals focus
    public static final int WS_EX_TOOLWINDOW = 0x00000080;  // hide from alt-tab

    /** Low-level keyboard hook id. */
    public static final int WH_KEYBOARD_LL = 13;
    /** Low-level mouse hook id. */
    public static final int WH_MOUSE_LL = 14;

    public static final int WM_QUIT = 0x0012;
    public static final int WM_MOUSEMOVE = 0x0200;
    public static final int WM_LBUTTONDOWN = 0x0201;
    public static final int WM_LBUTTONUP = 0x0202;
    public static final int WM_RBUTTONDOWN = 0x0204;
    public static final int WM_RBUTTONUP = 0x0205;
    public static final int WM_MBUTTONDOWN = 0x0207;
    public static final int WM_MBUTTONUP = 0x0208;
    public static final int WM_MOUSEWHEEL = 0x020A;
    public static final int WM_XBUTTONDOWN = 0x020B;
    public static final int WM_XBUTTONUP = 0x020C;

    /** KBDLLHOOKSTRUCT flag: extended key (right shift/ctrl/alt, arrows...). */
    public static final int LLKHF_EXTENDED = 0x01;
    /** KBDLLHOOKSTRUCT flag: key was released. */
    public static final int LLKHF_UP = 0x80;

    /** UpdateLayeredWindow: use the BLENDFUNCTION alpha channel. */
    public static final int ULW_ALPHA = 2;
    /** BLENDFUNCTION: over-blend operator. */
    public static final byte AC_SRC_OVER = 0;
    /** BLENDFUNCTION: per-pixel alpha source. */
    public static final byte AC_SRC_ALPHA = 1;
    /** CreateDIBSection: RGB palette usage. */
    public static final int DIB_RGB_COLORS = 0;

    /** COLORREF the smoke test expects after drawing an opaque green probe rect. */
    public static final int COLORREF_PROBE_GREEN = 0x0000FF00; // 0x00BBGGRR
    /** COLORREF of an opaque black pixel (what an alpha-broken surface yields). */
    public static final int COLORREF_BLACK = 0x00000000;

    private Win32() {
    }

    /** LPARAM type (pointer-sized unsigned integer). */
    public static class LPARAM extends com.sun.jna.platform.win32.BaseTSD.SIZE_T {
        public LPARAM() {
            this(0);
        }

        public LPARAM(long value) {
            super(value);
        }
    }

    /** MSG structure for the hook message loops (winuser.h layout, x64). */
    public static class MSG extends Structure {
        public HWND hWnd;
        public int message;
        public WPARAM wParam;
        public LPARAM lParam;
        public int time;
        public POINT pt;
        public int lPrivate;

        @Override
        protected List<String> getFieldOrder() {
            return java.util.Arrays.asList("hWnd", "message", "wParam", "lParam", "time", "pt", "lPrivate");
        }
    }

    /** EnumWindows callback (jna-platform compatible signature). */
    public interface WNDENUMPROC extends StdCallLibrary.StdCallCallback {
        boolean callback(HWND hWnd, Pointer userData);
    }

    /** User32 functions used by the overlay (explicit W names). */
    public interface User32Core extends StdCallLibrary {

        User32Core INSTANCE = Native.load("user32", User32Core.class, W32APIOptions.UNICODE_OPTIONS);

        boolean EnumWindows(WNDENUMPROC lpEnumFunc, Pointer userData);

        int GetWindowThreadProcessId(HWND hWnd, com.sun.jna.ptr.IntByReference lpdwProcessId);

        boolean GetWindowRect(HWND hWnd, RECT lpRect);

        boolean GetClientRect(HWND hWnd, RECT lpRect);

        boolean ClientToScreen(HWND hWnd, POINT lpPoint);

        boolean IsWindowVisible(HWND hWnd);

        boolean IsIconic(HWND hWnd);

        boolean IsWindow(HWND hWnd);

        int GetWindowTextW(HWND hWnd, char[] lpString, int nMaxCount);

        int GetWindowTextLengthW(HWND hWnd);

        int GetWindowLongW(HWND hWnd, int nIndex);

        int SetWindowLongW(HWND hWnd, int nIndex, int dwNewLong);

        HWND GetForegroundWindow();

        HWND FindWindowW(String lpClassName, String lpWindowName);

        HHOOK SetWindowsHookExW(int idHook, HOOKPROC lpfn, Pointer hMod, int dwThreadId);

        boolean UnhookWindowsHookEx(HHOOK hhk);

        /**
         * Forwards to the next hook in the chain. {@code lParam} is the raw
         * pointer of the hook data structure (KBDLLHOOKSTRUCT /
         * MSLLHOOKSTRUCT) as received by the low-level proc.
         */
        LRESULT CallNextHookEx(HHOOK hhk, int nCode, WPARAM wParam, Pointer lParam);

        int GetMessageW(MSG lpMsg, HWND hWnd, int wMsgFilterMin, int wMsgFilterMax);

        boolean PostThreadMessageW(int idThread, int msg, WPARAM wParam, LPARAM lParam);

        boolean GetCursorPos(POINT lpPoint);

        /**
         * Marks the window's region dirty and queues a native WM_PAINT -
         * the cycle that finally composites the Java-side surface through
         * UpdateLayeredWindow (Java {@code repaint()} alone draws into the
         * surface but never publishes it for layered windows).
         */
        boolean InvalidateRect(HWND hWnd, RECT lpRect, boolean bErase);

        /**
         * Publishes a whole per-pixel-alpha surface for a layered window.
         * {@code pptDst} may be null (keep position); {@code psize} is the
         * physical content size; {@code hdcSrc} must hold a 32bpp
         * premultiplied DIB; {@code pblend} uses AC_SRC_OVER + AC_SRC_ALPHA;
         * {@code dwFlags} = ULW_ALPHA.
         */
        boolean UpdateLayeredWindow(HWND hWnd, Pointer hdcDst, POINT pptDst,
                                    com.sun.jna.platform.win32.WinUser.SIZE psize,
                                    Pointer hdcSrc, POINT pptSrc, int crKey,
                                    com.sun.jna.platform.win32.WinUser.BLENDFUNCTION pblend,
                                    int dwFlags);

        Pointer GetDC(HWND hWnd);

        int ReleaseDC(HWND hWnd, Pointer hdc);
    }

    /** Minimal GDI binding for screen capture + probes (smoke test/diagnostics). */
    public interface Gdi32Core extends StdCallLibrary {

        Gdi32Core INSTANCE = Native.load("gdi32", Gdi32Core.class, W32APIOptions.UNICODE_OPTIONS);

        /** Returns a COLORREF (0x00BBGGRR) of the screen pixel (GDI desktop only). */
        int GetPixel(Pointer hdc, int x, int y);

        Pointer CreateCompatibleDC(Pointer hdc);

        Pointer CreateCompatibleBitmap(Pointer hdc, int width, int height);

        /**
         * Creates a 32bpp DIB section the overlay writes its premultiplied
         * ARGB frame into; the bits pointer is received via the out param.
         */
        Pointer CreateDIBSection(Pointer hdc, BITMAPINFO bmi, int usage,
                                 com.sun.jna.ptr.PointerByReference bitsOut,
                                 Pointer fileMapping, int offset);

        Pointer SelectObject(Pointer hdc, Pointer object);

        boolean BitBlt(Pointer hdcDest, int x, int y, int width, int height,
                       Pointer hdcSrc, int xSrc, int ySrc, int rop);

        int GetDIBits(Pointer hdc, Pointer bitmap, int startScan, int scanLines,
                      Pointer bits, BITMAPINFO info, int usage);

        boolean DeleteObject(Pointer object);

        int DeleteDC(Pointer hdc);
    }

    /** BITMAPINFO with a 40-byte header (enough for 32bpp top-down reads). */
    public static class BITMAPINFO extends Structure {
        public static class BMIHEADER extends Structure {
            public int biSize;
            public int biWidth;
            public int biHeight; // negative = top-down
            public short biPlanes;
            public short biBitCount;
            public int biCompression;
            public int biSizeImage;
            public int biXPelsPerMeter;
            public int biYPelsPerMeter;
            public int biClrUsed;
            public int biClrImportant;

            @Override
            protected List<String> getFieldOrder() {
                return java.util.Arrays.asList("biSize", "biWidth", "biHeight", "biPlanes", "biBitCount",
                        "biCompression", "biSizeImage", "biXPelsPerMeter", "biYPelsPerMeter",
                        "biClrUsed", "biClrImportant");
            }
        }

        public BMIHEADER bmiHeader = new BMIHEADER();
        public int[] bmiColors = new int[1];

        @Override
        protected List<String> getFieldOrder() {
            return java.util.Arrays.asList("bmiHeader", "bmiColors");
        }
    }

    /** Convenience accessor for user32 (call only after the JNA presence check). */
    public static User32Core user32() {
        return User32Core.INSTANCE;
    }
}
