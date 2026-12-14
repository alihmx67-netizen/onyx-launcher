package net.onyx.client.hud.element;

import net.onyx.client.hud.HudElement;
import net.onyx.client.hud.HudRenderEnv;
import net.onyx.client.render.RenderContext;
import net.onyx.client.util.Colors;

import java.util.ArrayList;
import java.util.List;

/**
 * Performance monitor: FPS, last frame time, guard counters and draw
 * budget. Reads its numbers from the real {@code PerformanceGuard}
 * statistics and the data provider - no invented values.
 */
public final class PerformanceMonitorHud extends HudElement {

    public PerformanceMonitorHud() {
        super("performance_monitor", "Performance Monitor");
        setZOrder(45);
    }

    @Override
    public void renderElement(RenderContext ctx, HudRenderEnv env) {
        List<String> lines = new ArrayList<>();
        Integer fps = env.data().fps();
        lines.add("FPS: " + orUnknown(fps, ""));

        if (env.runtime() != null) {
            net.onyx.client.perf.PerformanceGuard guard = env.runtime().guard();
            lines.add(String.format("Frame: %.2f ms", guard.lastFrameMillis()));
            lines.add("Drawn: " + guard.drawnCount() + "  Culled: " + guard.culledCount()
                    + "  Skipped: " + guard.budgetSkippedCount());
            lines.add(String.format("Budget: %.2f ms", guard.frameBudgetMillis()));
        } else {
            lines.add("Frame: " + Colors.UNKNOWN_VALUE);
        }
        renderTextPanel(ctx, env, lines);
    }

    @Override
    public float defaultWidth() {
        return 150.0f;
    }
}
