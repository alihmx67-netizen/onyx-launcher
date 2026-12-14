package net.onyx.client.theme;

import net.onyx.client.util.Colors;
import net.onyx.client.util.Json;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Client theming: six complete ONYX themes, each a full palette (bg, panel,
 * accent, accent2, text, danger) plus an animated transition. The active
 * theme is stored in the client config.
 */
public final class ClientTheme {

    /** The six built-in themes. */
    public enum ThemeId {
        ONYX_PURPLE("#160B22", "#241239", "#A855F7", "#C084FC", "#F3E8FF", "#EF4444"),
        ONYX_DARK("#0F1115", "#1A1D24", "#3B82F6", "#60A5FA", "#E5E7EB", "#DC2626"),
        ONYX_CYBER("#03141B", "#06232E", "#00E5FF", "#00FF9C", "#D7FDFF", "#FF3860"),
        ONYX_NEON("#120018", "#230030", "#FF00E5", "#39FF14", "#FDE9FF", "#FF1744"),
        ONYX_MINIMAL("#FAFAFA", "#EFEFEF", "#333333", "#777777", "#1A1A1A", "#B91C1C"),
        ONYX_CLASSIC("#1B1B1B", "#2B2B2B", "#D4AF37", "#F0D98C", "#F5F0E1", "#8B0000");

        final Palette palette;

        ThemeId(String bg, String panel, String accent, String accent2, String text, String danger) {
            this.palette = new Palette(bg, panel, accent, accent2, text, danger);
        }

        public Palette palette() {
            return palette;
        }

        /** Parses a theme name (case-insensitive); unknown falls back to ONYX_PURPLE. */
        public static ThemeId parse(String name) {
            if (name != null) {
                for (ThemeId theme : values()) {
                    if (theme.name().equalsIgnoreCase(name.trim())) {
                        return theme;
                    }
                }
            }
            return ONYX_PURPLE;
        }
    }

    /** Immutable color palette of a theme (ARGB ints). */
    public static final class Palette {
        public final int bg;
        public final int panel;
        public final int accent;
        public final int accent2;
        public final int text;
        public final int danger;

        Palette(String bg, String panel, String accent, String accent2, String text, String danger) {
            this.bg = Colors.parseHex(bg);
            this.panel = Colors.parseHex(panel);
            this.accent = Colors.parseHex(accent);
            this.accent2 = Colors.parseHex(accent2);
            this.text = Colors.parseHex(text);
            this.danger = Colors.parseHex(danger);
        }

        Palette(int bg, int panel, int accent, int accent2, int text, int danger) {
            this.bg = bg;
            this.panel = panel;
            this.accent = accent;
            this.accent2 = accent2;
            this.text = text;
            this.danger = danger;
        }

        /** Linear blend between two palettes (for theme transitions). */
        public Palette blend(Palette other, double t) {
            return new Palette(
                    Colors.blend(bg, other.bg, t),
                    Colors.blend(panel, other.panel, t),
                    Colors.blend(accent, other.accent, t),
                    Colors.blend(accent2, other.accent2, t),
                    Colors.blend(text, other.text, t),
                    Colors.blend(danger, other.danger, t));
        }
    }

    /** Duration of the animated theme crossfade (ms). */
    public static final long TRANSITION_MILLIS = 180;

    private ThemeId current = ThemeId.ONYX_PURPLE;
    private ThemeId previous = ThemeId.ONYX_PURPLE;
    private long transitionStartMillis = Long.MIN_VALUE / 4;

    /** Switches the active theme and starts a smooth transition. */
    public void setTheme(ThemeId theme) {
        if (theme == null || theme == current) {
            return;
        }
        previous = current;
        current = theme;
        transitionStartMillis = System.currentTimeMillis();
    }

    public void setTheme(String themeName) {
        setTheme(ThemeId.parse(themeName));
    }

    public ThemeId currentTheme() {
        return current;
    }

    /**
     * Current palette, blended during an active transition. Calling
     * {@link #transitionDone()} finishes an ongoing transition.
     */
    public Palette palette(long nowMillis) {
        long elapsed = nowMillis - transitionStartMillis;
        if (elapsed >= TRANSITION_MILLIS) {
            return current.palette;
        }
        if (elapsed <= 0) {
            return previous.palette;
        }
        double t = elapsed / (double) TRANSITION_MILLIS;
        return previous.palette.blend(current.palette, t);
    }

    /** Whether the current transition has finished. */
    public boolean transitionDone(long nowMillis) {
        return nowMillis - transitionStartMillis >= TRANSITION_MILLIS;
    }

    /** Skips to the end of the transition (used on load). */
    public void snapToCurrent() {
        transitionStartMillis = Long.MIN_VALUE / 4;
    }

    // ------------------------------------------------------------ persistence

    public Map<String, Object> toJson() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("theme", current.name());
        return map;
    }

    public void fromJson(Map<String, Object> map) {
        if (map != null) {
            setTheme(Json.getString(map, "theme", current.name()));
            snapToCurrent();
        }
    }
}
