package net.onyx.loader.api;

import java.io.PrintStream;

/**
 * Very small logger used by both the loader and mods.
 * Writes to stdout/stderr with a {@code [prefix]} tag.
 */
public final class OnyxLogger {

    private static PrintStream out = System.out;
    private static PrintStream err = System.err;
    private static volatile boolean debugEnabled =
            Boolean.parseBoolean(System.getProperty("onyx.debug", "false"));

    private final String prefix;

    private OnyxLogger(String prefix) {
        this.prefix = prefix;
    }

    public static OnyxLogger get(String prefix) {
        return new OnyxLogger(prefix == null ? "onyx" : prefix);
    }

    public static void setStreams(PrintStream newOut, PrintStream newErr) {
        if (newOut != null) out = newOut;
        if (newErr != null) err = newErr;
    }

    public static void setDebugEnabled(boolean enabled) {
        debugEnabled = enabled;
    }

    public static boolean isDebugEnabled() {
        return debugEnabled;
    }

    public void info(String message) {
        out.println("[" + prefix + "] " + message);
    }

    public void warn(String message) {
        out.println("[" + prefix + "] [WARN] " + message);
    }

    public void error(String message) {
        err.println("[" + prefix + "] [ERROR] " + message);
    }

    public void error(String message, Throwable t) {
        err.println("[" + prefix + "] [ERROR] " + message);
        if (t != null) t.printStackTrace(err);
    }

    public void debug(String message) {
        if (debugEnabled) out.println("[" + prefix + "] [DEBUG] " + message);
    }
}
