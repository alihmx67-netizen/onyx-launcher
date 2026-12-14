package net.onyx.client.hud.element;

import net.onyx.client.hud.HudElement;
import net.onyx.client.hud.HudRenderEnv;
import net.onyx.client.render.FontSpec;
import net.onyx.client.render.RenderContext;
import net.onyx.client.util.Colors;

/**
 * Minimap element.
 *
 * <p><b>Rendering contract via adapter:</b> the map content (terrain, entity
 * dots) must be rendered by a {@link MinimapAdapter} installed by the
 * game-adapter layer. Until one is installed, this element draws a clear
 * frame with an obviously synthetic pattern and the label
 * {@code "adapter pending"} <i>inside the element itself</i> - it never
 * pretends to show a real map.</p>
 */
public final class MinimapHud extends HudElement {

    /** Contract implemented by the game adapter to draw real map content. */
    public interface MinimapAdapter {
        /** Draws the map content into the given rect (already clipped). */
        void renderMinimap(RenderContext ctx, float x, float y, float size, float scale);
    }

    private volatile MinimapAdapter adapter;

    public MinimapHud() {
        super("minimap", "Minimap");
        setZOrder(12);
    }

    /** Installs the real map renderer (game-adapter layer). */
    public void setAdapter(MinimapAdapter minimapAdapter) {
        this.adapter = minimapAdapter;
    }

    public boolean hasAdapter() {
        return adapter != null;
    }

    @Override
    public void renderElement(RenderContext ctx, HudRenderEnv env) {
        float px = originX(env);
        float py = originY(env);
        float scale = env.effectiveScale(this);
        float size = 96.0f * scale;

        int accent = Colors.parseHex(colorHex());
        float opacity = (float) opacity();

        setBounds(px, py, size, size);

        ctx.setOpacity(opacity);
        ctx.fillRect(px, py, size, size, Colors.withAlpha(env.palette().bg, opacity));
        ctx.outlineRect(px, py, size, size, Colors.withAlpha(accent, opacity), 1.5f);

        float inner = 4.0f * scale;
        ctx.pushClip(px + inner, py + inner, size - inner * 2, size - inner * 2);

        MinimapAdapter current = adapter;
        if (current != null) {
            current.renderMinimap(ctx, px + inner, py + inner, size - inner * 2, scale);
        } else {
            drawSyntheticPattern(ctx, env.palette().panel, px + inner, py + inner, size - inner * 2, scale, opacity);
            String label = "adapter pending";
            float textWidth = ctx.textWidth(label, FontSpec.DEFAULT);
            ctx.drawText(px + size / 2 - textWidth / 2, py + size / 2 - 5.0f * scale, label,
                    Colors.withAlpha(env.palette().danger, opacity), FontSpec.DEFAULT);
        }
        ctx.popClip();
        ctx.setOpacity(1.0f);
    }

    /** Clearly synthetic checkered pattern - labeled as data placeholder. */
    private void drawSyntheticPattern(RenderContext ctx, int panelColor, float x, float y, float size,
                                      float scale, float opacity) {
        int cells = 8;
        float cell = size / cells;
        int panel = Colors.withAlpha(panelColor, opacity);
        int accent = Colors.withAlpha(Colors.parseHex(colorHex()), opacity * 0.25f);
        for (int cy = 0; cy < cells; cy++) {
            for (int cx = 0; cx < cells; cx++) {
                boolean dark = ((cx + cy) % 2) == 0;
                ctx.fillRect(x + cx * cell, y + cy * cell, cell, cell, dark ? panel : accent);
            }
        }
        String synthetic = "synthetic";
        float textWidth = ctx.textWidth(synthetic, FontSpec.DEFAULT);
        ctx.drawText(x + size - textWidth - 2.0f, y + size - 10.0f, synthetic,
                Colors.withAlpha(0xFF808080, opacity), FontSpec.DEFAULT);
    }
}
