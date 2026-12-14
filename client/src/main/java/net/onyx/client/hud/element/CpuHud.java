package net.onyx.client.hud.element;

import net.onyx.client.hud.HudElement;
import net.onyx.client.hud.HudRenderEnv;
import net.onyx.client.render.RenderContext;
import net.onyx.client.util.Colors;


/**
 * CPU load display. The JVM has no portable CPU-load API, so this element
 * shows "—" until the game adapter (or a real provider) supplies the
 * value. It never estimates or fakes a percentage.
 */
public final class CpuHud extends HudElement {

    public CpuHud() {
        super("cpu", "CPU");
        setZOrder(29);
    }

    @Override
    public void renderElement(RenderContext ctx, HudRenderEnv env) {
        Double cpu = env.data().cpuLoadPercent();
        String text = cpu == null
                ? "CPU: " + Colors.UNKNOWN_VALUE + " (adapter pending)"
                : String.format("CPU: %.0f%%", cpu);
        renderTextPanel(ctx, env, java.util.Arrays.asList(text));
    }

    @Override
    public float defaultWidth() {
        return 70.0f;
    }
}
