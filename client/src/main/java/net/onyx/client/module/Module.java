package net.onyx.client.module;

import net.onyx.client.module.setting.Setting;

import java.util.Collections;
import java.util.List;

/**
 * A client module (feature) of the ONYX official client.
 *
 * <p>Modules are strictly quality-of-life / utility features. The category
 * enum has no cheat categories and {@link ModuleManager} additionally
 * rejects banned names/ids with a clear message, so a cheat module
 * (ESP/killaura/...) can never join the registry.</p>
 */
public class Module {

    private final String id;
    private final String name;
    private final String description;
    private final ModuleCategory category;
    private final List<Setting> settings;

    private int keybind; // 0 = unbound
    private boolean enabled;

    public Module(String id, String name, String description, ModuleCategory category, List<Setting> settings) {
        if (id == null || !id.matches("[a-z][a-z0-9_-]{1,63}")) {
            throw new IllegalArgumentException("invalid module id: " + id);
        }
        this.id = id;
        this.name = name == null || name.trim().isEmpty() ? id : name.trim();
        this.description = description == null ? "" : description;
        this.category = category == null ? ModuleCategory.UTILITY : category;
        this.settings = settings == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(new java.util.ArrayList<>(settings));
    }

    public String id() {
        return id;
    }

    public String name() {
        return name;
    }

    public String description() {
        return description;
    }

    public ModuleCategory category() {
        return category;
    }

    public List<Setting> settings() {
        return settings;
    }

    public Setting setting(String settingId) {
        for (Setting setting : settings) {
            if (setting.id().equals(settingId)) {
                return setting;
            }
        }
        return null;
    }

    public int keybind() {
        return keybind;
    }

    public void setKeybind(int keyCode) {
        this.keybind = keyCode;
    }

    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Enables/disables the module without firing the event
     * (the {@link ModuleManager} is responsible for the event).
     */
    void setEnabledInternal(boolean value) {
        if (this.enabled == value) {
            return;
        }
        this.enabled = value;
        if (value) {
            onEnabled();
        } else {
            onDisabled();
        }
    }

    /** Hook for subclasses, called after enabling. */
    protected void onEnabled() {
    }

    /** Hook for subclasses, called after disabling. */
    protected void onDisabled() {
    }

    @Override
    public String toString() {
        return id + "[" + category + (enabled ? ", ON" : ", off") + "]";
    }
}
