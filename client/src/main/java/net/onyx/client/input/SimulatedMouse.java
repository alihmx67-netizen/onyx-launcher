package net.onyx.client.input;

/**
 * Programmatically driven {@link MouseInput} for the self-test and tooling:
 * lets tests move the cursor, press/release buttons and send scroll deltas
 * through exactly the same code paths as a real user.
 */
public final class SimulatedMouse implements MouseInput {

    private float x;
    private float y;
    private boolean leftDown;
    private boolean rightDown;
    private float scrollDelta;

    public SimulatedMouse() {
    }

    public SimulatedMouse(float x, float y) {
        this.x = x;
        this.y = y;
    }

    public void moveTo(float x, float y) {
        this.x = x;
        this.y = y;
    }

    public void pressLeft() {
        this.leftDown = true;
    }

    public void releaseLeft() {
        this.leftDown = false;
    }

    public void pressRight() {
        this.rightDown = true;
    }

    public void releaseRight() {
        this.rightDown = false;
    }

    public void scroll(float delta) {
        this.scrollDelta = delta;
    }

    /** Clears the one-frame scroll delta (call once per frame). */
    public void consumeScroll() {
        this.scrollDelta = 0;
    }

    @Override
    public float x() {
        return x;
    }

    @Override
    public float y() {
        return y;
    }

    @Override
    public boolean leftDown() {
        return leftDown;
    }

    @Override
    public boolean rightDown() {
        return rightDown;
    }

    @Override
    public float scrollDelta() {
        return scrollDelta;
    }
}
