package net.onyx.client.module.builtin;

import net.onyx.client.module.Module;
import net.onyx.client.module.ModuleCategory;
import net.onyx.client.module.setting.ColorSetting;
import net.onyx.client.module.setting.ModeSetting;
import net.onyx.client.module.setting.SliderSetting;

import java.util.List;

/** Camera zoom module (smooth optical zoom, no world modification). */
public final class ZoomModule extends Module {

    public ZoomModule() {
        super("zoom", "Zoom",
                "Smooth camera zoom while a key is held.",
                ModuleCategory.RENDER,
                java.util.Arrays.asList(
                        new SliderSetting("factor", "Zoom factor", 2.0, 10.0, 0.5, 4.0),
                        new ModeSetting("animation", "Animation", java.util.Arrays.asList("smooth", "instant"), "smooth"),
                        new ColorSetting("tint", "Zoom tint", "#A855F7")));
    }
}
