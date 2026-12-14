package net.onyx.api.event;

/**
 * Mod-facing event bus contract. It extends the loader API bus (same
 * implementation, no duplicated logic) so mods can depend on this package
 * alone in their imports.
 */
public interface EventBus extends net.onyx.loader.api.EventBus {
}
