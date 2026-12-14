package net.onyx.api.event;

import net.onyx.loader.api.Event;

/** A key was pressed. Payload: key code. */
public final class OnKeyPress extends Event<Integer> {
    public OnKeyPress(int keyCode) {
        super(keyCode);
    }

    public int keyCode() {
        return getPayload();
    }
}
