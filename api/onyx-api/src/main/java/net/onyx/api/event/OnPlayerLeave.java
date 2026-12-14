package net.onyx.api.event;

import net.onyx.loader.api.Event;

/** A player left. Payload: player name. */
public final class OnPlayerLeave extends Event<String> {
    public OnPlayerLeave(String playerName) {
        super(playerName);
    }

    public String playerName() {
        return getPayload();
    }
}
