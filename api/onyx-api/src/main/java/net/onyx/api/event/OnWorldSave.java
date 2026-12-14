package net.onyx.api.event;

import net.onyx.loader.api.Event;

/** A world was saved. Payload: world name. */
public final class OnWorldSave extends Event<String> {
    public OnWorldSave(String worldName) {
        super(worldName);
    }

    public String worldName() {
        return getPayload();
    }
}
