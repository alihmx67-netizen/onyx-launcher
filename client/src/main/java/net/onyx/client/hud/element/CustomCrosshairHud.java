package net.onyx.client.hud.element;

import net.onyx.client.hud.HudElement;
import net.onyx.client.hud.HudRenderEnv;
import net.onyx.client.render.RenderContext;
import net.onyx.client.util.Colors;

/**
 * Custom crosshair replacement: a configurable cross/plus shape drawn with
 * the element color. Purely cosmetic; drawn at the element origin (the
 * real center-of-screen placement is done by the adapter placement step).
 */
public final class CustomCrosshairHud extends HudElement {

    public CustomCrosshairHud() {
        super("custom_crosshair", "Custom Crosshair");
        setZOrder(40);
    }

    @Override
    public void renderElement(RenderContext ctx, HudRenderEnv env) {
        float px = originX(env);
        float py = originY(env);
        float scale = env.effectiveScale(this);

        float arm = 10.0f * scale;
        float thickness = 2.0f * scale;
        float size = arm * 2 + thickness;

        int accent = Colors.parseHex(colorHex());
        float opacity = (float) opacity();

        setBounds(px, py, size, size);

        float cx = px + size / 2.0f;
        float cy = py + size / 2.0f;

        ctx.fillRect(cx - thickness / 2, py, thickness, size, Colors.withAlpha(accent, opacity));
        ctx.fillRect(px, cy - thickness / 2, size, thickness, Colors.withAlpha(accent, opacity));

        float gap = thickness * 1.5f;
        ctx.fillRect(cx - gap / 2, cy - gap / 2, gap, gap, Colors.withAlpha(env.palette().bg, opacity));
    }
}
