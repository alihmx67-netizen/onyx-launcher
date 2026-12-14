package net.onyx.client.render;

import net.onyx.loader.api.OnyxLogger;

/**
 * <b>Honest scaffold</b> - the future binding between the ONYX client and
 * the real Minecraft renderer.
 *
 * <p>Status today: the game-adapter layer (the piece that runs inside the
 * game engine and owns the real framebuffer/GUI matrix stack) is a planned
 * later phase. Until that layer exists and calls {@link #bind(GameRendererBinding)},
 * this adapter is <b>unbound</b>, and {@link #context()} deliberately
 * refuses to return a fake renderer: calling a drawing method on the
 * unbound state throws {@link IllegalStateException} with a clear message.
 * The client never pretends to have drawn something it did not draw.</p>
 *
 * <p>When the game-adapter layer is ready, it implements
 * {@link GameRendererBinding} (a plain 1:1 mapping of the
 * {@link RenderContext} primitives onto the engine's GUI rendering) and
 * binds it here; from that moment {@link #context()} hands out a
 * {@link RenderContext} that really draws on screen.</p>
 */
public final class VanillaRenderAdapter {

    private static final OnyxLogger LOG = OnyxLogger.get("onyx-client-render");

    /**
     * Contract implemented by the game-adapter layer to map the client's
     * abstract draw primitives onto the real renderer. Deliberately a plain
     * interface: no engine types leak into the client API surface.
     */
    public interface GameRendererBinding {
        void fillRect(float x, float y, float width, float height, int argb);

        void outlineRect(float x, float y, float width, float height, int argb, float lineThickness);

        void gradientRect(float x, float y, float width, float height, int argbTop, int argbBottom);

        void drawText(float x, float y, String text, int argb, FontSpec font);

        float textWidth(String text, FontSpec font);

        void drawIconPlaceholder(float x, float y, float size, String label, int argb);

        void pushClip(float x, float y, float width, float height);

        void popClip();

        void setOpacity(float opacity);

        float getScreenWidth();

        float getScreenHeight();

        void drawItemStackPlaceholder(float x, float y, float size, String itemLabel);
    }

    private volatile GameRendererBinding binding;
    private volatile float boundScreenWidth = -1.0f;
    private volatile float boundScreenHeight = -1.0f;

    /** Installs the real game renderer binding. Idempotent; rebinding is allowed. */
    public void bind(GameRendererBinding gameBinding, float screenWidth, float screenHeight) {
        if (gameBinding == null) {
            throw new IllegalArgumentException("gameBinding is required (unbind with unbind())");
        }
        this.binding = gameBinding;
        this.boundScreenWidth = screenWidth;
        this.boundScreenHeight = screenHeight;
        LOG.info("VanillaRenderAdapter bound to the game renderer - client rendering goes on screen");
    }

    /** Removes the binding (client rendering falls back to skip-with-message). */
    public void unbind() {
        this.binding = null;
        this.boundScreenWidth = -1.0f;
        this.boundScreenHeight = -1.0f;
    }

    /** Whether the real renderer is currently bound. */
    public boolean isBound() {
        return binding != null;
    }

    /**
     * Returns a {@link RenderContext} backed by the bound game renderer.
     * While unbound, drawing through it fails fast with an honest
     * {@link IllegalStateException} - it never draws silently to nowhere.
     */
    public RenderContext context() {
        GameRendererBinding current = binding;
        if (current == null) {
            throw new IllegalStateException(
                    "VanillaRenderAdapter is not bound to a game renderer yet. Real drawing inside the "
                            + "Minecraft window requires the game-adapter layer (documented later phase); "
                            + "the client uses RecordingRenderContext for preview/tests until then.");
        }
        return new BoundRenderContext(current);
    }

    /** Last screen size reported at bind time (-1 while unbound). */
    public float boundScreenWidth() {
        return boundScreenWidth;
    }

    public float boundScreenHeight() {
        return boundScreenHeight;
    }

    /** Adapter-backed context: every primitive maps 1:1 onto the binding. */
    private static final class BoundRenderContext implements RenderContext {
        private final GameRendererBinding target;

        BoundRenderContext(GameRendererBinding target) {
            this.target = target;
        }

        @Override
        public void fillRect(float x, float y, float width, float height, int argb) {
            target.fillRect(x, y, width, height, argb);
        }

        @Override
        public void outlineRect(float x, float y, float width, float height, int argb, float lineThickness) {
            target.outlineRect(x, y, width, height, argb, lineThickness);
        }

        @Override
        public void gradientRect(float x, float y, float width, float height, int argbTop, int argbBottom) {
            target.gradientRect(x, y, width, height, argbTop, argbBottom);
        }

        @Override
        public void drawText(float x, float y, String text, int argb, FontSpec font) {
            target.drawText(x, y, text, argb, font);
        }

        @Override
        public float textWidth(String text, FontSpec font) {
            return target.textWidth(text, font);
        }

        @Override
        public void drawIconPlaceholder(float x, float y, float size, String label, int argb) {
            target.drawIconPlaceholder(x, y, size, label, argb);
        }

        @Override
        public void pushClip(float x, float y, float width, float height) {
            target.pushClip(x, y, width, height);
        }

        @Override
        public void popClip() {
            target.popClip();
        }

        @Override
        public void setOpacity(float opacity) {
            target.setOpacity(opacity);
        }

        @Override
        public float getScreenWidth() {
            return target.getScreenWidth();
        }

        @Override
        public float getScreenHeight() {
            return target.getScreenHeight();
        }

        @Override
        public void drawItemStackPlaceholder(float x, float y, float size, String itemLabel) {
            target.drawItemStackPlaceholder(x, y, size, itemLabel);
        }
    }
}
