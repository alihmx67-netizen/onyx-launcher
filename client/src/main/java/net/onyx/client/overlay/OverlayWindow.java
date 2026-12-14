package net.onyx.client.overlay;

import com.sun.jna.Memory;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.WinDef.HWND;
import com.sun.jna.platform.win32.WinDef.POINT;
import com.sun.jna.platform.win32.WinUser.BLENDFUNCTION;
import com.sun.jna.platform.win32.WinUser.SIZE;
import com.sun.jna.ptr.PointerByReference;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Component;
import java.awt.Frame;
import java.awt.Graphics2D;
import java.awt.GraphicsConfiguration;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;

/**
 * The ONYX overlay window: an undecorated, always-on-top AWT {@link Frame}
 * whose pixels are published by the overlay itself with Win32
 * {@code UpdateLayeredWindow} (per-pixel alpha), with real click-through
 * controlled via JNA ({@code WS_EX_LAYERED | WS_EX_TRANSPARENT |
 * WS_EX_NOACTIVATE}).
 *
 * <p><b>Rendering model (honest note):</b> every frame is drawn into the
 * overlay's own double-buffered ARGB_PRE image through
 * {@link AwtRenderContext} (plain {@code Graphics2D}) and published with
 * {@code UpdateLayeredWindow} - exactly the mechanism native Windows
 * overlays use. Java's {@code BufferStrategy.show()} was tested and can
 * NOT composite per-pixel-alpha (layered) window content on Windows (an
 * empirical startup probe verified this: paint() runs, the screen never
 * changes), so the overlay owns its surface instead of relying on the AWT
 * paint pipeline. The window itself is opaque to AWT
 * ({@code setIgnoreRepaint(true)}) - it only hosts the HWND, the mouse
 * events and the z-order.</p>
 *
 * <p>Click-through is toggled at runtime by {@link #setClickThrough(boolean)}:
 * while the Click GUI is open the {@code WS_EX_TRANSPARENT} bit is removed
 * (the window becomes interactive; per-pixel alpha still routes clicks on
 * fully transparent areas to the window below), and closing the GUI
 * restores click-through immediately.</p>
 */
public final class OverlayWindow {

    /** Fixed window title; also the identity used to find its HWND. */
    public static final String TITLE = "ONYX Overlay";

    /**
     * Draws one frame into the given render context (top-left origin,
     * physical pixels of the game window client area).
     */
    public interface FrameRenderer {
        void render(AwtRenderContext ctx, int width, int height);
    }

    private final Object lock = new Object();

    private Frame frame;
    private volatile long hwnd;
    private volatile boolean open;
    private volatile boolean clickThrough = true;
    private volatile double deviceScale = 1.0d;
    private String lastStatus = "not shown";
    /** Diagnostics: how many frames were actually published to the screen. */
    private volatile long publishedFrames;

    // render buffer + DIB publishing
    private BufferedImage buffer;
    private Graphics2D bufferGraphics;
    private Pointer memoryDc;
    private Pointer dibBitmap;
    private int bufferWidth;
    private int bufferHeight;

    // ----------------------------------------------------------------- setup

    /**
     * Creates, positions and shows the overlay over the given logical
     * (AWT coordinate space) bounds and applies the click-through style.
     */
    public void show(Rectangle logicalBounds) {
        synchronized (lock) {
            if (open) {
                setBounds(logicalBounds);
                return;
            }
            Frame created = new Frame(TITLE);
            created.setUndecorated(true);
            created.setAlwaysOnTop(true);
            created.setType(Window.Type.UTILITY);
            created.setAutoRequestFocus(false);
            created.setFocusableWindowState(false);
            created.setIgnoreRepaint(true); // the ULW surface owns the pixels; AWT never paints
            created.setBackground(new Color(0, 0, 0)); // opaque to AWT (ULW manages the style)
            created.setOpacity(1f); // uniform alpha stays opaque; per-pixel comes from ULW
            if (logicalBounds != null) {
                created.setBounds(logicalBounds);
            }
            created.addNotify(); // create the peer so the HWND can be located
            created.setVisible(true);
            frame = created;
            deviceScale = detectDeviceScale(created);
            hwnd = findOwnHwnd(12, 60);
            open = true;
            applyStyle();
            allocateSurface();
            publishTransparentFrame(); // first frame: fully transparent (no flash)
            lastStatus = "UpdateLayeredWindow surface active";
        }
    }

    /** Closes the overlay window (idempotent). */
    public void close() {
        synchronized (lock) {
            open = false;
            releaseSurface();
            Frame current = frame;
            frame = null;
            hwnd = 0L;
            if (current != null) {
                try {
                    current.setVisible(false);
                    current.dispose();
                } catch (RuntimeException ignored) {
                    // window already gone
                }
            }
            lastStatus = "closed";
        }
    }

