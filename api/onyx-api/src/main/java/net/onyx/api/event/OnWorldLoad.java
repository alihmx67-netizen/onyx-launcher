package net.onyx.api.event;

import net.onyx.loader.api.Event;

/** A world was loaded. Payload: world name. */
public final class OnWorldLoad extends Event<String> {
    public OnWorldLoad(String worldName) {
        super(worldName);
    }

    public String worldName() {
        return getPayload();
    }
}
