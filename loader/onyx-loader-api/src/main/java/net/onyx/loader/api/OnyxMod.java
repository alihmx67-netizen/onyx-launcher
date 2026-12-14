package net.onyx.loader.api;

import java.nio.file.Path;

/**
 * View of a loaded ONYX mod handed to every entrypoint through
 * {@link OnyxModInitializer#onInitialize(OnyxMod)}.
 *
 * <p>This interface is part of the public loader API and must never gain
 * external dependencies.</p>
 */
public interface OnyxMod {

    /** The mod id as declared in {@code onyx.mod.json}. */
    String id();

    /** Human readable mod name. */
    String name();

    /** Mod version string. */
    String version();

    /** Absolute path of the jar (or directory) this mod was loaded from. */
    Path modPath();

    /** A logger prefixed with the mod id. */
    OnyxLogger logger();

    /** Runtime environment this mod was loaded into. */
    ModEnvironment environment();

    /** Writable per-mod configuration directory. */
    ConfigDir configDir();
}
