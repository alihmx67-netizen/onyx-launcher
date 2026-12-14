package net.onyx.client.overlay;

import java.awt.Rectangle;
import java.util.Locale;

/**
 * Configuration + pure geometry helpers of the ONYX overlay.
 *
 * <p>Reads the control properties:</p>
 * <ul>
 *   <li>{@code onyx.overlay.enabled} - explicit off switch (default on
 *       inside a real game process only: {@code onyx.gameMainClass} present
 *       and {@code onyx.overlay.selftest} absent),</li>
 *   <li>{@code onyx.overlay.scale} - HUD scale multiplier, clamped to
 *       [0.5, 3.0] (default 1.0),</li>
 *   <li>{@code onyx.instanceLogsDir} - instance folder for reading
 *       {@code logs/onyx-game.log} (server address for the HUD; null keeps
 *       the honest dash).</li>
 * </ul>
 *
 * <p>Everything here is side-effect-free pure Java (no JNA, no AWT beyond
 * {@link Rectangle}), so the self-test can verify the property/rect logic
 * headlessly.</p>
 */
public final class OverlayConfig {

    public static final String ENABLED_PROPERTY = "onyx.overlay.enabled";
    public static final String SCALE_PROPERTY = "onyx.overlay.scale";
    public static final String INSTANCE_LOGS_DIR_PROPERTY = "onyx.instanceLogsDir";
    /** Set by the launcher for real game processes (see launcher pipeline). */
    public static final String GAME_MAIN_CLASS_PROPERTY = "onyx.gameMainClass";
    /** Set by self-test/CI runs to forbid overlay start in that process. */
    public static final String SELFTEST_PROPERTY = "onyx.overlay.selftest";

    /** Scale clamping range. */
    public static final double MIN_SCALE = 0.5;
    public static final double MAX_SCALE = 3.0;

    private final boolean enabled;
    private final double scale;
    private final String instanceLogsDir;

    public OverlayConfig(boolean enabled, double scale, String instanceLogsDir) {
        this.enabled = enabled;
        this.scale = clampScale(scale);
        this.instanceLogsDir = instanceLogsDir;
    }

    /** Reads the current system properties (explicit values win; defaults as documented). */
    public static OverlayConfig fromSystemProperties() {
        return new OverlayConfig(
                parseEnabled(System.getProperty(ENABLED_PROPERTY)),
                parseScale(System.getProperty(SCALE_PROPERTY), 1.0),
                System.getProperty(INSTANCE_LOGS_DIR_PROPERTY));
    }

    /** Explicit off switch; default true (the real-game gating is {@link #shouldStartInThisProcess()}). */
    public static boolean parseEnabled(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return true;
        }
        return Boolean.parseBoolean(raw.trim());
    }

    /** Parses and clamps a scale value; blank/invalid falls back to {@code fallback}. */
    public static double parseScale(String raw, double fallback) {
        if (raw == null || raw.trim().isEmpty()) {
            return clampScale(fallback);
        }
        try {
            return clampScale(Double.parseDouble(raw.trim()));
        } catch (NumberFormatException e) {
            return clampScale(fallback);
        }
    }

    public static double clampScale(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return 1.0;
        }
        return Math.max(MIN_SCALE, Math.min(MAX_SCALE, value));
    }

    /**
     * Whether this process is a "real game" for overlay purposes:
     * {@code onyx.gameMainClass} set by the launcher AND no self-test flag.
     */
    public static boolean isRealGameProcess() {
        return System.getProperty(GAME_MAIN_CLASS_PROPERTY) != null
                && System.getProperty(SELFTEST_PROPERTY) == null;
    }

    /** The complete start gate: real game process AND the explicit switch on. */
    public static boolean shouldStartInThisProcess() {
        return isRealGameProcess() && parseEnabled(System.getProperty(ENABLED_PROPERTY));
    }

    // -------------------------------------------------------------- accessors

    public boolean enabled() {
        return enabled;
    }

    public double scale() {
        return scale;
    }

    /** Raw value of {@code onyx.instanceLogsDir} (may be null). */
    public String instanceLogsDir() {
        return instanceLogsDir;
    }

    // ------------------------------------------------------------ rect math

    /**
     * Interprets a raw window rect: a window with a non-positive area or
     * absurd bounds is unusable and maps to {@code null} (nothing drawn).
     * Positions are clamped into the screen rectangle when one is given.
     */
    public static Rectangle sanitize(Rectangle rect, Rectangle screenBounds) {
        if (rect == null) {
            return null;
        }
        if (rect.width <= 0 || rect.height <= 0
                || rect.width > 32_768 || rect.height > 32_768) {
            return null;
        }
        Rectangle clamped = rect.getBounds();
        if (screenBounds != null) {
            // keep at least 32px of the window visible on screen
            if (clamped.x + clamped.width <= screenBounds.x + 32
                    || clamped.y + clamped.height <= screenBounds.y + 32) {
                return null;
            }
        }
        return clamped;
    }

    /** Relative element origin (0..1 of the window) mapped to window pixels. */
    public static float[] elementOrigin(Rectangle rect, double relativeX, double relativeY) {
        if (rect == null) {
            return new float[]{0f, 0f};
        }
        return new float[]{
                (float) (rect.x + relativeX * rect.width),
                (float) (rect.y + relativeY * rect.height)
        };
    }

    /** True when the two rects differ in any component (null-safe). */
    public static boolean rectChanged(Rectangle a, Rectangle b) {
        if (a == null || b == null) {
            return a != b;
        }
        return a.x != b.x || a.y != b.y || a.width != b.width || a.height != b.height;
    }

    @Override
    public String toString() {
        return "OverlayConfig{enabled=" + enabled
                + ", scale=" + String.format(Locale.ROOT, "%.2f", scale)
                + ", instanceLogsDir=" + (instanceLogsDir == null ? "null" : instanceLogsDir) + "}";
    }
}
