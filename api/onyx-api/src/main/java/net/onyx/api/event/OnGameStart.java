package net.onyx.api.event;

import net.onyx.loader.api.Event;

/** Fired once when the game hands control to the game main class. */
public final class OnGameStart extends Event<Void> {
    public OnGameStart() {
        super(null);
    }
}
