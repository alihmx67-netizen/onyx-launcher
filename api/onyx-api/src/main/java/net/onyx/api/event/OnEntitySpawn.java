package net.onyx.api.event;

import net.onyx.loader.api.Event;

/** An entity spawned. Payload: entity id. */
public final class OnEntitySpawn extends Event<String> {
    public OnEntitySpawn(String entityId) {
        super(entityId);
    }

    public String entityId() {
        return getPayload();
    }
}
