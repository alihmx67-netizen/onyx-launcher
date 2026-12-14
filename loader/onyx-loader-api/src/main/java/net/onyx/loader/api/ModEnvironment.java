package net.onyx.loader.api;

/**
 * Runtime environment of the loader process (ENV enum).
 * Detected from {@code onyx.environment} / {@code --onyx-env} by the
 * loader-impl environment detector; default is {@link #CLIENT}.
 */
public enum ModEnvironment {
    CLIENT,
    SERVER;

    public boolean isClient() {
        return this == CLIENT;
    }

    public boolean isServer() {
        return this == SERVER;
    }

    /** Parses {@code client|server|both} style values used by metadata. */
    public static ModEnvironment parse(String value, ModEnvironment fallback) {
        if (value == null) return fallback;
        switch (value.trim().toLowerCase()) {
            case "client": return CLIENT;
            case "server": return SERVER;
            case "both": return fallback; // "both" is not a runtime env; keep requested one
            default: return fallback;
        }
    }
}
