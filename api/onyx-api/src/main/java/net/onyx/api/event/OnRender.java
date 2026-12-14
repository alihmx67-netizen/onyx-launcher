package net.onyx.api.event;

import net.onyx.loader.api.Event;

/** Render frame event. Payload: frame time in nanoseconds. */
public final class OnRender extends Event<Long> {
    public OnRender(long frameTimeNanos) {
        super(frameTimeNanos);
    }

    public long frameTimeNanos() {
        return getPayload();
    }
}
