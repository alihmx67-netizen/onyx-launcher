package net.onyx.client.hud.element;

import net.onyx.client.hud.HudElement;
import net.onyx.client.hud.HudRenderEnv;
import net.onyx.client.render.RenderContext;
import net.onyx.client.util.Colors;

import java.util.ArrayList;
import java.util.List;

/**
 * Session info: uptime since OnGameStart. Before the game started (or in
 * standalone tooling) it shows an explicit dash instead of a fake uptime.
 */
public final class SessionInfoHud extends HudElement {

    public SessionInfoHud() {
        super("session_info", "Session");
        setZOrder(31);
    }

    @Override
    public void renderElement(RenderContext ctx, HudRenderEnv env) {
        List<String> lines = new ArrayList<>();
        if (env.runtime() != null && env.runtime().sessionActive()) {
            long millis = System.currentTimeMillis() - env.runtime().sessionStartMillis();
            lines.add("Uptime: " + uptime(millis));
            lines.add("In game: yes");
        } else {
            lines.add("Uptime: " + Colors.UNKNOWN_VALUE);
            lines.add("In game: no");
        }
        renderTextPanel(ctx, env, lines);
    }

    static String uptime(long millis) {
        long seconds = Math.max(0, millis / 1000);
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;
        long secs = seconds % 60;
        if (hours > 0) {
            return String.format("%dh %02dm %02ds", hours, minutes, secs);
        }
        return String.format("%dm %02ds", minutes, secs);
    }
}
