package net.onyx.api.event;

import net.onyx.loader.api.Event;

/** Client tick event (no payload). */
public final class OnClientTick extends Event<Void> {
    public OnClientTick() {
        super(null);
    }
}
