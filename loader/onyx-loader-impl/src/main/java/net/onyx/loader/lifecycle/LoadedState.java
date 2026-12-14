package net.onyx.loader.lifecycle;

/**
 * Per-mod loading lifecycle state machine (system 7).
 * The full progression is:
 * CONSTRUCT &rarr; PRE_LAUNCH &rarr; EARLY_INIT &rarr; INIT &rarr; POST_INIT &rarr;
 * STARTED &rarr; STOPPING &rarr; STOPPED, with failure isolation into
 * {@link #FAILED} and early rejection into {@link #DROPPED}.
 */
public enum LoadedState {
    DISCOVERED,
    METADATA_PARSED,
    VALIDATED,
    DEPENDENCIES_RESOLVED,
    SORTED,
    CLASSES_LOADED,
    ENTRYPOINTS_INSTANTIATED,
    CONSTRUCTED,
    PRE_LAUNCHED,
    EARLY_INITIALIZED,
    INITIALIZED,
    POST_INITIALIZED,
    STARTED,
    STOPPING,
    STOPPED,
    FAILED,
    DROPPED;

    public boolean isTerminalFailure() {
        return this == FAILED || this == DROPPED;
    }

    public boolean isStartedOrBeyond() {
        return this == STARTED || this == STOPPING || this == STOPPED;
    }
}
