package net.onyx.loader.conflict;

import java.util.ArrayList;
import java.util.List;

/** A single detected conflict. */
public final class ConflictEntry {

    public enum ConflictType {
        DUPLICATE_ID,
        PACKAGE_OVERLAP,
        INCOMPATIBLE_DECLARED,
        REQUIREMENT_MISMATCH,
        NESTED_JAR_VERSION
    }

    public final ConflictType type;
    public final String message;
    public final List<String> mods;

    public ConflictEntry(ConflictType type, String message, List<String> mods) {
        this.type = type;
        this.message = message;
        this.mods = mods;
    }

    @Override
    public String toString() {
        return type + ": " + message;
    }
}
