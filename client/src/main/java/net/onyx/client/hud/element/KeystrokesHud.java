package net.onyx.client.hud.element;

import net.onyx.client.hud.HudElement;
import net.onyx.client.hud.HudRenderEnv;
import net.onyx.client.render.FontSpec;
import net.onyx.client.render.RenderContext;
import net.onyx.client.tracking.KeystrokeTracker;
import net.onyx.client.util.Colors;

/**
 * WASD / mouse keystrokes display.
 *
 * <p>Honest limitation: the current ONYX API only offers {@code OnKeyPress};
 * there is no key-release event yet. A key therefore stays "pressed" for a
 * short hold window ({@link KeystrokeTracker#HOLD_MILLIS} ms) after a press,
 * until a release event is added to the API. No fake long-press state is
 * invented beyond that.</p>
 */
public final class KeystrokesHud extends HudElement {

    private static final int GLFW_W = 87;
    private static final int GLFW_A = 65;
    private static final int GLFW_S = 83;
    private static final int GLFW_D = 68;
    private static final int GLFW_LMB = 0;
    private static final int GLFW_RMB = 1;

    public KeystrokesHud() {
        super("keystrokes", "Keystrokes");
        setZOrder(24);
    }

    @Override
    public void renderElement(RenderContext ctx, HudRenderEnv env) {
        float px = originX(env);
        float py = originY(env);
        float scale = env.effectiveScale(this);
        float box = 18.0f * scale;
        float gap = 2.0f * scale;

        KeystrokeTracker keys = env.runtime() == null ? null : env.runtime().keystrokes();
        long now = System.currentTimeMillis();

        setBounds(px, py, box * 3 + gap * 2, box * 3 + gap * 2 + box);

        int accent = Colors.parseHex(colorHex());
        float opacity = (float) opacity();
        int panel = Colors.withAlpha(env.palette().panel, opacity);

        float wX = px + box + gap;
        float wY = py;
        float aX = px;
        float sX = px + box + gap;
        float dX = px + (box + gap) * 2;
        float row2 = py + box + gap;
        float mouseRow = row2 + box + gap;

        drawKey(ctx, panel, accent, opacity, wX, wY, box, "W", keys != null && keys.isDown(GLFW_W, now));
        drawKey(ctx, panel, accent, opacity, aX, row2, box, "A", keys != null && keys.isDown(GLFW_A, now));
        drawKey(ctx, panel, accent, opacity, sX, row2, box, "S", keys != null && keys.isDown(GLFW_S, now));
        drawKey(ctx, panel, accent, opacity, dX, row2, box, "D", keys != null && keys.isDown(GLFW_D, now));
        drawKey(ctx, panel, accent, opacity, px, mouseRow, (box * 3 + gap * 2 - gap) / 2, "LMB",
                keys != null && keys.isDown(GLFW_LMB, now));
        drawKey(ctx, panel, accent, opacity, px + (box * 3 + gap * 2 - gap) / 2 + gap, mouseRow,
                (box * 3 + gap * 2 - gap) / 2, "RMB", keys != null && keys.isDown(GLFW_RMB, now));
    }

    private void drawKey(RenderContext ctx, int panel, int accent, float opacity,
                         float x, float y, float size, String label, boolean down) {
        if (down) {
            ctx.fillRect(x, y, size, size, Colors.withAlpha(accent, opacity));
            ctx.drawText(x + size / 2 - ctx.textWidth(label, FontSpec.DEFAULT) / 2, y + size / 2 - 4,
                    label, Colors.withAlpha(0xFFFFFFFF, opacity), FontSpec.DEFAULT);
        } else {
            ctx.fillRect(x, y, size, size, panel);
            ctx.outlineRect(x, y, size, size, Colors.withAlpha(accent, opacity), 1.0f);
            ctx.drawText(x + size / 2 - ctx.textWidth(label, FontSpec.DEFAULT) / 2, y + size / 2 - 4,
                    label, Colors.withAlpha(0xFFFFFFFF, opacity), FontSpec.DEFAULT);
        }
    }
}
