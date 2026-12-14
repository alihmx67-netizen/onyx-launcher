package net.onyx.api.event;

import net.onyx.loader.api.Event;

/** A player placed a block. Payload: {@link PlayerTargetPayload}. */
public final class OnBlockPlace extends Event<PlayerTargetPayload> {
    public OnBlockPlace(String playerName, String blockId) {
        super(new PlayerTargetPayload(playerName, blockId));
    }

    public String playerName() {
        return getPayload().playerName();
    }

    public String blockId() {
        return getPayload().targetId();
    }
}
