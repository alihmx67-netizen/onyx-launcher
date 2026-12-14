package net.onyx.loader.event;

import net.onyx.api.event.EventBus;
import net.onyx.loader.api.Cancellable;
import net.onyx.loader.api.Event;
import net.onyx.loader.api.OnyxLogger;
import net.onyx.loader.api.Priority;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * System 13 - EventBusSystem implementation.
 *
 * <p>Priority ordered dispatch (HIGHEST&rarr;HIGH&rarr;NORMAL&rarr;LOW&rarr;LOWEST&rarr;MONITOR);
 * cancelling a {@link Cancellable} event stops all remaining listeners except
 * MONITOR ones; every listener runs in isolation (a throwing listener is
 * logged and does not stop the others); default priority is NORMAL.</p>
 */
public final class OnyxEventBus implements EventBus {

    private static final OnyxLogger LOG = OnyxLogger.get("onyx-eventbus");

    private static final class Subscription {
        final Priority priority;
        final Consumer<?> listener;
        final long seq;

        Subscription(Priority priority, Consumer<?> listener, long seq) {
            this.priority = priority;
            this.listener = listener;
            this.seq = seq;
        }
    }

    private final Map<Class<?>, List<Subscription>> listeners = new ConcurrentHashMap<>();
    private final AtomicLong sequence = new AtomicLong();
    private final AtomicLong posted = new AtomicLong();
    private final AtomicLong cancelled = new AtomicLong();
    private final AtomicLong errors = new AtomicLong();

    @Override
    public <E extends Event<?>> void subscribe(Class<E> type, Priority priority, Consumer<E> listener) {
        if (type == null || listener == null) {
            throw new IllegalArgumentException("event type and listener are required");
        }
        Priority effective = priority == null ? Priority.NORMAL : priority;
        listeners.computeIfAbsent(type, k -> new CopyOnWriteArrayList<>())
                .add(new Subscription(effective, listener, sequence.getAndIncrement()));
    }

    @Override
    @SuppressWarnings("unchecked")
    public <E extends Event<?>> boolean unsubscribe(Class<E> type, Consumer<E> listener) {
        List<Subscription> subs = listeners.get(type);
        if (subs == null) {
            return false;
        }
        return subs.removeIf(s -> s.listener == listener);
    }

    @Override
    public Event<?> post(Event<?> event) {
        posted.incrementAndGet();
        List<Subscription> subs = listeners.get(event.getClass());
        if (subs == null || subs.isEmpty()) {
            return event;
        }
        List<Subscription> ordered = new ArrayList<>(subs);
        ordered.sort(Comparator.comparingInt((Subscription s) -> s.priority.order())
                .thenComparingLong(s -> s.seq));
        boolean cancelledNow = false;
        for (Subscription subscription : ordered) {
            if (cancelledNow && subscription.priority != Priority.MONITOR) {
                continue; // cancellation short-circuits lower priorities
            }
            try {
                Consumer<Event<?>> consumer = (Consumer<Event<?>>) (Consumer<?>) subscription.listener;
                consumer.accept(event);
            } catch (Throwable t) {
                errors.incrementAndGet();
                LOG.error("listener failed for " + event.getClass().getSimpleName(), t);
            }
            if (subscription.priority != Priority.MONITOR
                    && event instanceof Cancellable
                    && ((Cancellable) event).isCancelled()) {
                cancelledNow = true;
                cancelled.incrementAndGet();
            }
        }
        return event;
    }

    @Override
    public Map<String, Integer> statistics() {
        Map<String, Integer> stats = new ConcurrentHashMap<>();
        for (Map.Entry<Class<?>, List<Subscription>> e : listeners.entrySet()) {
            stats.put(e.getKey().getSimpleName(), e.getValue().size());
        }
        return stats;
    }

    @Override
    public int totalSubscriptions() {
        int total = 0;
        for (List<Subscription> subs : listeners.values()) {
            total += subs.size();
        }
        return total;
    }

    /** Runtime statistics line for diagnostics. */
    public String statsReport() {
        return "events: " + totalSubscriptions() + " subscriptions, " + posted.get()
                + " posted, " + cancelled.get() + " cancelled, " + errors.get() + " listener errors";
    }

    public long postedCount() {
        return posted.get();
    }

    public long errorCount() {
        return errors.get();
    }
}
