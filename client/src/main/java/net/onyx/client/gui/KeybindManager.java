package net.onyx.client.gui;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Global keybind registry: key code -&gt; module id. Bindings toggle the
 * bound module when the key is pressed (see {@code ClientRuntime}).
 */
public final class KeybindManager {

    private final Map<Integer, String> keyToModule = new LinkedHashMap<>();

    /** Binds a key to a module (replaces any existing binding of that key). */
    public void bind(int keyCode, String moduleId) {
        if (keyCode <= 0) {
            throw new IllegalArgumentException("key code must be positive (0 = unbound)");
        }
        keyToModule.put(keyCode, moduleId);
    }

    public void unbind(int keyCode) {
        keyToModule.remove(keyCode);
    }

    /** Module id bound to the key, or null. */
    public String moduleIdFor(int keyCode) {
        return keyToModule.get(keyCode);
    }

    /** The binding (if any) that points at the given module. */
    public Integer keyFor(String moduleId) {
        for (Map.Entry<Integer, String> entry : keyToModule.entrySet()) {
            if (entry.getValue().equals(moduleId)) {
                return entry.getKey();
            }
        }
        return null;
    }

    public Map<Integer, String> snapshot() {
        return new LinkedHashMap<>(keyToModule);
    }

    public void clear() {
        keyToModule.clear();
    }

    public int count() {
        return keyToModule.size();
    }

    // ------------------------------------------------------------ persistence

    public Map<String, Object> toJson() {
        Map<String, Object> map = new LinkedHashMap<>();
        for (Map.Entry<Integer, String> entry : keyToModule.entrySet()) {
            map.put(String.valueOf(entry.getKey()), entry.getValue());
        }
        return map;
    }

    @SuppressWarnings("unchecked")
    public void fromJson(Map<String, Object> map) {
        keyToModule.clear();
        if (map == null) {
            return;
        }
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            try {
                keyToModule.put(Integer.parseInt(entry.getKey()), String.valueOf(entry.getValue()));
            } catch (NumberFormatException ignored) {
                // tolerate foreign keys
            }
        }
    }
}
