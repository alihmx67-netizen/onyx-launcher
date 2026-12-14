package net.onyx.client.module;

import net.onyx.loader.api.Event;

/**
 * Posted on the event bus whenever a module was toggled.
 * Carries the module as payload plus the new state.
 */
public final class ModuleToggledEvent extends Event<Module> {

    private final boolean enabled;

    public ModuleToggledEvent(Module module, boolean enabled) {
        super(module);
        this.enabled = enabled;
    }

    public Module module() {
        return getPayload();
    }

    public boolean isEnabled() {
        return enabled;
    }
}
