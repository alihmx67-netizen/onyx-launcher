package net.onyx.api.event;

import net.onyx.loader.api.Event;

/** An entity died. Payload: entity id. */
public final class OnEntityDeath extends Event<String> {
    public OnEntityDeath(String entityId) {
        super(entityId);
    }

    public String entityId() {
        return getPayload();
    }
}
