package net.onyx.client.hud.element;

import net.onyx.client.hud.HudElement;
import net.onyx.client.hud.HudRenderEnv;
import net.onyx.client.render.RenderContext;
import net.onyx.client.util.Colors;

import java.util.Locale;

/**
 * Facing direction display. Prefers the raw facing string from the data
 * provider; derives the compass sector from yaw when needed. Unknown
 * values render as "—".
 */
public final class DirectionHud extends HudElement {

    public DirectionHud() {
        super("direction", "Direction");
        setZOrder(27);
    }

    @Override
    public void renderElement(RenderContext ctx, HudRenderEnv env) {
        String raw = env.data().facing();
        Double yaw = env.data().yaw();
        String sector = sectorOf(raw, yaw);
        String yawText = yaw == null ? Colors.UNKNOWN_VALUE : String.format("%.0f°", yaw);
        renderTextPanel(ctx, env, java.util.Arrays.asList("Facing: " + sector + "  (" + yawText + ")"));
    }

    /** Compass sector: provider-provided label first, then yaw math, else dash. */
    static String sectorOf(String raw, Double yaw) {
        if (raw != null && !raw.trim().isEmpty()) {
            return raw.toUpperCase(Locale.ROOT);
        }
        if (yaw == null) {
            return Colors.UNKNOWN_VALUE;
        }
        double normalized = ((yaw % 360.0) + 360.0) % 360.0;
        String[] sectors = {"N", "NE", "E", "SE", "S", "SW", "W", "NW"};
        int index = (int) Math.round(normalized / 45.0) % 8;
        return sectors[index];
    }
}
