package net.onyx.loader.devmode;

/**
 * System 25 - DeveloperMode.
 *
 * <p>Enabled with {@code -Donyx.devmode=true}. Effects: verbose logging,
 * no metadata cache storage, fresh mod scan on every run and printed
 * stage timings.</p>
 */
public final class DeveloperMode {

    private DeveloperMode() {
    }

    /** Read dynamically so tests and launchers can toggle it at runtime. */
    public static boolean enabled() {
        String v = System.getProperty("onyx.devmode", "false");
        return v.equalsIgnoreCase("true") || v.equals("1") || v.equalsIgnoreCase("yes");
    }

    public static String describe() {
        return enabled() ? "enabled (no cache, verbose, fresh scan)" : "disabled";
    }
}
