package net.onyx.client.render;

/**
 * Abstract drawing surface of the ONYX client.
 *
 * <p>All client-side rendering (HUD elements, Click GUI, HUD editor,
 * notifications) goes exclusively through this interface, so the client
 * works with:
 * <ul>
 *   <li>{@link RecordingRenderContext} - records every call; used by the
 *       self-test and the HUD editor live preview, and</li>
 *   <li>the future {@link VanillaRenderAdapter} binding inside the game
 *       engine for real on-screen drawing.</li>
 * </ul>
 *
 * <p>Coordinates are in screen pixels (floats), colors are ARGB ints.
 * The interface is intentionally small and side-effect free so it can be
 * mapped 1:1 onto any game renderer.
 */
public interface RenderContext {

    /** Fills a rectangle with a solid ARGB color. */
    void fillRect(float x, float y, float width, float height, int argb);

    /** Draws a hollow rectangle outline with the given line thickness. */
    void outlineRect(float x, float y, float width, float height, int argb, float lineThickness);

    /** Fills a rectangle with a vertical two-color gradient. */
    void gradientRect(float x, float y, float width, float height, int argbTop, int argbBottom);

    /** Draws a single-line text at the top-left baseline position. */
    void drawText(float x, float y, String text, int argb, FontSpec font);

    /** Advance-width estimate of a text in the given font (layout purpose). */
    float textWidth(String text, FontSpec font);

    /**
     * Draws a labeled placeholder box for an icon. Icons are provided by
     * the game adapter later; until then this draws a honest labeled box.
     */
    void drawIconPlaceholder(float x, float y, float size, String label, int argb);

    /** Pushes a rectangular clip region (all drawing is limited to it). */
    void pushClip(float x, float y, float width, float height);

    /** Pops the most recent clip region pushed by {@link #pushClip}. */
    void popClip();

    /** Multiplies the opacity of all subsequent draw operations. */
    void setOpacity(float opacity);

    /** Current logical screen width in pixels. */
    float getScreenWidth();

    /** Current logical screen height in pixels. */
    float getScreenHeight();

    /**
     * Draws a labeled placeholder box for an item stack. Real item stacks
     * (sprites, counts, durability) come from the game adapter later.
     */
    void drawItemStackPlaceholder(float x, float y, float size, String itemLabel);
}
