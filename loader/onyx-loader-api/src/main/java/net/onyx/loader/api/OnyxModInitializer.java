package net.onyx.loader.api;

/**
 * Main entrypoint interface implemented by ONYX mods.
 *
 * <p>Declared in {@code onyx.mod.json} under {@code entrypoints.main}.
 * The optional {@code client}, {@code server} and {@code prelaunch}
 * entrypoints use the same interface.</p>
 */
public interface OnyxModInitializer {

    /**
     * Called by the loader once the mod's classes are loaded.
     * Any thrown exception isolates this mod only (crash report + disable).
     */
    void onInitialize(OnyxMod mod);
}
