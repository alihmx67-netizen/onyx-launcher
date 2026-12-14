package net.onyx.client.hud.element;

import net.onyx.client.hud.HudElement;
import net.onyx.client.hud.HudRenderEnv;
import net.onyx.client.render.RenderContext;
import net.onyx.client.tracking.CpsTracker;


/**
 * Clicks-per-second display.
 *
 * <p>Counts real presses from the {@code OnKeyPress} event bus: the game
 * adapter posts mouse button presses as {@code OnKeyPress} using the GLFW
 * mouse-button codes (0 = left, 1 = right, 2 = middle). No synthetic
 * click is ever counted.</p>
 */
public final class CpsHud extends HudElement {

    public CpsHud() {
        super("cps", "CPS");
        setZOrder(21);
    }

    @Override
    public void renderElement(RenderContext ctx, HudRenderEnv env) {
        CpsTracker tracker = env.runtime() == null ? null : env.runtime().cps();
        long now = System.currentTimeMillis();
        String left = tracker == null ? CpsTracker.UNKNOWN : String.valueOf(tracker.leftCount(now));
        String right = tracker == null ? CpsTracker.UNKNOWN : String.valueOf(tracker.rightCount(now));
        renderTextPanel(ctx, env, java.util.Arrays.asList("L: " + left + "  R: " + right));
    }

    @Override
    public float defaultWidth() {
        return 58.0f;
    }
}
