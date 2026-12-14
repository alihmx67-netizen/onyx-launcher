package net.onyx.client.hud.element;

import net.onyx.client.hud.ClientDataProvider;
import net.onyx.client.hud.HudElement;
import net.onyx.client.hud.HudRenderEnv;
import net.onyx.client.render.RenderContext;
import net.onyx.client.util.Colors;

import java.util.ArrayList;
import java.util.List;

/** Active status effects list (real effects come from the game adapter). */
public final class PotionEffectsHud extends HudElement {

    public PotionEffectsHud() {
        super("potion_effects", "Effects");
        setZOrder(26);
    }

    @Override
    public void renderElement(RenderContext ctx, HudRenderEnv env) {
        List<ClientDataProvider.PotionEffect> effects = env.data().effects();
        List<String> lines = new ArrayList<>();
        if (effects == null) {
            lines.add(Colors.UNKNOWN_VALUE + " (adapter pending)");
        } else if (effects.isEmpty()) {
            lines.add("(none active)");
        } else {
            for (ClientDataProvider.PotionEffect effect : effects) {
                if (effect == null) {
                    continue;
                }
                String amplifier = effect.amplifier() > 0 ? " " + roman(effect.amplifier() + 1) : "";
                lines.add(effect.name() + amplifier + " (" + duration(effect.durationSeconds()) + ")");
            }
        }
        renderTextPanel(ctx, env, lines);
    }

    private static String duration(int seconds) {
        if (seconds < 0) {
            return "?";
        }
        return String.format("%d:%02d", seconds / 60, seconds % 60);
    }

    private static String roman(int number) {
        if (number == 1) {
            return "I";
        }
        if (number == 2) {
            return "II";
        }
        if (number == 3) {
            return "III";
        }
        if (number == 4) {
            return "IV";
        }
        if (number == 5) {
            return "V";
        }
        return "x" + number;
    }

    @Override
    public float defaultWidth() {
        return 90.0f;
    }
}
