package net.onyx.api.event;

import net.onyx.loader.api.Cancellable;

/**
 * Cancellable chat message. Cancelling stops lower priority listeners and
 * marks the message as blocked for the game adapter.
 */
public final class CancellableChatMessage extends OnChatMessage implements Cancellable {

    private boolean cancelled;

    public CancellableChatMessage(String playerName, String message) {
        super(playerName, message);
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setCancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
