package net.onyx.api.event;

import net.onyx.loader.api.Event;

/** A player joined. Payload: player name. */
public final class OnPlayerJoin extends Event<String> {
    public OnPlayerJoin(String playerName) {
        super(playerName);
    }

    public String playerName() {
        return getPayload();
    }
}
