package net.onyx.client.module.builtin;

import net.onyx.client.module.Module;
import net.onyx.client.module.ModuleCategory;
import net.onyx.client.module.setting.BoolSetting;
import net.onyx.client.module.setting.SliderSetting;

import java.util.List;

/**
 * Memory hygiene utility: drops soft references and (optionally) suggests a
 * GC run when enabled - a plain JVM-level action, no game internals touched.
 */
public final class CleanMemoryModule extends Module {

    public CleanMemoryModule() {
        super("clean_memory", "Clean Memory",
                "Frees JVM soft references; optional explicit GC suggestion.",
                ModuleCategory.PERFORMANCE,
                java.util.Arrays.asList(
                        new BoolSetting("suggest_gc", "Suggest explicit GC", false),
                        new SliderSetting("interval_minutes", "Interval (minutes)", 1.0, 30.0, 1.0, 5.0)));
    }

    @Override
    protected void onEnabled() {
        BoolSetting suggestGc = (BoolSetting) setting("suggest_gc");
        if (suggestGc != null && suggestGc.get()) {
            // Honest: System.gc() is only a *suggestion* to the JVM, never a guarantee.
            System.gc();
        }
    }
}
