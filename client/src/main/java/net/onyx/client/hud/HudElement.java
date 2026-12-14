package net.onyx.client.hud;

import net.onyx.client.render.FontSpec;
import net.onyx.client.render.RenderContext;
import net.onyx.client.util.Colors;

import java.util.List;
import java.util.Map;

/**
 * Base class of every HUD element.
 *
 * <p>Position is stored relative to the screen (x/y in 0..1) so the layout
 * survives resolution changes. Each element renders itself through the
 * abstract {@link RenderContext} only - never through engine types - and
 * reports its computed pixel bounds after rendering; the HUD editor uses
 * these bounds for hit-testing and dragging.</p>
 */
public abstract class HudElement {

    /** Line height (in scale units) used by the shared text panel renderer. */
    public static final float LINE_HEIGHT = 10.0f;

    private final String id;
    private final String title;

    private double x;
    private double y;
    private double scale = 1.0;
    private double opacity = 1.0;
    private String colorHex = "#A855F7";
    private String font = "DEFAULT";
    private boolean enabled = true;
    private int zOrder = 10;

    /** Absolute pixel bounds of the last render (for editor hit-testing). */
    private float lastX;
    private float lastY;
    private float lastW;
    private float lastH;

    protected HudElement(String id, String title) {
        if (id == null || !id.matches("[a-z][a-z0-9_-]{1,63}")) {
            throw new IllegalArgumentException("invalid hud element id: " + id);
        }
        this.id = id;
        this.title = title == null || title.trim().isEmpty() ? id : title;
    }

    // ------------------------------------------------------------- rendering

    /** Draws the element (background panel optional, content mandatory). */
    public abstract void renderElement(RenderContext ctx, HudRenderEnv env);

    /**
     * Shared renderer for text-style elements: a panel with a title line
     * (element color) plus data lines (text color), "—" for unknown values.
     * Sets the element bounds for the editor.
     */
    protected final void renderTextPanel(RenderContext ctx, HudRenderEnv env, List<String> lines) {
        float px = originX(env);
        float py = originY(env);
        float scale = env.effectiveScale(this);
        FontSpec spec = FontSpec.parse(font);

        float maxTextWidth = ctx.textWidth(title, spec);
        for (String line : lines) {
            maxTextWidth = Math.max(maxTextWidth, ctx.textWidth(line, spec));
        }
        float padding = 3.0f * scale;
        float width = maxTextWidth + padding * 2.0f;
        float height = (lines.size() + 1) * lineHeight(scale) + padding * 2.0f;

        int accent = Colors.parseHex(colorHex);
        float opacity = (float) opacity();

        ctx.setOpacity(opacity);
        ctx.fillRect(px - padding, py - padding, width, height, Colors.withAlpha(env.palette().panel, opacity));
        ctx.outlineRect(px - padding, py - padding, width, height, Colors.withAlpha(accent, opacity), 1.0f);

        float textY = py;
        ctx.drawText(px, textY, title, Colors.withAlpha(accent, opacity), spec);
        textY += lineHeight(scale);
        for (String line : lines) {
            ctx.drawText(px, textY, line, Colors.withAlpha(env.palette().text, opacity), spec);
            textY += lineHeight(scale);
        }
        ctx.setOpacity(1.0f);

        setBounds(px - padding, py - padding, width, height);
    }

    /** Formats an unknown value as an explicit dash. */
    protected static String orUnknown(Integer value, String suffix) {
        return value == null ? Colors.UNKNOWN_VALUE : value + suffix;
    }

    /** Formats an unknown value as an explicit dash. */
    protected static String orUnknown(Double value, String suffix) {
        return value == null ? Colors.UNKNOWN_VALUE : String.format("%.1f%s", value, suffix);
    }

    /** Formats an unknown string value as an explicit dash. */
    protected static String orUnknown(String value) {
        return value == null ? Colors.UNKNOWN_VALUE : value;
    }

    /** Formats an unknown long value as an explicit dash. */
    protected static String orUnknown(Long value, String suffix) {
        return value == null ? Colors.UNKNOWN_VALUE : value + suffix;
    }

    /** Line height for the given effective scale. */
    public static float lineHeight(float scale) {
        return LINE_HEIGHT * scale;
    }

    // -------------------------------------------------------------- geometry

    /** Screen-space x origin of this element for the current env. */
    public float originX(HudRenderEnv env) {
        return (float) (x * env.screenWidth());
    }

