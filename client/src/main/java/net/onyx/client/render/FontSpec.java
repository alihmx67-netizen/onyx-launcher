package net.onyx.client.render;

/**
 * Font selector used by {@link RenderContext#drawText}. The client supports
 * three logical fonts; the real glyph rendering is chosen by the game
 * adapter later. Metrics here are deterministic approximations used for
 * layout and hit-testing (exact metrics come with the real renderer).
 */
public enum FontSpec {
    /** Standard client font (~6px per char in the metric approximation). */
    DEFAULT(6.0f),
    /** Bold variant (~7px per char). */
    BOLD(7.0f),
    /** Monospace variant (~8px per char). */
    MONO(8.0f),
    /** Large menu heading (~12px per char in the metric approximation). */
    TITLE(12.0f),
    /** Minecraft-style button label (~8px per char). */
    BUTTON(8.0f);

    private final float charWidth;

    FontSpec(float charWidth) {
        this.charWidth = charWidth;
    }

    /** Deterministic approximate advance width of a string in this font. */
    public float measure(String text) {
        if (text == null) {
            return 0.0f;
        }
        return text.length() * charWidth;
    }

    /** Parses a font name (case-insensitive); unknown names fall back to DEFAULT. */
    public static FontSpec parse(String name) {
        if (name != null) {
            for (FontSpec spec : values()) {
                if (spec.name().equalsIgnoreCase(name.trim())) {
                    return spec;
                }
            }
        }
        return DEFAULT;
    }
}
