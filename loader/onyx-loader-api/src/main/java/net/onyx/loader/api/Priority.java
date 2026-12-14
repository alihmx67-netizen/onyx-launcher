package net.onyx.loader.api;

/**
 * Listener priority for the event bus.
 * Execution order is {@code HIGHEST -> HIGH -> NORMAL -> LOW -> LOWEST -> MONITOR}.
 * {@code MONITOR} listeners always run, even when the event was cancelled.
 */
public enum Priority {
    HIGHEST(0),
    HIGH(1),
    NORMAL(2),
    LOW(3),
    LOWEST(4),
    MONITOR(5);

    private final int order;

    Priority(int order) {
        this.order = order;
    }

    /** Lower values run first. */
    public int order() {
        return order;
    }
}
