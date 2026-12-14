package net.onyx.api.event;

import net.onyx.loader.api.Event;

/** Server tick event (no payload). */
public final class OnServerTick extends Event<Void> {
    public OnServerTick() {
        super(null);
    }
}
