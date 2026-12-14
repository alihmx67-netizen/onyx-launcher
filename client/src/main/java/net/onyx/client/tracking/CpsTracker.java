package net.onyx.client.tracking;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;

/**
 * Counts real clicks per second from {@code OnKeyPress} events.
 *
 * <p>The game adapter posts mouse button presses on the event bus as
 * {@code OnKeyPress} with GLFW mouse-button codes: 0 = left, 1 = right,
 * 2 = middle. Only those codes are counted here; no synthetic clicks
 * exist in this client.</p>
 */
public final class CpsTracker {

    /** Sentinel when no tracker is available. */
    public static final String UNKNOWN = "—";

    private static final long WINDOW_MILLIS = 1000;

    private final Deque<Long> leftPresses = new ArrayDeque<>();
    private final Deque<Long> rightPresses = new ArrayDeque<>();

    /** Records one press from the event bus (mouse button codes only). */
    public void press(int keyCode, long nowMillis) {
        if (keyCode == 0) {
            leftPresses.addLast(nowMillis);
        } else if (keyCode == 1) {
            rightPresses.addLast(nowMillis);
        }
        // middle clicks (2) are tracked by no HUD element; ignored here
    }

    /** Left-button presses within the last second. */
    public int leftCount(long nowMillis) {
        return count(leftPresses, nowMillis);
    }

    /** Right-button presses within the last second. */
    public int rightCount(long nowMillis) {
        return count(rightPresses, nowMillis);
    }

    private int count(Deque<Long> presses, long nowMillis) {
        prune(presses, nowMillis);
        return presses.size();
    }

    private void prune(Deque<Long> presses, long nowMillis) {
        Iterator<Long> iterator = presses.iterator();
        while (iterator.hasNext()) {
            long at = iterator.next();
            if (nowMillis - at >= WINDOW_MILLIS) {
                iterator.remove();
            } else {
                break;
            }
        }
    }

    /** Drops presses older than the window (called periodically). */
    public void tick(long nowMillis) {
        prune(leftPresses, nowMillis);
        prune(rightPresses, nowMillis);
    }

    public void clear() {
        leftPresses.clear();
        rightPresses.clear();
    }
}
