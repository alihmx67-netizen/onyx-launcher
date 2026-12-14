package net.onyx.api.event;

import net.onyx.loader.api.Event;

/** Fired when the game main returns or the loader is shutting down. */
public final class OnGameStop extends Event<Void> {
    public OnGameStop() {
        super(null);
    }
}
