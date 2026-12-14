package net.onyx.api.event;

/** Payload for chat related events. */
public final class ChatMessagePayload {

    private final String playerName;
    private final String message;

    public ChatMessagePayload(String playerName, String message) {
        this.playerName = playerName;
        this.message = message;
    }

    public String playerName() {
        return playerName;
    }

    public String message() {
        return message;
    }

    @Override
    public String toString() {
        return "player=" + playerName + ", message=" + message;
    }
}
