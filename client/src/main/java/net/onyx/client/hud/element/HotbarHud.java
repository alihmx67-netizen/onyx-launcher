package net.onyx.client.hud.element;

import net.onyx.client.hud.HudElement;
import net.onyx.client.hud.HudRenderEnv;
import net.onyx.client.render.RenderContext;
import net.onyx.client.util.Colors;

import java.util.List;

/**
 * Hotbar display: nine item slot placeholders. Real item stacks come from
 * the game adapter; slots show their index and "—" until then.
 */
public final class HotbarHud extends HudElement {

    public HotbarHud() {
        super("hotbar", "Hotbar");
        setZOrder(13);
    }

    @Override
    public void renderElement(RenderContext ctx, HudRenderEnv env) {
        float px = originX(env);
        float py = originY(env);
        float scale = env.effectiveScale(this);
        float slot = 22.0f * scale;
        float gap = 2.0f * scale;
        float totalWidth = slot * 9 + gap * 8;

        setBounds(px, py, totalWidth, slot);

        List<String> items = env.data().hotbarItems();
        int accent = Colors.parseHex(colorHex());
        float opacity = (float) opacity();

        for (int i = 0; i < 9; i++) {
            float slotX = px + i * (slot + gap);
            String label;
            if (items != null && i < items.size() && items.get(i) != null) {
                label = items.get(i);
            } else {
                label = String.valueOf(i + 1) + ":" + Colors.UNKNOWN_VALUE;
            }
            ctx.drawItemStackPlaceholder(slotX, py, slot, label);
            ctx.outlineRect(slotX, py, slot, slot, Colors.withAlpha(accent, opacity), 1.0f);
        }
    }
}
