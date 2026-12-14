package net.onyx.api.event;

import net.onyx.loader.api.Event;

/** Resources were reloaded (no payload). */
public final class OnResourceReload extends Event<Void> {
    public OnResourceReload() {
        super(null);
    }
}
