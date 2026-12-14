package net.onyx.client.hud.element;

import net.onyx.client.hud.ClientDataProvider;
import net.onyx.client.hud.HudElement;
import net.onyx.client.hud.HudRenderEnv;
import net.onyx.client.render.FontSpec;
import net.onyx.client.render.RenderContext;
import net.onyx.client.util.Colors;

import java.util.List;

/**
 * Armor status: four icon placeholder slots with durability numbers.
 * Real item sprites come from the game adapter; the placeholders are
 * labeled so nothing pretends to be a real item icon.
 */
public final class ArmorStatusHud extends HudElement {

    public ArmorStatusHud() {
        super("armor_status", "Armor Status");
        setZOrder(25);
    }

    @Override
    public void renderElement(RenderContext ctx, HudRenderEnv env) {
        float px = originX(env);
        float py = originY(env);
        float scale = env.effectiveScale(this);
        float slot = 20.0f * scale;
        float gap = 2.0f * scale;

        List<ClientDataProvider.ArmorPiece> armor = env.data().armor();

        setBounds(px, py, slot * 4 + gap * 3, slot + 14.0f * scale);

        int accent = Colors.parseHex(colorHex());
        float opacity = (float) opacity();

        for (int i = 0; i < 4; i++) {
            float slotX = px + i * (slot + gap);
            String label = slotName(i);
            String durability = Colors.UNKNOWN_VALUE;
            if (armor != null && i < armor.size() && armor.get(i) != null) {
                label = armor.get(i).name();
                durability = armor.get(i).durability() + "/" + armor.get(i).maxDurability();
            }
            ctx.drawIconPlaceholder(slotX, py, slot, label, Colors.withAlpha(accent, opacity));
            ctx.drawText(slotX, py + slot + 1.0f, durability, Colors.withAlpha(env.palette().text, opacity),
                    FontSpec.DEFAULT);
        }
    }

    private static String slotName(int index) {
        if (index == 0) {
            return "helmet";
        }
        if (index == 1) {
            return "chestplate";
        }
        if (index == 2) {
            return "leggings";
        }
        return "boots";
    }
}
