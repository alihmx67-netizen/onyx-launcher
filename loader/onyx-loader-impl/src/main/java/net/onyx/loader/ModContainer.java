package net.onyx.loader;

import net.onyx.loader.api.ConfigDir;
import net.onyx.loader.api.ModEnvironment;
import net.onyx.loader.api.OnyxLogger;
import net.onyx.loader.classload.ModClassLoader;
import net.onyx.loader.lifecycle.LoadedState;
import net.onyx.loader.metadata.ModMetadata;
import net.onyx.loader.transform.ClassTransformationFramework;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Central per-mod container: metadata, jar path, classloader, state, logger,
 * entrypoint instances and failure info.
 */
public final class ModContainer {

    public final String id;
    public final ModMetadata metadata;
    public final Path path;
    public final OnyxLogger logger;
    public final List<Object> mainEntrypoints = new ArrayList<>();
    public final List<Object> clientEntrypoints = new ArrayList<>();
    public final List<Object> serverEntrypoints = new ArrayList<>();
    public final List<String> errors = new ArrayList<>();
    public final List<String> warnings = new ArrayList<>();

    private volatile LoadedState state = LoadedState.DISCOVERED;
    private volatile ModClassLoader classLoader;
    private volatile ClassTransformationFramework transformations;
    private final OnyxModAdapter adapter;
    private final ConfigDir configDir;

    public ModContainer(ModMetadata metadata, Path path, Path configRoot, ModEnvironment environment) {
        this.metadata = metadata;
        this.id = metadata.id;
        this.path = path;
        this.logger = OnyxLogger.get(id);
        this.configDir = new ConfigDir(configRoot == null ? java.nio.file.Paths.get("config").resolve(id) : configRoot.resolve(id));
        this.adapter = new OnyxModAdapter(this, environment);
    }

    public LoadedState state() {
        return state;
    }

    public void setState(LoadedState newState) {
        this.state = newState;
    }

    public ModClassLoader classLoader() {
        return classLoader;
    }

    public void setClassLoader(ModClassLoader classLoader) {
        this.classLoader = classLoader;
    }

    public ClassTransformationFramework transformations() {
        return transformations;
    }

    public void setTransformations(ClassTransformationFramework transformations) {
        this.transformations = transformations;
    }

    /** Loader-API view handed to entrypoints. */
    public OnyxModAdapter adapter() {
        return adapter;
    }

    public ConfigDir configDir() {
        return configDir;
    }

    public boolean isFailedOrDropped() {
        LoadedState s = state;
        return s == LoadedState.FAILED || s == LoadedState.DROPPED;
    }

    public boolean isHealthy() {
        return !isFailedOrDropped();
    }

    public void fail(String reason) {
        LoadedState s = state;
        if (s != LoadedState.FAILED && s != LoadedState.DROPPED) {
            errors.add(reason);
            state = LoadedState.FAILED;
            logger.error("mod failed: " + reason);
        }
    }

    public void drop(String stage, String reason) {
        errors.add("dropped at " + stage + ": " + reason);
        state = LoadedState.DROPPED;
    }

    public void warn(String message) {
        warnings.add(message);
        logger.warn(message);
    }

    @Override
    public String toString() {
        return id + " " + metadata.version + " [" + state + "]";
    }
}