    // ------------------------------------------------------------ properties

    public boolean isOpen() {
        return open;
    }

    /** Native handle of the overlay window (0 before show / after close). */
    public long hwnd() {
        return hwnd;
    }

    /** Rendering mode actually in effect (diagnostics). */
    public String renderMode() {
        return "update-layered-window";
    }

    /** Startup/state info (diagnostics for the smoke test). */
    public String status() {
        return lastStatus + " (published=" + publishedFrames + " frames)";
    }

    /** How many frames were published to the screen so far. */
    public long publishedFrames() {
        return publishedFrames;
    }

    /** Whether the window is currently click-through (WS_EX_TRANSPARENT set). */
    public boolean isClickThrough() {
        return clickThrough;
    }

    /**
     * Toggles the click-through style at runtime. true = transparent to
     * clicks (WS_EX_TRANSPARENT), false = interactive (Click GUI open).
     */
    public void setClickThrough(boolean value) {
        clickThrough = value;
        applyStyle();
    }

    /** Moves/resizes the overlay to the given logical bounds (and re-applies the style). */
    public void setBounds(Rectangle logicalBounds) {
        synchronized (lock) {
            if (!open || logicalBounds == null) {
                return;
            }
            frame.setBounds(logicalBounds);
            resizeSurfaceIfNeeded();
            applyStyle(); // defensive: AWT may rebuild the window style on resize
        }
    }

    /** Physical (screen) device scale of the monitor the overlay lives on. */
    public double deviceScale() {
        return deviceScale;
    }

    // -------------------------------------------------------------- rendering

    /**
     * Renders one frame through the frame renderer into the overlay's own
     * buffer and publishes it with {@code UpdateLayeredWindow}.
     */
    public void renderFrame(FrameRenderer renderer) {
        if (!open || renderer == null) {
            return;
        }
        synchronized (lock) {
            if (bufferGraphics == null) {
                return;
            }
            int width = bufferWidth;
            int height = bufferHeight;
            // clear to fully transparent, then let the renderer draw
            bufferGraphics.setComposite(AlphaComposite.Src);
            bufferGraphics.setColor(new Color(0, 0, 0, 0));
            bufferGraphics.fillRect(0, 0, width, height);
            bufferGraphics.setComposite(AlphaComposite.SrcOver);
            try {
                renderer.render(new AwtRenderContext(bufferGraphics, width, height), width, height);
            } catch (RuntimeException e) {
                // a broken frame must not kill the loop; publish the clear state
                lastStatus = "frame error: " + e.getMessage();
            }
            publishFrame();
        }
    }

    /** Clears the window to fully transparent (used at startup and on park). */
    public void publishTransparentFrame() {
        synchronized (lock) {
            if (bufferGraphics == null) {
                return;
            }
            bufferGraphics.setComposite(AlphaComposite.Src);
            bufferGraphics.setColor(new Color(0, 0, 0, 0));
            bufferGraphics.fillRect(0, 0, bufferWidth, bufferHeight);
            bufferGraphics.setComposite(AlphaComposite.SrcOver);
            publishFrame();
        }
    }

    /** Copies the ARGB_PRE buffer into the DIB section and publishes it. */
    private void publishFrame() {
        long handle = hwnd;
        if (handle == 0L || memoryDc == null || buffer == null) {
            return;
        }
        try {
            int[] pixels = ((DataBufferInt) buffer.getRaster().getDataBuffer()).getData();
            Pointer bits = dibBits();
            if (bits == null) {
                return;
            }
            bits.write(0, pixels, 0, bufferWidth * bufferHeight);

            Win32.User32Core user32 = Win32.user32();
            Pointer screenDc = user32.GetDC(null);
            if (screenDc == null) {
                return;
            }
            try {
                POINT source = new POINT();
                source.x = 0;
                source.y = 0;
                SIZE size = new SIZE(bufferWidth, bufferHeight);
                BLENDFUNCTION blend = new BLENDFUNCTION();
                blend.BlendOp = Win32.AC_SRC_OVER;
                blend.BlendFlags = 0;
                blend.SourceConstantAlpha = (byte) 255;
                blend.AlphaFormat = Win32.AC_SRC_ALPHA;
                boolean published = user32.UpdateLayeredWindow(
                        new HWND(new Pointer(handle)), screenDc, null, size,
                        memoryDc, source, 0, blend, Win32.ULW_ALPHA);
                if (published) {
                    publishedFrames++;
                } else {
                    // style drift (AWT may rebuild the window): re-assert once
                    applyStyle();
                    published = user32.UpdateLayeredWindow(
                            new HWND(new Pointer(handle)), screenDc, null, size,
                            memoryDc, source, 0, blend, Win32.ULW_ALPHA);
                    if (published) {
                        publishedFrames++;
                    } else {
                        lastStatus = "UpdateLayeredWindow failed";
                    }
                }
            } finally {
                user32.ReleaseDC(null, screenDc);
            }
        } catch (Throwable t) {
            lastStatus = "publish error: " + t.getMessage();
        }
    }

