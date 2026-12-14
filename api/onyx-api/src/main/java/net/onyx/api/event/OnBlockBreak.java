package net.onyx.api.event;

import net.onyx.loader.api.Event;

/** A player broke a block. Payload: {@link PlayerTargetPayload}. */
public final class OnBlockBreak extends Event<PlayerTargetPayload> {
    public OnBlockBreak(String playerName, String blockId) {
        super(new PlayerTargetPayload(playerName, blockId));
    }

    public String playerName() {
        return getPayload().playerName();
    }

    public String blockId() {
        return getPayload().targetId();
    }
}
