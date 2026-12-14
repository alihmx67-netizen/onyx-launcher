package net.onyx.client.hud.element;

import net.onyx.client.hud.HudElement;
import net.onyx.client.hud.HudRenderEnv;
import net.onyx.client.render.RenderContext;
import net.onyx.client.util.Colors;


/**
 * GPU name display. GPU identification requires engine/driver access, so
 * this element shows "—" until the game adapter provides the value.
 */
public final class GpuHud extends HudElement {

    public GpuHud() {
        super("gpu", "GPU");
        setZOrder(30);
    }

    @Override
    public void renderElement(RenderContext ctx, HudRenderEnv env) {
        String gpu = env.data().gpuName();
        String text = gpu == null ? "GPU: " + Colors.UNKNOWN_VALUE + " (adapter pending)" : "GPU: " + gpu;
        renderTextPanel(ctx, env, java.util.Arrays.asList(text));
    }

    @Override
    public float defaultWidth() {
        return 80.0f;
    }
}
