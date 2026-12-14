package net.onyx.api.event;

import net.onyx.loader.api.Event;

/** A player used an item. Payload: {@link PlayerTargetPayload} (target = item id). */
public final class OnItemUse extends Event<PlayerTargetPayload> {
    public OnItemUse(String playerName, String itemId) {
        super(new PlayerTargetPayload(playerName, itemId));
    }

    public String playerName() {
        return getPayload().playerName();
    }

    public String itemId() {
        return getPayload().targetId();
    }
}
