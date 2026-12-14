package net.onyx.loader.entrypoint;

import net.onyx.loader.ModContainer;
import net.onyx.loader.api.ModEnvironment;
import net.onyx.loader.api.OnyxModInitializer;
import net.onyx.loader.crash.CrashIsolationAndReporting;

import java.util.List;

/**
 * System 4 - EntrypointSystem.
 * Invokes {@code OnyxModInitializer.onInitialize(OnyxMod)} via reflection,
 * with separate handling for main/client/server/prelaunch and per-mod error
 * isolation.
 */
public final class EntrypointSystem {

    public static final String SIDE_MAIN = "main";
    public static final String SIDE_CLIENT = "client";
    public static final String SIDE_SERVER = "server";
    public static final String SIDE_PRELAUNCH = "prelaunch";

    private final CrashIsolationAndReporting crash;
    private final ModEnvironment environment;

    public EntrypointSystem(CrashIsolationAndReporting crash, ModEnvironment environment) {
        this.crash = crash;
        this.environment = environment;
    }

    /**
     * Constructs (but does not invoke) all entrypoint instances for the
     * given side. Failures isolate the mod.
     */
    public void construct(ModContainer mod, String side) {
        if (side.equals(SIDE_CLIENT) && !environment.isClient()) {
            return;
        }
        if (side.equals(SIDE_SERVER) && !environment.isServer()) {
            return;
        }
        crash.run(mod, "construct-" + side, () -> {
            List<String> classNames = mod.metadata.entrypoints(side);
            for (String className : classNames) {
                Class<?> type = Class.forName(className, false, mod.classLoader());
                if (!OnyxModInitializer.class.isAssignableFrom(type)) {
                    throw new IllegalStateException("entrypoint class " + className
                            + " does not implement OnyxModInitializer");
                }
                Object instance = type.getDeclaredConstructor().newInstance();
                if (side == SIDE_MAIN) {
                    mod.mainEntrypoints.add(instance);
                } else if (side == SIDE_CLIENT) {
                    mod.clientEntrypoints.add(instance);
                } else if (side == SIDE_SERVER) {
                    mod.serverEntrypoints.add(instance);
                } else {
                    throw new IllegalArgumentException("unexpected side " + side);
                }
            }
            return null;
        }, null);
    }

    /** Constructs and immediately invokes the prelaunch entrypoints. */
    public void constructAndInvokePrelaunch(ModContainer mod) {
        crash.run(mod, "prelaunch", () -> {
            for (String className : mod.metadata.entrypoints(SIDE_PRELAUNCH)) {
                Class<?> type = Class.forName(className, false, mod.classLoader());
                if (!OnyxModInitializer.class.isAssignableFrom(type)) {
                    throw new IllegalStateException("prelaunch entrypoint " + className
                            + " does not implement OnyxModInitializer");
                }
                Object instance = type.getDeclaredConstructor().newInstance();
                ((OnyxModInitializer) instance).onInitialize(mod.adapter());
            }
            return null;
        }, null);
    }

    /** Invokes all constructed entrypoints of the current environment. */
    public void invokeAll(ModContainer mod) {
        invokeList(mod, mod.mainEntrypoints, "main");
        if (environment.isClient()) {
            invokeList(mod, mod.clientEntrypoints, "client");
        }
        if (environment.isServer()) {
            invokeList(mod, mod.serverEntrypoints, "server");
        }
    }

    private void invokeList(ModContainer mod, List<Object> entrypoints, String side) {
        for (Object entrypoint : entrypoints) {
            crash.run(mod, "init-" + side, () -> {
                ((OnyxModInitializer) entrypoint).onInitialize(mod.adapter());
                return null;
            }, null);
        }
    }
}
