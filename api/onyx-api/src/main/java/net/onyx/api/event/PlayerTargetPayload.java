package net.onyx.api.event;

/** Shared payload for player-target interactions (block break/place, item use). */
public final class PlayerTargetPayload {

    private final String playerName;
    private final String targetId;

    public PlayerTargetPayload(String playerName, String targetId) {
        this.playerName = playerName;
        this.targetId = targetId;
    }

    public String playerName() {
        return playerName;
    }

    public String targetId() {
        return targetId;
    }

    @Override
    public String toString() {
        return "player=" + playerName + ", target=" + targetId;
    }
}
