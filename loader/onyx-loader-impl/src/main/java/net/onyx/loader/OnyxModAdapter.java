package net.onyx.loader;

import net.onyx.loader.api.ConfigDir;
import net.onyx.loader.api.ModEnvironment;
import net.onyx.loader.api.OnyxLogger;
import net.onyx.loader.api.OnyxMod;

import java.nio.file.Path;

/** Bridges {@link ModContainer} into the public {@link OnyxMod} API view. */
final class OnyxModAdapter implements OnyxMod {

    private final ModContainer container;
    private final ModEnvironment environment;

    OnyxModAdapter(ModContainer container, ModEnvironment environment) {
        this.container = container;
        this.environment = environment == null ? ModEnvironment.CLIENT : environment;
    }

    @Override
    public String id() {
        return container.id;
    }

    @Override
    public String name() {
        return container.metadata.name == null ? container.id : container.metadata.name;
    }

    @Override
    public String version() {
        return container.metadata.version == null ? "0" : container.metadata.version;
    }

    @Override
    public Path modPath() {
        return container.path;
    }

    @Override
    public OnyxLogger logger() {
        return container.logger;
    }

    @Override
    public ModEnvironment environment() {
        return environment;
    }

    @Override
    public ConfigDir configDir() {
        return container.configDir();
    }
}
