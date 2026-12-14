package net.onyx.client.module.builtin;

import net.onyx.client.module.Module;
import net.onyx.client.module.ModuleCategory;
import net.onyx.client.module.setting.BoolSetting;
import net.onyx.client.module.setting.ModeSetting;

import java.util.List;

/**
 * Client debug overlay module: logs internal client state to the console
 * for diagnostics. Explicitly diagnostic; changes no gameplay behavior.
 */
public final class ClientDebugModule extends Module {

    public ClientDebugModule() {
        super("client_debug", "Client Debug",
                "Verbose logging of client internals for diagnostics.",
                ModuleCategory.CLIENT,
                java.util.Arrays.asList(
                        new ModeSetting("verbosity", "Verbosity", java.util.Arrays.asList("brief", "verbose"), "brief"),
                        new BoolSetting("log_bus", "Log event bus stats", true)));
    }
}
