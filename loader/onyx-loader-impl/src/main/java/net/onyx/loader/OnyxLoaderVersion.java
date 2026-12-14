package net.onyx.loader;

/**
 * Loader identity constants. The modding API version is checked against mod
 * {@code loader_version} requirements by {@code LoaderApiVersionManagement}.
 */
public final class OnyxLoaderVersion {

    /** ONYX loader implementation version. */
    public static final String LOADER_VERSION = "1.0.0";

    /** Public API version exposed to mods (onyx-loader-api + onyx-api). */
    public static final String API_VERSION = "1.0.0";

    public static final String NAME = "ONYX Native Loader";

    private OnyxLoaderVersion() {
    }

    public static void printBanner() {
        System.out.println("  ____   _   _  __   __ ");
        System.out.println(" / _  \\ | \\ | | \\ \\ / / ");
        System.out.println("| | | | |  \\| |  \\ V /  " + NAME + " v" + LOADER_VERSION);
        System.out.println("| |_| | | |\\  |   | |   API v" + API_VERSION);
        System.out.println(" \\____/ |_| \\_|   |_|   (native, standalone mod loader)");
    }
}
