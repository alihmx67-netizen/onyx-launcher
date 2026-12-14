package net.onyx.client.perf;

import net.onyx.client.hud.HudElement;

import java.util.HashSet;
import java.util.Set;
import java.util.function.LongSupplier;

/**
 * Mandatory performance rules of the ONYX client.
 *
 * <ul>
 *   <li><b>No drawing while the game is hidden:</b> the property
 *       {@code onyx.gameHidden} (set by the game adapter when the window
 *       is minimized/occluded) stops all HUD rendering.</li>
 *   <li><b>Automatic scale:</b> screenHeight &gt; 1440 &rarr; 1.0,
 *       &gt; 1080 &rarr; 0.9, otherwise 0.85. A manual override wins over
 *       the automatic rule.</li>
 *   <li><b>Per-frame draw budget:</b> once the frame budget is exhausted,
 *       elements not yet drawn are skipped for this frame; elements fully
 *       outside the viewport are always culled.</li>
 * </ul>
 */
public final class PerformanceGuard {

    public static final String GAME_HIDDEN_PROPERTY = "onyx.gameHidden";

    /** Deterministic clock (defaults to {@code System::nanoTime}); injectable for tests. */
    private final LongSupplier clock;

    /** Explicit override of the hidden state; {@code null} = follow the system property. */
    private volatile Boolean gameHiddenOverride;

    /** Manual scale override; {@code null} = automatic by screenHeight. */
    private volatile Double manualScale;

    /** Extra HUD scale multiplier (overlay's {@code onyx.overlay.scale}); default 1.0. */
    private volatile double hudScaleMultiplier = 1.0;

    /** Frame budget in nanoseconds (default 2.5 ms). */
    private volatile long frameBudgetNanos = 2_500_000L;

    private volatile long frameStartNanos;
    private volatile double lastFrameMillis;
    private int drawnCount;
    private int culledCount;
    private int budgetSkippedCount;
    private int disabledCount;
    private int hiddenSkips;
    private final Set<String> elementErrors = new HashSet<>();

    public PerformanceGuard() {
        this(System::nanoTime);
    }

    public PerformanceGuard(LongSupplier clock) {
        this.clock = clock;
    }

    // -------------------------------------------------------------- hidden

    /** Raw system property check (the adapter sets {@code onyx.gameHidden}). */
    public static boolean isGameHiddenProperty() {
        return Boolean.parseBoolean(System.getProperty(GAME_HIDDEN_PROPERTY, "false"));
    }

    /** Test/tool override for the hidden state (wins over the property). */
    public void setGameHiddenOverride(Boolean hidden) {
        this.gameHiddenOverride = hidden;
    }

    public boolean gameHidden() {
        Boolean override = gameHiddenOverride;
        if (override != null) {
            return override;
        }
        return isGameHiddenProperty();
    }

    // --------------------------------------------------------------- scale

    /** Automatic screen scale rule; the manual override (if set) wins. */
    public double screenScale(float screenHeight) {
        Double manual = manualScale;
        if (manual != null) {
            return manual;
        }
        if (screenHeight > 1440) {
            return 1.0;
        }
        if (screenHeight > 1080) {
            return 0.9;
        }
        return 0.85;
    }

    public void setManualScale(Double manualScale) {
        this.manualScale = manualScale;
    }

    public Double manualScale() {
        return manualScale;
    }

    /**
     * Extra multiplier applied on top of the screen scale (used by the
     * overlay's {@code onyx.overlay.scale} property). 1.0 = no change.
     */
    public void setHudScaleMultiplier(double multiplier) {
        this.hudScaleMultiplier = multiplier > 0 ? multiplier : 1.0;
    }

    public double hudScaleMultiplier() {
        return hudScaleMultiplier;
    }

    // -------------------------------------------------------------- budget

    public void setFrameBudgetMillis(double millis) {
        if (millis < 0) {
            throw new IllegalArgumentException("frame budget must be >= 0 ms");
        }
        this.frameBudgetNanos = (long) (millis * 1_000_000.0);
    }

    public double frameBudgetMillis() {
        return frameBudgetNanos / 1_000_000.0;
    }

    /** Starts a frame: resets counters and records the frame start time. */
    public void beginFrame() {
        frameStartNanos = clock.getAsLong();
        drawnCount = 0;
        culledCount = 0;
        budgetSkippedCount = 0;
        disabledCount = 0;
    }

    /**
     * Whether the element may draw this frame: fails fast when the game is
     * hidden, culls elements fully outside the viewport (judged from the
     * element's current relative position, not stale render bounds) and
     * enforces the frame budget.
     */
    public boolean shouldDraw(HudElement element, float screenWidth, float screenHeight) {
        if (gameHidden()) {
            return false;
        }
        float[] bounds = element.lastBounds();
        float width = bounds[2];
        float height = bounds[3];
        if (width > 0 && height > 0) {
            // project the element's current position to pixels and cull when fully outside
            float originX = (float) (element.x() * screenWidth);
            float originY = (float) (element.y() * screenHeight);
            boolean offscreen = originX >= screenWidth || originX + width <= 0
                    || originY >= screenHeight || originY + height <= 0;
            if (offscreen) {
                culledCount++;
                return false;
            }
        }
        long elapsed = clock.getAsLong() - frameStartNanos;
        if (elapsed > frameBudgetNanos) {
            budgetSkippedCount++;
            return false;
        }
        return true;
    }

    /** Ends a frame and records its duration. */
    public void endFrame() {
        lastFrameMillis = (clock.getAsLong() - frameStartNanos) / 1_000_000.0;
    }

    // -------------------------------------------------------------- counters

    public void noteDisabled() {
        disabledCount++;
    }

    public void noteHiddenSkip() {
        hiddenSkips++;
    }

    public void noteElementError(String elementId) {
        elementErrors.add(elementId);
    }

    public int drawnCount() {
        return drawnCount;
    }

    /** Records one successful element draw (called by the HUD renderer). */
    public void noteDrawn() {
        drawnCount++;
    }

    public int culledCount() {
        return culledCount;
    }

    public int budgetSkippedCount() {
        return budgetSkippedCount;
    }

    public int disabledCount() {
        return disabledCount;
    }

    public int hiddenSkips() {
        return hiddenSkips;
    }

    public double lastFrameMillis() {
        return lastFrameMillis;
    }

    /** Element ids that threw during rendering (isolated, never fatal). */
    public Set<String> elementErrors() {
        return new HashSet<>(elementErrors);
    }
}
