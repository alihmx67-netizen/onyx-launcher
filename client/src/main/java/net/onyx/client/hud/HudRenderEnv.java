package net.onyx.client.hud;

import net.onyx.client.runtime.ClientRuntime;
import net.onyx.client.theme.ClientTheme;

/**
 * Per-frame environment handed to every {@link net.onyx.client.hud.element}
 * element during rendering: screen size, data provider, resolved theme
 * palette, effective scale factor and the runtime for tracker access
 * (CPS, keystrokes, guard statistics).
 */
public final class HudRenderEnv {

    private final float screenWidth;
    private final float screenHeight;
    private final ClientDataProvider data;
    private final ClientTheme.Palette palette;
    private final ClientRuntime runtime;
    private float scaleFactor = 1.0f;

    public HudRenderEnv(float screenWidth,
                        float screenHeight,
                        ClientDataProvider data,
                        ClientTheme.Palette palette,
                        ClientRuntime runtime) {
        this.screenWidth = screenWidth;
        this.screenHeight = screenHeight;
        this.data = data == null ? NullDataProvider.INSTANCE : data;
        this.palette = palette;
        this.runtime = runtime;
    }

    public float screenWidth() {
        return screenWidth;
    }

    public float screenHeight() {
        return screenHeight;
    }

    public ClientDataProvider data() {
        return data;
    }

    public ClientTheme.Palette palette() {
        return palette;
    }

    public ClientRuntime runtime() {
        return runtime;
    }

    /** Global screen scale (PerformanceGuard auto/manual scale), multiplied with the element's own scale. */
    public float scaleFactor() {
        return scaleFactor;
    }

    void setScaleFactor(float scaleFactor) {
        this.scaleFactor = scaleFactor;
    }

    /** Effective scale for an element: element scale x global factor. */
    public float effectiveScale(net.onyx.client.hud.HudElement element) {
        return (float) (element.scale() * scaleFactor);
    }
}
