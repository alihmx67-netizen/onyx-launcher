package net.onyx.loader.pipeline;

/** A mod rejected at a specific pipeline stage. */
public final class ModDrop {

    public final String modId;   // may be null when unknown yet
    public final String path;
    public final String stage;
    public final String reason;

    public ModDrop(String modId, String path, String stage, String reason) {
        this.modId = modId;
        this.path = path;
        this.stage = stage;
        this.reason = reason;
    }

    @Override
    public String toString() {
        return "[" + stage + "] " + (modId == null ? path : modId) + " -> " + reason;
    }
}
