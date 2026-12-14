package net.onyx.client.hud.element;

import net.onyx.client.hud.HudElement;
import net.onyx.client.hud.HudRenderEnv;
import net.onyx.client.render.RenderContext;


/**
 * Memory display.
 *
 * <p>Honest data policy: when the data provider supplies game memory
 * values, they are shown. When it does not, the element shows the real
 * JVM heap of the client process (labeled "JVM") - that is true data, not
 * a placeholder. Fabricated numbers are never displayed.</p>
 */
public final class MemoryHud extends HudElement {

    public MemoryHud() {
        super("memory", "Memory");
        setZOrder(28);
    }

    @Override
    public void renderElement(RenderContext ctx, HudRenderEnv env) {
        Long used = env.data().memoryUsedBytes();
        Long max = env.data().memoryMaxBytes();
        String line;
        if (used != null && max != null) {
            line = "Mem: " + mega(used) + " / " + mega(max) + " MB";
        } else {
            Runtime runtime = Runtime.getRuntime();
            line = "Mem (JVM): " + mega(runtime.totalMemory()) + " / " + mega(runtime.maxMemory()) + " MB";
        }
        renderTextPanel(ctx, env, java.util.Arrays.asList(line));
    }

    private static long mega(long bytes) {
        return bytes / (1024L * 1024L);
    }

    @Override
    public float defaultWidth() {
        return 120.0f;
    }
}
