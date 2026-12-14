package net.onyx.api.event;

import net.onyx.loader.api.Event;

/** Player tick event (no payload). */
public final class OnPlayerTick extends Event<Void> {
    public OnPlayerTick() {
        super(null);
    }
}
