package net.onyx.loader.lifecycle;

import net.onyx.loader.ModContainer;

/**
 * Lifecycle phases (system 7). Each phase has a required entry state so
 * progression is blocked for failed/isolated mods.
 */
public enum LifecyclePhase {
    CONSTRUCT(LoadedState.ENTRYPOINTS_INSTANTIATED, LoadedState.CONSTRUCTED),
    PRE_LAUNCH(LoadedState.CONSTRUCTED, LoadedState.PRE_LAUNCHED),
    EARLY_INIT(LoadedState.PRE_LAUNCHED, LoadedState.EARLY_INITIALIZED),
    INIT(LoadedState.EARLY_INITIALIZED, LoadedState.INITIALIZED),
    POST_INIT(LoadedState.INITIALIZED, LoadedState.POST_INITIALIZED),
    STARTED(LoadedState.POST_INITIALIZED, LoadedState.STARTED),
    STOPPING(LoadedState.STARTED, LoadedState.STOPPING),
    STOPPED(LoadedState.STOPPING, LoadedState.STOPPED);

    public final LoadedState requiredEntryState;
    public final LoadedState producedState;

    LifecyclePhase(LoadedState requiredEntryState, LoadedState producedState) {
        this.requiredEntryState = requiredEntryState;
        this.producedState = producedState;
    }

    public boolean canEnter(ModContainer mod) {
        return mod.state() == requiredEntryState;
    }
}
