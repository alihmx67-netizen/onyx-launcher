package net.onyx.client.tracking;

import java.util.HashMap;
import java.util.Map;

/**
 * Tracks recently pressed keys for the keystrokes HUD.
 *
 * <p>Honest limitation: the current ONYX API has {@code OnKeyPress} but no
 * key-release event. A key is therefore considered held for
 * {@link #HOLD_MILLIS} milliseconds after a press - a short, documented
 * window - and never longer. When a release event is added to the API,
 * this tracker will consume it and drop the window hack.</p>
 */
public final class KeystrokeTracker {

    public static final long HOLD_MILLIS = 150;

    private final Map<Integer, Long> heldUntil = new HashMap<>();

    public void press(int keyCode, long nowMillis) {
        heldUntil.put(keyCode, nowMillis + HOLD_MILLIS);
    }

    public boolean isDown(int keyCode, long nowMillis) {
        Long until = heldUntil.get(keyCode);
        if (until == null) {
            return false;
        }
        if (nowMillis >= until) {
            heldUntil.remove(keyCode);
            return false;
        }
        return true;
    }

    public void clear() {
        heldUntil.clear();
    }
}
