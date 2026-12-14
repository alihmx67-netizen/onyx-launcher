package net.onyx.client.input;

/**
 * Mouse input abstraction used by the HUD editor and the Click GUI.
 * The real implementation comes from the game adapter; tests and tools use
 * {@link SimulatedMouse} to drive the same code paths deterministically.
 */
public interface MouseInput {

    /** Current cursor x in screen pixels. */
    float x();

    /** Current cursor y in screen pixels. */
    float y();

    /** Whether the left mouse button is currently held. */
    boolean leftDown();

    /** Whether the right mouse button is currently held. */
    boolean rightDown();

    /** Scroll wheel delta since the last frame (positive = up). */
    float scrollDelta();
}
