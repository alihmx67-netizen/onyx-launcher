package net.onyx.loader.api;

/**
 * Mixin interface for cancellable events. When a listener cancels an event,
 * listeners with lower priority are skipped; {@code MONITOR} listeners still run.
 */
public interface Cancellable {

    boolean isCancelled();

    void setCancelled(boolean cancelled);
}
