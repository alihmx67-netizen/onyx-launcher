package net.onyx.client.overlay;

import net.onyx.client.render.FontSpec;
import net.onyx.client.render.RenderContext;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The REAL {@link RenderContext}: draws every client operation through a
 * {@link Graphics2D} on the overlay window surface.
 *
 * <p>This is the piece that makes the ONYX HUD actually appear over the
 * game window - the same 18 HUD elements, the same Click GUI and the same
 * active theme palette (no element or theme was modified).</p>
 *
 * <p>Coordinate space: the overlay content area, 1:1 with the game window
 * client rect (logical AWT pixels). {@code drawText} treats {@code y} as
 * the TOP of the text line (the client stacks text lines from the top);
 * text metrics come from the real AWT font, so panels self-size
 * consistently. Per-pixel alpha + antialiasing are enabled.</p>
 */
public final class AwtRenderContext implements RenderContext {

    /** Line-height-matched AWT font size (see class javadoc for the honest tradeoff). */
    public static final int FONT_SIZE = 9;

    private final Graphics2D g;
    private final int width;
    private final int height;
    private final Deque<Object> clipStack = new ArrayDeque<>();
    /** Marker for "no clip was active" (Graphics2D.getClip() may return null). */
    private static final Object NO_CLIP = new Object();
    private final Map<FontSpec, Font> fonts = new ConcurrentHashMap<>();
    private float opacity = 1.0f;

    public AwtRenderContext(Graphics2D graphics, int width, int height) {
        if (graphics == null) {
            throw new IllegalArgumentException("graphics is required");
        }
        this.g = graphics;
        this.width = width;
        this.height = height;
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_SPEED);
    }

    // ----------------------------------------------------------- operations

    @Override
    public void fillRect(float x, float y, float width, float height, int argb) {
        if (width <= 0 || height <= 0) {
            return;
        }
        begin(argb);
        g.fillRect(Math.round(x), Math.round(y), Math.round(width), Math.round(height));
    }

    @Override
    public void outlineRect(float x, float y, float width, float height, int argb, float lineThickness) {
        if (width <= 0 || height <= 0) {
            return;
        }
        begin(argb);
        float thickness = Math.max(0.5f, lineThickness);
        g.setStroke(new BasicStroke(thickness));
        float inset = thickness / 2.0f;
        g.drawRect(Math.round(x + inset), Math.round(y + inset),
                Math.max(1, Math.round(width - thickness)), Math.max(1, Math.round(height - thickness)));
    }

    @Override
    public void gradientRect(float x, float y, float width, float height, int argbTop, int argbBottom) {
        if (width <= 0 || height <= 0) {
            return;
        }
        applyOpacity();
        g.setPaint(new GradientPaint(x, y, toColor(argbTop), x, y + height, toColor(argbBottom)));
        try {
            g.fillRect(Math.round(x), Math.round(y), Math.round(width), Math.round(height));
        } finally {
            g.setPaint(null);
        }
    }

    @Override
    public void drawText(float x, float y, String text, int argb, FontSpec font) {
        if (text == null || text.isEmpty()) {
            return;
        }
        begin(argb);
        Font f = fontFor(font);
        g.setFont(f);
        FontMetrics metrics = g.getFontMetrics(f);
        g.drawString(text, x, y + metrics.getAscent()); // y = top of the line
    }

    @Override
    public float textWidth(String text, FontSpec font) {
        if (text == null || text.isEmpty()) {
            return 0f;
        }
        Font f = fontFor(font);
        return g.getFontMetrics(f).stringWidth(text);
    }

    @Override
    public void drawIconPlaceholder(float x, float y, float size, String label, int argb) {
        fillRect(x, y, size, size, withAlpha(argb, 0.35f));
        outlineRect(x, y, size, size, argb, 1.0f);
        if (label != null && !label.isEmpty()) {
            FontSpec spec = FontSpec.DEFAULT;
            float tw = textWidth(label, spec);
            drawText(x + Math.max(0, (size - tw) / 2.0f), y + size / 2.0f - 4, label,
                    withAlpha(0xFFFFFFFF, 0.9f), spec);
        }
    }

    @Override
    public void pushClip(float x, float y, float width, float height) {
        Shape previous = g.getClip();
        clipStack.push(previous == null ? NO_CLIP : previous);
        g.setClip(Math.round(x), Math.round(y), Math.max(0, Math.round(width)), Math.max(0, Math.round(height)));
    }

    @Override
    public void popClip() {
        Object previous = clipStack.isEmpty() ? NO_CLIP : clipStack.pop();
        g.setClip(previous instanceof Shape ? (Shape) previous : null);
    }

    @Override
    public void setOpacity(float opacity) {
        this.opacity = Math.max(0.0f, Math.min(1.0f, opacity));
    }

    @Override
    public float getScreenWidth() {
        return width;
    }

    @Override
    public float getScreenHeight() {
        return height;
    }

    @Override
    public void drawItemStackPlaceholder(float x, float y, float size, String itemLabel) {
        drawIconPlaceholder(x, y, size, itemLabel == null ? "?" : itemLabel, 0xFF888888);
    }

    // ------------------------------------------------------------- internals

    /** Applies color + current opacity to the graphics before an op. */
    private void begin(int argb) {
        applyOpacity();
        g.setColor(toColor(argb));
        g.setStroke(new BasicStroke(1.0f));
    }

    private void applyOpacity() {
        float effective = Math.max(0.0f, Math.min(1.0f, opacity));
        g.setComposite(AlphaComposite.SrcOver.derive(effective));
    }

    /** Font for a spec, cached per context. */
    private Font fontFor(FontSpec spec) {
        FontSpec key = spec == null ? FontSpec.DEFAULT : spec;
        return fonts.computeIfAbsent(key, k -> {
            switch (k) {
                case BOLD:
                    return new Font(Font.SANS_SERIF, Font.BOLD, FONT_SIZE);
                case MONO:
                    return new Font(Font.MONOSPACED, Font.PLAIN, FONT_SIZE);
                case TITLE:
                    return new Font(Font.SANS_SERIF, Font.BOLD, 18);
                case BUTTON:
                    return new Font(Font.SANS_SERIF, Font.PLAIN, 12);
                default:
                    return new Font(Font.SANS_SERIF, Font.PLAIN, FONT_SIZE);
            }
        });
    }

    private static Color toColor(int argb) {
        return new Color(argb, true);
    }

    /** Multiplies an ARGB color's alpha (used by placeholders). */
    private static int withAlpha(int argb, float factor) {
        int alpha = (int) (((argb >>> 24) & 0xFF) * Math.max(0f, Math.min(1f, factor)));
        return (argb & 0x00FFFFFF) | (alpha << 24);
    }
}
