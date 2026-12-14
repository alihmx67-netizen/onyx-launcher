package net.onyx.client.util;

/**
 * Color helpers for the ONYX client (ARGB ints + {@code #RRGGBB} /
 * {@code #AARRGGBB} hex strings as used by settings and config files).
 */
public final class Colors {

    private Colors() {
    }

    /**
     * Parses a hex color. Accepts {@code #RRGGBB}, {@code RRGGBB},
     * {@code #AARRGGBB} and {@code AARRGGBB}.
     */
    public static int parseHex(String hex) {
        if (hex == null || hex.isEmpty()) {
            throw new IllegalArgumentException("empty hex color");
        }
        String value = hex.startsWith("#") ? hex.substring(1) : hex;
        if (value.length() == 6) {
            value = "FF" + value;
        }
        if (value.length() != 8) {
            throw new IllegalArgumentException("invalid hex color: " + hex);
        }
        return (int) Long.parseLong(value, 16);
    }

    /** Formats as {@code #RRGGBB} (alpha dropped). */
    public static String toHex(int argb) {
        return String.format("#%06X", argb & 0x00FFFFFF);
    }

    /** Formats as {@code #AARRGGBB}. */
    public static String toHexWithAlpha(int argb) {
        return String.format("#%08X", argb);
    }

    /** Replaces the alpha channel of a color. */
    public static int withAlpha(int argb, double opacity) {
        double clamped = Math.max(0.0, Math.min(1.0, opacity));
        int alpha = (int) Math.round(clamped * 255.0);
        return (argb & 0x00FFFFFF) | (alpha << 24);
    }

    /** Extracts the alpha channel as 0..1. */
    public static double alphaOf(int argb) {
        return ((argb >>> 24) & 0xFF) / 255.0;
    }

    /** Linear interpolation between two colors (per channel, including alpha). */
    public static int blend(int from, int to, double t) {
        double clamped = Math.max(0.0, Math.min(1.0, t));
        int a1 = (from >>> 24) & 0xFF, r1 = (from >>> 16) & 0xFF, g1 = (from >>> 8) & 0xFF, b1 = from & 0xFF;
        int a2 = (to >>> 24) & 0xFF, r2 = (to >>> 16) & 0xFF, g2 = (to >>> 8) & 0xFF, b2 = to & 0xFF;
        int a = (int) Math.round(a1 + (a2 - a1) * clamped);
        int r = (int) Math.round(r1 + (r2 - r1) * clamped);
        int g = (int) Math.round(g1 + (g2 - g1) * clamped);
        int b = (int) Math.round(b1 + (b2 - b1) * clamped);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /** Short label used by HUD elements when a value is unknown. */
    public static final String UNKNOWN_VALUE = "—";
}
