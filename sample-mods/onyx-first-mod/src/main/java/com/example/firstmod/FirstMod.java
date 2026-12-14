package com.example.firstmod;

import net.onyx.api.OnyxApi;
import net.onyx.api.event.OnChatMessage;
import net.onyx.api.event.OnGameStart;
import net.onyx.api.event.OnPlayerJoin;
import net.onyx.loader.api.OnyxMod;
import net.onyx.loader.api.OnyxModInitializer;
import net.onyx.loader.api.Priority;

/**
 * FirstMod - the reference ONYX mod.
 *
 * <p>Implemented against {@code onyx-loader-api} + {@code onyx-api} only.
 * It registers event listeners on the ONYX EventBus, registers a command
 * and an item in the extensible registry. The registry/event wiring is
 * loader-side today; the real game-adapter layer is a documented later
 * phase.</p>
 */
public class FirstMod implements OnyxModInitializer {

    @Override
    public void onInitialize(OnyxMod mod) {
        mod.logger().info("Hello from ONYX First Mod v" + mod.version()
                + " (environment: " + mod.environment() + ", path: " + mod.modPath() + ")");

        // event bus: priority ordering + cancellable events supported
        OnyxApi.getEventBus().subscribe(OnGameStart.class, Priority.NORMAL, event ->
                mod.logger().info("The game is starting - hello ONYX!"));

        OnyxApi.getEventBus().subscribe(OnPlayerJoin.class, event ->
                mod.logger().info("Welcome, " + event.playerName() + "!"));

        OnyxApi.getEventBus().subscribe(OnChatMessage.class, Priority.HIGH, event -> {
            if (event.message().startsWith("!onyx")) {
                mod.logger().info("Chat command received: " + event.message());
            }
        });

        // commands
        OnyxApi.getCommands().register("hello", args ->
                "Hello from " + mod.id() + " v" + mod.version() + "!");

        // registry (extensible maps + listener; game adapter consumes later)
        OnyxApi.getRegistry().registerItem("first_mod_item", new FirstItem());

        mod.logger().info("FirstMod initialization complete.");
    }

    /** Placeholder item object until the game adapter maps real item types. */
    private static final class FirstItem {
        @Override
        public String toString() {
            return "FirstModItem";
        }
    }
}
