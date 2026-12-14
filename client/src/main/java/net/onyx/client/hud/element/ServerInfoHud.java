package net.onyx.client.hud.element;

import net.onyx.client.hud.HudElement;
import net.onyx.client.hud.HudRenderEnv;
import net.onyx.client.render.RenderContext;
import net.onyx.client.util.Colors;

import java.util.ArrayList;
import java.util.List;

/** Server address / player count / MOTD display. */
public final class ServerInfoHud extends HudElement {

    public ServerInfoHud() {
        super("server_info", "Server");
        setZOrder(32);
    }

    @Override
    public void renderElement(RenderContext ctx, HudRenderEnv env) {
        List<String> lines = new ArrayList<>();
        lines.add("Address: " + orUnknown(env.data().serverAddress()));
        Integer online = env.data().playersOnline();
        Integer max = env.data().playersMax();
        if (online != null || max != null) {
            lines.add("Players: " + (online == null ? Colors.UNKNOWN_VALUE : online)
                    + "/" + (max == null ? Colors.UNKNOWN_VALUE : max));
        } else {
            lines.add("Players: " + Colors.UNKNOWN_VALUE);
        }
        String motd = env.data().serverMotd();
        if (motd != null && motd.length() > 24) {
            motd = motd.substring(0, 24) + "…";
        }
        lines.add("MOTD: " + orUnknown(motd));
        renderTextPanel(ctx, env, lines);
    }

    @Override
    public float defaultWidth() {
        return 130.0f;
    }
}
