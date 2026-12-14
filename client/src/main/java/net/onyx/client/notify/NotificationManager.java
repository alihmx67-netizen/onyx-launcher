package net.onyx.client.notify;

import net.onyx.client.render.FontSpec;
import net.onyx.client.render.RenderContext;
import net.onyx.client.theme.ClientTheme;
import net.onyx.client.util.Colors;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;

/**
 * Toast-style notification queue with display duration and priority.
 *
 * <p>Notifications are drawn bottom-right through the abstract
 * {@link RenderContext}: higher priority first (top of the stack), newest
 * first within the same priority. Expired notifications are evicted by
 * {@link #tick(long, long)}. Time is always passed in explicitly so tests
 * stay deterministic.</p>
 */
public final class NotificationManager {

    /** Notification priority; higher values are shown first. */
    public enum Priority {
        LOW(0), NORMAL(1), HIGH(2), CRITICAL(3);

        private final int level;

        Priority(int level) {
            this.level = level;
        }

        public int level() {
            return level;
        }
    }

    /** One queued notification. */
    public static final class Notification {
        public final String title;
        public final String message;
        public final Priority priority;
        public final long durationMillis;
        public final long createdAtMillis;
        public final long id;

        Notification(String title, String message, Priority priority, long durationMillis,
                     long createdAtMillis, long id) {
            this.title = title;
            this.message = message;
            this.priority = priority;
            this.durationMillis = durationMillis;
            this.createdAtMillis = createdAtMillis;
            this.id = id;
        }

        public boolean expired(long nowMillis) {
            return nowMillis - createdAtMillis >= durationMillis;
        }

        @Override
        public String toString() {
            return "[" + priority + "] " + title + ": " + message;
        }
    }

    private final List<Notification> queue = new ArrayList<>();
    private long nextId = 1;

    /** Pushes a notification (queue order does not matter; rendering orders by priority). */
    public void push(String title, String message, Priority priority, long durationMillis, long nowMillis) {
        if (title == null && message == null) {
            throw new IllegalArgumentException("notification needs a title or message");
        }
        queue.add(new Notification(title == null ? "" : title, message == null ? "" : message,
                priority == null ? Priority.NORMAL : priority, Math.max(250, durationMillis), nowMillis,
                nextId++));
    }

    /** Convenience overload using the wall clock. */
    public void push(String title, String message, Priority priority, long durationMillis) {
        push(title, message, priority, durationMillis, System.currentTimeMillis());
    }

    /** Evicts expired notifications. @return number of evicted entries */
    public int tick(long nowMillis) {
        int before = queue.size();
        Iterator<Notification> iterator = queue.iterator();
        while (iterator.hasNext()) {
            if (iterator.next().expired(nowMillis)) {
                iterator.remove();
            }
        }
        return before - queue.size();
    }

    /** Active notifications ordered: priority desc, then newest first. */
    public List<Notification> activeOrdered(long nowMillis) {
        List<Notification> active = new ArrayList<>();
        for (Notification notification : queue) {
            if (!notification.expired(nowMillis)) {
                active.add(notification);
            }
        }
        active.sort(Comparator
                .comparingLong((Notification n) -> -n.priority.level())
                .thenComparing(n -> -n.createdAtMillis)
                .thenComparing(n -> -n.id));
        return active;
    }

    public int count() {
        return queue.size();
    }

    public void clear() {
        queue.clear();
    }

    /** Renders the active notifications bottom-right; higher priority on top. */
    public void render(RenderContext ctx, ClientTheme.Palette palette, long nowMillis) {
        List<Notification> active = activeOrdered(nowMillis);
        float screenW = ctx.getScreenWidth();
        float screenH = ctx.getScreenHeight();
        float y = screenH - 12.0f;

        for (Notification notification : active) {
            String title = notification.title;
            String message = notification.message;
            float titleWidth = ctx.textWidth(title, FontSpec.BOLD);
            float messageWidth = ctx.textWidth(message, FontSpec.DEFAULT);
            float width = Math.max(titleWidth, messageWidth) + 10.0f;
            float height = 26.0f;

            y -= height + 4.0f;
            float x = screenW - width - 8.0f;

            int border = notification.priority.level() >= Priority.HIGH.level()
                    ? palette.danger
                    : palette.accent;

            ctx.fillRect(x, y, width, height, Colors.withAlpha(palette.panel, 0.95f));
            ctx.outlineRect(x, y, width, height, Colors.withAlpha(border, 1.0f), 1.0f);
            ctx.drawText(x + 5.0f, y + 3.0f, title, Colors.withAlpha(palette.text, 1.0f), FontSpec.BOLD);
            ctx.drawText(x + 5.0f, y + 14.0f, message, Colors.withAlpha(palette.text, 0.85f), FontSpec.DEFAULT);
        }
    }
}
