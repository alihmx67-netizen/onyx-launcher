package net.onyx.client.module;

/**
 * Categories of the ONYX official client.
 *
 * <p>The official client only ships quality-of-life / utility modules.
 * Cheat categories (combat, movement, world hacking, ...) are intentionally
 * absent from this enum - there is no way to even express them in typed
 * code, and {@link ModuleManager} additionally rejects banned module
 * names/ids with a clear message.</p>
 */
public enum ModuleCategory {
    RENDER("Render"),
    HUD("HUD"),
    PERFORMANCE("Performance"),
    UTILITY("Utility"),
    CLIENT("Client");

    private final String displayName;

    ModuleCategory(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    /** All categories whose display name matches (case-insensitive). */
    public static ModuleCategory parse(String name) {
        if (name != null) {
            for (ModuleCategory category : values()) {
                if (category.displayName.equalsIgnoreCase(name.trim())
                        || category.name().equalsIgnoreCase(name.trim())) {
                    return category;
                }
            }
        }
        throw new IllegalArgumentException("unknown module category: " + name);
    }
}
