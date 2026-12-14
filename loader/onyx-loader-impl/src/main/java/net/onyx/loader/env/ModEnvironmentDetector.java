package net.onyx.loader.env;

import net.onyx.loader.api.ModEnvironment;
import net.onyx.loader.api.OnyxLogger;

/**
 * System 9 - ModEnvironmentDetector.
 * Resolves the runtime environment from (in priority order):
 * the {@code --onyx-env=<value>} command line argument, the
 * {@code onyx.environment} system property, otherwise defaults to CLIENT.
 */
public final class ModEnvironmentDetector {

    private ModEnvironmentDetector() {
    }

    public static ModEnvironment detect(String[] args) {
        String fromArgs = scanArgs(args);
        ModEnvironment env;
        String source;
        if (fromArgs != null) {
            source = "--onyx-env argument";
            env = parse(fromArgs);
            if (env == null) {
                OnyxLogger.get("onyx-env").warn("unknown --onyx-env value '" + fromArgs + "' - defaulting to client");
                env = ModEnvironment.CLIENT;
            }
        } else {
            String prop = System.getProperty("onyx.environment");
            if (prop != null) {
                source = "system property onyx.environment";
                env = parse(prop);
                if (env == null) {
                    OnyxLogger.get("onyx-env").warn("unknown onyx.environment value '" + prop + "' - defaulting to client");
                    env = ModEnvironment.CLIENT;
                }
            } else {
                source = "default";
                env = ModEnvironment.CLIENT;
            }
        }
        OnyxLogger.get("onyx-env").info("environment: " + env + " (from " + source + ")");
        return env;
    }

    public static ModEnvironment detect() {
        return detect(new String[0]);
    }

    /** Extracts {@code --onyx-env=value} or {@code --onyx-env value}. */
    static String scanArgs(String[] args) {
        if (args == null) {
            return null;
        }
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (arg.startsWith("--onyx-env=")) {
                return arg.substring("--onyx-env=".length());
            }
            if (arg.equals("--onyx-env") && i + 1 < args.length) {
                return args[i + 1];
            }
        }
        return null;
    }

    private static ModEnvironment parse(String value) {
        if (value == null) {
            return null;
        }
        switch (value.trim().toLowerCase()) {
            case "client": return ModEnvironment.CLIENT;
            case "server": return ModEnvironment.SERVER;
            default: return null;
        }
    }
}
