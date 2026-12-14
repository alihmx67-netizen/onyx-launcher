package net.onyx.loader.api;

import java.util.Map;
import java.util.function.Consumer;

/**
 * Public event bus contract implemented by the loader-impl.
 *
 * <p>Characteristics (see loader README): priority ordered dispatch
 * (HIGHEST&rarr;MONITOR), {@link Cancellable} short-circuit for lower
 * priorities, per-listener error isolation, default priority NORMAL,
 * unsubscribe support and a statistics report.</p>
 */
public interface EventBus {

    /** Subscribe a listener with an explicit priority. */
    <E extends Event<?>> void subscribe(Class<E> type, Priority priority, Consumer<E> listener);

    /** Subscribe a listener with the default {@link Priority#NORMAL}. */
    default <E extends Event<?>> void subscribe(Class<E> type, Consumer<E> listener) {
        subscribe(type, Priority.NORMAL, listener);
    }

    /** Remove a previously registered listener. @return true when removed */
    <E extends Event<?>> boolean unsubscribe(Class<E> type, Consumer<E> listener);

    /** Dispatch an event to all listeners of its exact type. @return the same event */
    Event<?> post(Event<?> event);

    /** Subscriptions count grouped by event class simple name. */
    Map<String, Integer> statistics();

    /** Total number of active subscriptions. */
    int totalSubscriptions();
}
