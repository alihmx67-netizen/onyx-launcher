package net.onyx.client.hud.element;

import net.onyx.client.hud.HudElement;
import net.onyx.client.hud.HudRenderEnv;
import net.onyx.client.render.RenderContext;


/** Player X/Y/Z coordinates (real values come from the game adapter). */
public final class CoordinatesHud extends HudElement {

    public CoordinatesHud() {
        super("coordinates", "Coordinates");
        setZOrder(23);
    }

    @Override
    public void renderElement(RenderContext ctx, HudRenderEnv env) {
        String line = "X: " + orUnknown(env.data().posX(), "")
                + "  Y: " + orUnknown(env.data().posY(), "")
                + "  Z: " + orUnknown(env.data().posZ(), "");
        renderTextPanel(ctx, env, java.util.Arrays.asList(line));
    }

    @Override
    public float defaultWidth() {
        return 110.0f;
    }
}
