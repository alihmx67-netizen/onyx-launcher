package net.onyx.api.event;

import net.onyx.loader.api.Event;

/** A chat message was sent. Payload: {@link ChatMessagePayload}. */
public class OnChatMessage extends Event<ChatMessagePayload> {
    public OnChatMessage(String playerName, String message) {
        super(new ChatMessagePayload(playerName, message));
    }

    public String playerName() {
        return getPayload().playerName();
    }

    public String message() {
        return getPayload().message();
    }
}
