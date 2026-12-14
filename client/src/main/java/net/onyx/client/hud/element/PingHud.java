package net.onyx.client.hud.element;

import net.onyx.client.hud.HudElement;
import net.onyx.client.hud.HudRenderEnv;
import net.onyx.client.render.RenderContext;


/** Network ping display (server-provided value once the adapter exists). */
public final class PingHud extends HudElement {

    public PingHud() {
        super("ping", "Ping");
        setZOrder(22);
    }

    @Override
    public void renderElement(RenderContext ctx, HudRenderEnv env) {
        Integer ping = env.data().pingMs();
        renderTextPanel(ctx, env, java.util.Arrays.asList("Ping: " + orUnknown(ping, " ms")));
    }

    @Override
    public float defaultWidth() {
        return 62.0f;
    }
}
