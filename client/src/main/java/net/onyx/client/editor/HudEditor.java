package net.onyx.client.editor;

import net.onyx.client.hud.HudElement;
import net.onyx.client.hud.HudManager;
import net.onyx.client.input.MouseInput;
import net.onyx.client.perf.PerformanceGuard;
import net.onyx.client.render.FontSpec;
import net.onyx.client.render.RenderContext;
import net.onyx.client.theme.ClientTheme;
import net.onyx.client.util.Colors;

/**
 * Interactive HUD editor (arrange mode).
 *
 * <p>Capabilities: select an element by mouse (hit-test on its computed
 * bounds), drag to move (x/y), scroll-wheel to change scale, plus direct
 * setters for scale/opacity/color/font/visibility/reset used by the editor
 * toolbar buttons and the Click GUI. While active, a live preview is drawn
 * through the {@link RenderContext} (recording context in tests/tooling,
 * the bound vanilla adapter in the real game).</p>
 */
public final class HudEditor {

    private static final int[] EDITOR_COLORS = {
            0xFFA855F7, 0xFF3B82F6, 0xFF00E5FF, 0xFF39FF14, 0xFFFFD700, 0xFFFF4477, 0xFFFFFFFF
    };

    private final HudManager hud;
    private final PerformanceGuard guard;

    private boolean active;
    private HudElement selected;
    private float dragGrabOffsetX;
    private float dragGrabOffsetY;
    private float lastMouseX;
    private float lastMouseY;
    private boolean dragging;
    private int colorCycleIndex;

    public HudEditor(HudManager hud, PerformanceGuard guard) {
        this.hud = hud;
        this.guard = guard;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
        if (!active) {
            selected = null;
            dragging = false;
        }
    }

    public HudElement selected() {
        return selected;
    }

    public void select(HudElement element) {
        this.selected = element;
    }

    // ----------------------------------------------------------------- mouse

    /**
     * Per-frame mouse handling: click selects (topmost hit), hold+move drags,
     * wheel rescales the selected element.
     */
    public void handleMouse(MouseInput mouse, float screenWidth, float screenHeight) {
        float mx = mouse.x();
        float my = mouse.y();

        if (mouse.scrollDelta() != 0 && selected != null) {
            double step = mouse.scrollDelta() > 0 ? 0.05 : -0.05;
            selected.setScale(selected.scale() + step);
        }

        if (mouse.leftDown()) {
            if (!dragging) {
                HudElement hit = hud.elementAt(mx, my);
                if (hit != null) {
                    selected = hit;
                    float[] bounds = hit.lastBounds();
                    dragGrabOffsetX = mx - bounds[0];
                    dragGrabOffsetY = my - bounds[1];
                    dragging = true;
                }
            } else if (selected != null) {
                float newOriginX = mx - dragGrabOffsetX;
                float newOriginY = my - dragGrabOffsetY;
                selected.setX(clampRelative(newOriginX, screenWidth));
                selected.setY(clampRelative(newOriginY, screenHeight));
            }
        } else {
            dragging = false;
        }

        lastMouseX = mx;
        lastMouseY = my;
    }

    private static float clampRelative(float px, float screen) {
        if (screen <= 0) {
            return 0;
        }
        double relative = px / screen;
        return (float) Math.max(0.0, Math.min(1.0, relative));
    }

    // ------------------------------------------------------ direct edit api

    /** Changes the scale of the selected element (relative step). */
    public void scaleSelected(double delta) {
        if (selected != null) {
            selected.setScale(selected.scale() + delta);
        }
    }

    /** Changes the opacity of the selected element (relative step). */
    public void opacitySelected(double delta) {
        if (selected != null) {
            selected.setOpacity(selected.opacity() + delta);
        }
    }

    /** Cycles the color of the selected element through the editor palette. */
    public void cycleColor() {
        if (selected != null) {
            colorCycleIndex = (colorCycleIndex + 1) % EDITOR_COLORS.length;
            selected.setColorArgb(EDITOR_COLORS[colorCycleIndex]);
        }
    }

    /** Cycles the font of the selected element. */
    public void cycleFont() {
        if (selected != null) {
            FontSpec current = FontSpec.parse(selected.font());
            FontSpec[] all = FontSpec.values();
            selected.setFont(all[(current.ordinal() + 1) % all.length].name());
        }
    }

    /** Toggles visibility of the selected element. */
    public void toggleVisibility() {
        if (selected != null) {
            selected.setEnabled(!selected.isEnabled());
        }
    }

    /** Resets the selected element to its defaults (position 0.02/0.02 etc). */
    public void resetSelected() {
        if (selected != null) {
            selected.setX(0.02);
            selected.setY(0.02);
            selected.setScale(1.0);
            selected.setOpacity(1.0);
            selected.setEnabled(true);
            selected.setZOrder(10);
        }
    }

    // --------------------------------------------------------------- preview

    /**
     * Draws the editor overlay: selection outline, cursor crosshair and the
     * toolbar with buttons. The HUD itself was already rendered by the
     * normal render path (live preview); this adds editor chrome.
     */
    public void renderOverlay(RenderContext ctx, ClientTheme.Palette palette) {
        if (!active) {
            return;
        }
        float screenW = ctx.getScreenWidth();
        float screenH = ctx.getScreenHeight();

        if (selected != null) {
            float[] bounds = selected.lastBounds();
            if (bounds[2] > 0) {
                ctx.outlineRect(bounds[0] - 2, bounds[1] - 2, bounds[2] + 4, bounds[3] + 4,
                        Colors.withAlpha(palette.accent2, 1.0f), 1.5f);
                String label = selected.title() + "  (" + Math.round(selected.x() * 100) + "%, "
                        + Math.round(selected.y() * 100) + "%)";
                ctx.drawText(bounds[0], Math.max(2, bounds[1] - 12), label,
                        Colors.withAlpha(palette.text, 1.0f), FontSpec.DEFAULT);
            }
        }

        // toolbar
        float x = 4;
        float y = screenH - 16;
        ctx.fillRect(x, y, screenW - 8, 14, Colors.withAlpha(palette.panel, 0.9f));
        ctx.drawText(x + 4, y + 2, "HUD Editor: drag = move | wheel = scale | select an element to edit",
                Colors.withAlpha(palette.accent, 1.0f), FontSpec.DEFAULT);
        float cursorX = Math.max(0, Math.min(screenW - 1, lastMouseX));
        float cursorY = Math.max(0, Math.min(screenH - 1, lastMouseY));
        ctx.outlineRect(cursorX - 3, cursorY - 3, 6, 6, Colors.withAlpha(palette.accent2, 1.0f), 1.0f);
    }

    /** Draws a frame of the live preview (elements + overlay) into one context. */
    public void renderPreview(RenderContext ctx, ClientTheme.Palette palette,
                              net.onyx.client.hud.HudRenderEnv env) {
        hud.renderAll(ctx, env, guard);
        renderOverlay(ctx, palette);
    }
}
