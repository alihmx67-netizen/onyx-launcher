package net.onyx.client.input;

/**
 * {@link MouseInput} implementation fed by the overlay's global mouse hook
 * (the same state {@code ClickGui} / {@code HudEditor} consume in-game
 * through the adapter later).
 *
 * <p>The overlay render loop takes one snapshot per frame - screen coords
 * converted into overlay-client coordinates - so the GUI sees the same
 * coordinates it renders with (1:1 with the game window client area).</p>
 */
public final class HookedMouseInput implements MouseInput {

    /** Immutable per-frame snapshot of the cursor state (Java 8 form of a record). */
    public static final class Snapshot {
        private final float x;
        private final float y;
        private final boolean leftDown;
        private final boolean rightDown;
        private final float scrollDelta;

        public Snapshot(float x, float y, boolean leftDown, boolean rightDown, float scrollDelta) {
            this.x = x;
            this.y = y;
            this.leftDown = leftDown;
            this.rightDown = rightDown;
            this.scrollDelta = scrollDelta;
        }

        public float x() {
            return x;
        }

        public float y() {
            return y;
        }

        public boolean leftDown() {
            return leftDown;
        }

        public boolean rightDown() {
            return rightDown;
        }

        public float scrollDelta() {
            return scrollDelta;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof Snapshot)) {
                return false;
            }
            Snapshot other = (Snapshot) o;
            return Float.compare(this.x, other.x) == 0
                    && Float.compare(this.y, other.y) == 0
                    && this.leftDown == other.leftDown
                    && this.rightDown == other.rightDown
                    && Float.compare(this.scrollDelta, other.scrollDelta) == 0;
        }

        @Override
        public int hashCode() {
            int result = (x == 0.0f ? 0 : Float.valueOf(x).hashCode());
            result = 31 * result + (y == 0.0f ? 0 : Float.valueOf(y).hashCode());
            result = 31 * result + (leftDown ? 1 : 0);
            result = 31 * result + (rightDown ? 1 : 0);
            result = 31 * result + (scrollDelta == 0.0f ? 0 : Float.valueOf(scrollDelta).hashCode());
            return result;
        }

        @Override
        public String toString() {
            return "Snapshot[x=" + x + ", y=" + y + ", leftDown=" + leftDown + ", rightDown=" + rightDown
                    + ", scrollDelta=" + scrollDelta + "]";
        }
    }

    private volatile Snapshot snapshot = new Snapshot(0f, 0f, false, false, 0f);

    /** Installs the snapshot consumed by every read until the next update. */
    public void update(float x, float y, boolean leftDown, boolean rightDown, float scrollDelta) {
        this.snapshot = new Snapshot(x, y, leftDown, rightDown, scrollDelta);
    }

    /** The current snapshot. */
    public Snapshot snapshot() {
        return snapshot;
    }

    @Override
    public float x() {
        return snapshot.x();
    }

    @Override
    public float y() {
        return snapshot.y();
    }

    @Override
    public boolean leftDown() {
        return snapshot.leftDown();
    }

    @Override
    public boolean rightDown() {
        return snapshot.rightDown();
    }

    @Override
    public float scrollDelta() {
        return snapshot.scrollDelta();
    }
}
