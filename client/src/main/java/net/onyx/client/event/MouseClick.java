package net.onyx.client.event;

import net.onyx.loader.api.Event;

/**
 * Internal (client-side) event: a real mouse button was pressed/released.
 *
 * <p>Posted by the overlay's global mouse hook ({@code MouseHook} on
 * Windows) - it extends the API event vocabulary without touching
 * {@code onyx-api}. {@code ClientRuntime} subscribes to it and feeds the
 * CPS and keystroke trackers, so {@code CpsHud} shows real clicks coming
 * from the operating system level.</p>
 *
 * <p>Button codes are the GLFW mouse-button codes the client already uses:
 * 0 = left, 1 = right, 2 = middle, 3/4 = X1/X2.</p>
 */
public final class MouseClick extends Event<MouseClick.Payload> {

    /** Full click snapshot carried as the event payload (Java 8 form of a record). */
    public static final class Payload {
        private final int button;
        private final int screenX;
        private final int screenY;
        private final boolean down;
        private final long timestampMillis;

        public Payload(int button, int screenX, int screenY, boolean down, long timestampMillis) {
            this.button = button;
            this.screenX = screenX;
            this.screenY = screenY;
            this.down = down;
            this.timestampMillis = timestampMillis;
        }

        /** GLFW mouse-button code (0 = left, 1 = right, ...). */
        public int button() {
            return button;
        }

        /** Cursor x in physical screen pixels at the moment of the click. */
        public int screenX() {
            return screenX;
        }

        /** Cursor y in physical screen pixels at the moment of the click. */
        public int screenY() {
            return screenY;
        }

        /** true = pressed, false = released. */
        public boolean down() {
            return down;
        }

        /** Wall-clock timestamp of the click (millis). */
        public long timestampMillis() {
            return timestampMillis;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof Payload)) {
                return false;
            }
            Payload other = (Payload) o;
            return this.button == other.button
                    && this.screenX == other.screenX
                    && this.screenY == other.screenY
                    && this.down == other.down
                    && this.timestampMillis == other.timestampMillis;
        }

        @Override
        public int hashCode() {
            int result = 31 + button;
            result = 31 * result + screenX;
            result = 31 * result + screenY;
            result = 31 * result + (down ? 1 : 0);
            result = 31 * result + (int) (timestampMillis ^ (timestampMillis >>> 32));
            return result;
        }

        @Override
        public String toString() {
            return "Payload[button=" + button + ", screenX=" + screenX + ", screenY=" + screenY
                    + ", down=" + down + ", timestampMillis=" + timestampMillis + "]";
        }
    }

    private final int button;
    private final int screenX;
    private final int screenY;
    private final boolean down;
    private final long timestampMillis;

    public MouseClick(int button, int screenX, int screenY, boolean down, long timestampMillis) {
        super(new Payload(button, screenX, screenY, down, timestampMillis));
        this.button = button;
        this.screenX = screenX;
        this.screenY = screenY;
        this.down = down;
        this.timestampMillis = timestampMillis;
    }

    /** GLFW mouse-button code (0 = left, 1 = right, ...). */
    public int button() {
        return button;
    }

    /** Cursor x in physical screen pixels at the moment of the click. */
    public int screenX() {
        return screenX;
    }

    /** Cursor y in physical screen pixels at the moment of the click. */
    public int screenY() {
        return screenY;
    }

    /** true = pressed, false = released. */
    public boolean down() {
        return down;
    }

    /** Wall-clock timestamp of the click (millis). */
    public long timestampMillis() {
        return timestampMillis;
    }
}
