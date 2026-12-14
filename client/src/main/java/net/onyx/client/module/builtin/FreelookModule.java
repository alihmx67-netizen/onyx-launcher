package net.onyx.client.module.builtin;

import net.onyx.client.module.Module;
import net.onyx.client.module.ModuleCategory;
import net.onyx.client.module.setting.SliderSetting;

import java.util.List;

/**
 * Freelook (third-person style free camera on your own body).
 *
 * <p>This feature is rule-sensitive on some servers: while it is a
 * client-side camera feature, certain servers consider it unfair. That is
 * exactly why {@code ServerRulesGuard} warns whenever Freelook is enabled -
 * see {@link ServerRulesGuard}. The camera behavior itself requires the
 * game-adapter layer; the module state, keybind and settings work today.</p>
 */
public final class FreelookModule extends Module {

    public FreelookModule() {
        super("freelook", "Freelook",
                "Detached camera view. May be disallowed on some servers - check the rules.",
                ModuleCategory.RENDER,
                java.util.Arrays.asList(
                        new SliderSetting("smoothness", "Camera smoothness", 0.0, 1.0, 0.05, 0.5),
                        new SliderSetting("distance", "Camera distance (blocks)", 1.0, 12.0, 0.5, 4.0)));
    }
}
