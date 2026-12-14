package net.onyx.api.event;

import net.onyx.loader.api.Event;

/** A screen was opened (client side). Payload: screen id. */
public final class OnScreenOpen extends Event<String> {
    public OnScreenOpen(String screenId) {
        super(screenId);
    }

    public String screenId() {
        return getPayload();
    }
}
