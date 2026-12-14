package net.onyx.client.module.setting;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Base class of every module/HUD setting. A setting knows how to serialize
 * itself into plain Java values (compatible with {@code net.onyx.client.util.Json})
 * and how to restore itself from them, so whole profiles can be saved and
 * reloaded losslessly.
 */
public abstract class Setting {

    private final String id;
    private final String label;

    protected Setting(String id, String label) {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("setting id is required");
        }
        this.id = id;
        // Java 8 replacement for Objects.requireNonNullElse
        this.label = label == null ? id : label;
    }

    public String id() {
        return id;
    }

    public String label() {
        return label;
    }

    /** Type tag used in JSON documents ("bool", "slider", "color", "mode"). */
    public abstract String type();

    /** Current value as a JSON-compatible Java value. */
    protected abstract Object valueAsJson();

    /** Restores the value from a JSON-compatible Java value (tolerant of bad input). */
    public abstract void readFromJson(Object value);

    /** Serializes this setting (id + type + value). */
    public final Map<String, Object> toJson() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", id);
        map.put("type", type());
        map.put("value", valueAsJson());
        return map;
    }

    /** Restores from the {@link #toJson()} shape; also accepts a bare value. */
    public final void fromJson(Map<String, Object> map) {
        Object value = map.get("value");
        if (value == null && !map.containsKey("value")) {
            value = map.get(id); // bare value form
        }
        readFromJson(value);
    }

    @Override
    public String toString() {
        return type() + "[" + id + "=" + valueAsJson() + "]";
    }
}
