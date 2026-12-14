package net.onyx.api;

import net.onyx.api.command.CommandRegistry;
import net.onyx.api.config.ModConfig;
import net.onyx.api.event.EventBus;
import net.onyx.api.registry.OnyxRegistry;
import net.onyx.loader.api.ModEnvironment;
import net.onyx.loader.api.OnyxMod;

import java.util.Objects;
import java.util.function.Function;

/**
 * Static access point of the ONYX Modding API.
 *
 * <p>The native loader installs a runtime implementation during bootstrap
 * (before any mod entrypoint runs). Mods call the getters from anywhere.</p>
 *
 * <p><b>Status:</b> fully wired by the ONYX native loader. The link between
 * these events/registry and a real game engine is a dedicated "game adapter"
 * layer planned for a later phase - documented honestly in the READMEs.</p>
 */
public final class OnyxApi {

    private static volatile EventBus eventBus;
    private static volatile OnyxRegistry registry;
    private static volatile CommandRegistry commands;
    private static volatile ModEnvironment environment;
    private static volatile Function<String, OnyxMod> modLookup;
    private static volatile Function<String, ModConfig> configProvider;

    private OnyxApi() {
    }

    /** Called by the loader-impl at pipeline start (idempotent, re-init allowed). */
    public static void install(EventBus bus,
                               OnyxRegistry registry,
                               CommandRegistry commands,
                               ModEnvironment environment,
                               Function<String, OnyxMod> modLookup,
                               Function<String, ModConfig> configProvider) {
        OnyxApi.eventBus = Objects.requireNonNull(bus, "eventBus");
        OnyxApi.registry = Objects.requireNonNull(registry, "registry");
        OnyxApi.commands = Objects.requireNonNull(commands, "commands");
        OnyxApi.environment = Objects.requireNonNull(environment, "environment");
        OnyxApi.modLookup = modLookup; // may be null -> getMod returns null
        OnyxApi.configProvider = configProvider; // may be null -> getConfig returns null
    }

    public static boolean isInitialized() {
        return eventBus != null;
    }

    public static EventBus getEventBus() {
        return require(eventBus, "eventBus");
    }

    public static OnyxRegistry getRegistry() {
        return require(registry, "registry");
    }

    public static CommandRegistry getCommands() {
        return require(commands, "commands");
    }

    public static ModEnvironment getEnvironment() {
        return require(environment, "environment");
    }

    /** @return the loaded mod, or {@code null} when no such mod is loaded. */
    public static OnyxMod getMod(String id) {
        Function<String, OnyxMod> lookup = modLookup;
        return lookup == null ? null : lookup.apply(id);
    }

    /** @return the per-mod config, or {@code null} when none is provided. */
    public static ModConfig getConfig(String modId) {
        Function<String, ModConfig> provider = configProvider;
        return provider == null ? null : provider.apply(modId);
    }

    private static <T> T require(T value, String name) {
        if (value == null) {
            throw new IllegalStateException("OnyxApi is not initialized yet - " + name
                    + " unavailable. This happens only when code runs before the loader pipeline.");
        }
        return value;
    }
}
