package net.onyx.loader.api;

/**
 * Base class of all ONYX events, carrying a generic payload {@code T}.
 * Concrete events live in {@code net.onyx.api.event}.
 *
 * @param <T> payload type (may be {@code Void} for stateless events)
 */
public abstract class Event<T> {

    private final T payload;

    protected Event(T payload) {
        this.payload = payload;
    }

    /** The event payload. */
    public T getPayload() {
        return payload;
    }

    @Override
    public String toString() {
        return getClass().getSimpleName() + "{payload=" + payload + "}";
    }
}