    private Pointer dibBits;

    private Pointer dibBits() {
        return dibBits;
    }

    // ------------------------------------------------------------- internals

    /** Allocates the render buffer + 32bpp DIB at the window's physical size. */
    private void allocateSurface() {
        releaseSurface();
        Frame current = frame;
        if (current == null) {
            return;
        }
        int width = Math.max(1, (int) Math.round(current.getWidth() * deviceScale));
        int height = Math.max(1, (int) Math.round(current.getHeight() * deviceScale));
        buffer = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB_PRE);
        bufferGraphics = buffer.createGraphics();
        bufferGraphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        bufferGraphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        bufferGraphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_SPEED);
        bufferWidth = width;
        bufferHeight = height;

        try {
            Win32.User32Core user32 = Win32.user32();
            Win32.Gdi32Core gdi = Win32.Gdi32Core.INSTANCE;
            Pointer screenDc = user32.GetDC(null);
            if (screenDc == null) {
                lastStatus = "surface alloc failed (no screen DC)";
                return;
            }
            try {
                memoryDc = gdi.CreateCompatibleDC(screenDc);
                Win32.BITMAPINFO info = new Win32.BITMAPINFO();
                info.bmiHeader.biSize = 40;
                info.bmiHeader.biWidth = width;
                info.bmiHeader.biHeight = -height; // top-down rows
                info.bmiHeader.biPlanes = 1;
                info.bmiHeader.biBitCount = 32;
                info.bmiHeader.biCompression = 0; // BI_RGB
                info.bmiHeader.biSizeImage = width * height * 4;
                PointerByReference bitsOut = new PointerByReference();
                dibBitmap = gdi.CreateDIBSection(screenDc, info, Win32.DIB_RGB_COLORS,
                        bitsOut, null, 0);
                dibBits = bitsOut.getValue();
                if (memoryDc == null || dibBitmap == null || dibBits == null) {
                    lastStatus = "surface alloc failed (DIB)";
                    releaseSurface();
                    return;
                }
                gdi.SelectObject(memoryDc, dibBitmap);
                lastStatus = "surface " + width + "x" + height + " ready";
            } finally {
                user32.ReleaseDC(null, screenDc);
            }
        } catch (Throwable t) {
            lastStatus = "surface alloc error: " + t.getMessage();
            releaseSurface();
        }
    }

    /** Re-creates the surface when the window size changed (on resize). */
    private void resizeSurfaceIfNeeded() {
        Frame current = frame;
        if (current == null) {
            return;
        }
        int width = Math.max(1, (int) Math.round(current.getWidth() * deviceScale));
        int height = Math.max(1, (int) Math.round(current.getHeight() * deviceScale));
        if (width != bufferWidth || height != bufferHeight) {
            allocateSurface();
            publishTransparentFrame();
        }
    }

    /** Frees the DIB/DC/buffer resources. */
    private void releaseSurface() {
        try {
            if (memoryDc != null) {
                Win32.Gdi32Core.INSTANCE.DeleteDC(memoryDc);
            }
            if (dibBitmap != null) {
                Win32.Gdi32Core.INSTANCE.DeleteObject(dibBitmap);
            }
        } catch (Throwable ignored) {
            // cleanup best effort
        }
        memoryDc = null;
        dibBitmap = null;
        dibBits = null;
        if (bufferGraphics != null) {
            bufferGraphics.dispose();
            bufferGraphics = null;
        }
        buffer = null;
        bufferWidth = 0;
        bufferHeight = 0;
    }

    /** Locates this overlay's HWND by process + exact title (retried). */
    private long findOwnHwnd(int tries, long sleepMillis) {
        for (int i = 0; i < tries; i++) {
            GameWindowTracker.WindowSnapshot candidate = GameWindowTracker.findByTitle(TITLE, hwnd);
            if (candidate != null) {
                return candidate.hwnd();
            }
            try {
                Thread.sleep(sleepMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return 0L;
    }

    /** Reads the current extended style and ORs the overlay bits in (never clears unknown bits). */
    private void applyStyle() {
        long handle = hwnd;
        if (handle == 0L) {
            return;
        }
        try {
            Win32.User32Core user32 = Win32.user32();
            HWND target = new HWND(new Pointer(handle));
            int style = user32.GetWindowLongW(target, Win32.GWL_EXSTYLE);
            int desired = style | Win32.WS_EX_LAYERED | Win32.WS_EX_NOACTIVATE;
            if (clickThrough) {
                desired |= Win32.WS_EX_TRANSPARENT;
            } else {
                desired &= ~Win32.WS_EX_TRANSPARENT;
            }
            if (desired != style) {
                user32.SetWindowLongW(target, Win32.GWL_EXSTYLE, desired);
            }
        } catch (Throwable ignored) {
            // style drift is cosmetic; the AWT flags still keep the window on top
        }
    }

    /** Physical/logical scale of the screen the window is shown on. */
    static double detectDeviceScale(Component component) {
        try {
            GraphicsConfiguration config = component != null && component.getGraphicsConfiguration() != null
                    ? component.getGraphicsConfiguration()
                    : GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice()
                    .getDefaultConfiguration();
            AffineTransform transform = config.getDefaultTransform();
            double sx = transform.getScaleX();
            double sy = transform.getScaleY();
            double scale = Math.max(sx, sy);
            return scale > 0.01 ? scale : 1.0d;
        } catch (Throwable t) {
            return 1.0d;
        }
    }

    // -------------------------------------------------------- screen capture

    /** BitBlt rop: SRCCOPY | CAPTUREBLT (CAPTUREBLT includes layered windows). */
    private static final int ROP_CAPTURE = 0x40CC0020;

    /** Reads one screen pixel (COLORREF 0x00BBGGRR) via GDI, 0x-1 on failure. */
    public static int screenPixel(int physicalX, int physicalY) {
        try {
            Win32.User32Core user32 = Win32.user32();
            Pointer hdc = user32.GetDC(null);
            if (hdc == null) {
                return -1;
            }
            try {
                return Win32.Gdi32Core.INSTANCE.GetPixel(hdc, physicalX, physicalY);
            } finally {
                user32.ReleaseDC(null, hdc);
            }
        } catch (Throwable t) {
            return -1;
        }
    }

    /**
     * Captures the composited screen region as seen by the user - including
     * layered (overlay) windows. Physical screen coordinates. Returns
     * 0x00RRGGBB ints row-major, or null on failure.
     */
    public static int[] captureScreen(int physicalX, int physicalY, int width, int height) {
        if (width <= 0 || height <= 0) {
            return null;
        }
        try {
            Win32.User32Core user32 = Win32.user32();
            Win32.Gdi32Core gdi = Win32.Gdi32Core.INSTANCE;
            Pointer screenDc = user32.GetDC(null);
            if (screenDc == null) {
                return null;
            }
            Pointer memDc = null;
            Pointer bitmap = null;
            Pointer previous = null;
            try {
                memDc = gdi.CreateCompatibleDC(screenDc);
                bitmap = gdi.CreateCompatibleBitmap(screenDc, width, height);
                if (memDc == null || bitmap == null) {
                    return null;
                }
                previous = gdi.SelectObject(memDc, bitmap);
                if (!gdi.BitBlt(memDc, 0, 0, width, height, screenDc, physicalX, physicalY, ROP_CAPTURE)) {
                    return null;
                }
                Win32.BITMAPINFO info = new Win32.BITMAPINFO();
                info.bmiHeader.biSize = 40;
                info.bmiHeader.biWidth = width;
                info.bmiHeader.biHeight = -height; // top-down rows
                info.bmiHeader.biPlanes = 1;
                info.bmiHeader.biBitCount = 32;
                info.bmiHeader.biCompression = 0; // BI_RGB
                info.bmiHeader.biSizeImage = width * height * 4;
                Memory pixels = new Memory((long) width * height * 4);
                int lines = gdi.GetDIBits(memDc, bitmap, 0, height, pixels, info, 0);
                if (lines != height) {
                    return null;
                }
                int[] argb = pixels.getIntArray(0, width * height);
                // BGRA dwords (alpha byte 0) -> keep RGB, drop the alpha byte
                for (int i = 0; i < argb.length; i++) {
                    argb[i] = argb[i] & 0x00FFFFFF;
                }
                return argb;
            } finally {
                if (previous != null) {
                    gdi.SelectObject(memDc, previous);
                }
                if (bitmap != null) {
                    gdi.DeleteObject(bitmap);
                }
                if (memDc != null) {
                    gdi.DeleteDC(memDc);
                }
                user32.ReleaseDC(null, screenDc);
            }
        } catch (Throwable t) {
            return null;
        }
    }
}
