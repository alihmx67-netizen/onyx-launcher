package net.onyx.client.hud.element;

import net.onyx.client.hud.HudElement;
import net.onyx.client.hud.HudRenderEnv;
import net.onyx.client.render.RenderContext;


/** FPS display. Shows an explicit dash until a real data provider is installed. */
public final class FpsHud extends HudElement {

    public FpsHud() {
        super("fps", "FPS");
        setZOrder(20);
    }

    @Override
    public void renderElement(RenderContext ctx, HudRenderEnv env) {
        Integer fps = env.data().fps();
        renderTextPanel(ctx, env, java.util.Arrays.asList("FPS: " + orUnknown(fps, "")));
    }

    @Override
    public float defaultWidth() {
        return 42.0f;
    }
}
