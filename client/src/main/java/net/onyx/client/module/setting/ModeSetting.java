package net.onyx.client.module.setting;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Enumerated-value setting rendered as {@code < mode >} arrows in the Click GUI. */
public final class ModeSetting extends Setting {

    private final List<String> modes;
    private int index;

    public ModeSetting(String id, String label, List<String> modes, String defaultValue) {
        super(id, label);
        if (modes == null || modes.isEmpty()) {
            throw new IllegalArgumentException("mode setting needs at least one mode");
        }
        this.modes = Collections.unmodifiableList(new ArrayList<String>(modes));
        // Java 8 replacement for Objects.requireNonNullElse
        String resolvedDefault = defaultValue == null ? this.modes.get(0) : defaultValue;
        this.index = Math.max(0, this.modes.indexOf(resolvedDefault));
        if (this.index == -1) {
            this.index = 0;
        }
    }

    public List<String> modes() {
        return modes;
    }

    public String get() {
        return modes.get(index);
    }

    public void set(String mode) {
        int found = modes.indexOf(mode);
        if (found >= 0) {
            index = found;
        }
    }

    /** Steps to the next mode (wraps around). */
    public void cycle() {
        index = (index + 1) % modes.size();
    }

    /** Steps to the previous mode (wraps around). */
    public void cycleBack() {
        index = (index - 1 + modes.size()) % modes.size();
    }

    @Override
    public String type() {
        return "mode";
    }

    @Override
    protected Object valueAsJson() {
        return get();
    }

    @Override
    public void readFromJson(Object value) {
        if (value instanceof String) {
            set((String) value);
        }
    }
}
