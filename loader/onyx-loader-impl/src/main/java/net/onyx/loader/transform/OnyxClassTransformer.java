package net.onyx.loader.transform;

/**
 * System 12 - a single class transformer in the transformation chain.
 * Receives the raw class bytes and returns transformed bytes (or the same
 * bytes when nothing should change).
 */
public interface OnyxClassTransformer {

    /**
     * @param className dotted class name, e.g. {@code com.example.Foo}
     * @param bytes     raw class file bytes
     * @return transformed bytes, or {@code null} to reject the class
     */
    byte[] transform(String className, byte[] bytes);

    /** Human readable description for diagnostics. */
    String describe();
}