    /** Screen-space y origin of this element for the current env. */
    public float originY(HudRenderEnv env) {
        return (float) (y * env.screenHeight());
    }

    /** Reports pixel bounds after a render (editor hit-testing). */
    protected final void setBounds(float x, float y, float width, float height) {
        this.lastX = x;
        this.lastY = y;
        this.lastW = width;
        this.lastH = height;
    }

    /** Whether the absolute pixel point is inside the last rendered bounds. */
    public boolean containsPoint(float px, float py) {
        return px >= lastX && px <= lastX + lastW && py >= lastY && py <= lastY + lastH;
    }

    /** Center of the last rendered bounds (used to start editor drags). */
    public float[] lastCenter() {
        return new float[]{lastX + lastW / 2.0f, lastY + lastH / 2.0f};
    }

    /** Last rendered bounds as {x, y, w, h} in pixels. */
    public float[] lastBounds() {
        return new float[]{lastX, lastY, lastW, lastH};
    }

    /** Rough default width in scale units, used before the first render. */
    public float defaultWidth() {
        return 60.0f;
    }

    // ------------------------------------------------------------ properties

    public String id() {
        return id;
    }

    public String title() {
        return title;
    }

    /** Relative x position (0..1). */
    public double x() {
        return x;
    }

    public void setX(double value) {
        this.x = clamp01(value);
    }

    /** Relative y position (0..1). */
    public double y() {
        return y;
    }

    public void setY(double value) {
        this.y = clamp01(value);
    }

    private static double clamp01(double value) {
        return Math.max(0.0, Math.min(1.0, value));
    }

    /** Element-local scale (multiplied with the global screen factor). */
    public double scale() {
        return scale;
    }

    public void setScale(double value) {
        this.scale = Math.max(0.25, Math.min(3.0, value));
    }

    /** Element opacity (0..1). */
    public double opacity() {
        return opacity;
    }

    public void setOpacity(double value) {
        this.opacity = Math.max(0.05, Math.min(1.0, value));
    }

    /** Accent/border color as hex string. */
    public String colorHex() {
        return colorHex;
    }

    public void setColorHex(String hex) {
        this.colorHex = Colors.toHex(Colors.parseHex(hex));
    }

    public void setColorArgb(int argb) {
        this.colorHex = Colors.toHex(argb);
    }

    /** Font name (DEFAULT/BOLD/MONO). */
    public String font() {
        return font;
    }

    public void setFont(String fontName) {
        this.font = FontSpec.parse(fontName).name();
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean value) {
        this.enabled = value;
    }

    public int zOrder() {
        return zOrder;
    }

    public void setZOrder(int value) {
        this.zOrder = value;
    }

    // ---------------------------------------------------------- persistence

    /** Layout fields shared by every element. */
    public final Map<String, Object> layoutToJson() {
        Map<String, Object> map = new java.util.LinkedHashMap<>();
        map.put("x", x);
        map.put("y", y);
        map.put("scale", scale);
        map.put("opacity", opacity);
        map.put("color", colorHex);
        map.put("font", font);
        map.put("enabled", enabled);
        map.put("z", zOrder);
        writeExtra(map);
        return map;
    }

    public final void layoutFromJson(Map<String, Object> map) {
        if (map == null) {
            return;
        }
        setX(net.onyx.client.util.Json.getDouble(map, "x", x));
        setY(net.onyx.client.util.Json.getDouble(map, "y", y));
        setScale(net.onyx.client.util.Json.getDouble(map, "scale", scale));
        setOpacity(net.onyx.client.util.Json.getDouble(map, "opacity", opacity));
        setColorHex(net.onyx.client.util.Json.getString(map, "color", colorHex));
        setFont(net.onyx.client.util.Json.getString(map, "font", font));
        setEnabled(net.onyx.client.util.Json.getBoolean(map, "enabled", enabled));
        setZOrder(net.onyx.client.util.Json.getInt(map, "z", zOrder));
        readExtra(map);
    }

    /** Hook for element-specific data (e.g. waypoints); default: none. */
    protected void writeExtra(Map<String, Object> map) {
    }

    /** Hook for element-specific data; default: none. */
    protected void readExtra(Map<String, Object> map) {
    }

    @Override
    public String toString() {
        return id + (enabled ? "" : " (hidden)");
    }
}
