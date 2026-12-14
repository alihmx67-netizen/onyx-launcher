package net.onyx.api.registry;

import net.onyx.loader.api.OnyxLogger;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Extensible registry for items, blocks and entities.
 *
 * <p>Registration goes into plain maps plus an optional listener chain.
 * <b>Honest status:</b> this registry is fully functional as a data store,
 * but the real game registry binding happens in a future "game adapter"
 * layer - the loader fires {@link RegistryListener} notifications exactly
 * for that purpose.</p>
 */
public final class OnyxRegistry {

    private static final Pattern ID_PATTERN = Pattern.compile("^[a-z][a-z0-9_-]{1,63}$");

    /** Kind of registered object. */
    public enum Type { ITEM, BLOCK, ENTITY }

    private final Map<Type, LinkedHashMap<String, Object>> values = new LinkedHashMap<>();
    private final List<RegistryListener> listeners = new ArrayList<>();
    private final OnyxLogger log = OnyxLogger.get("onyx-registry");

    public OnyxRegistry() {
        for (Type t : Type.values()) {
            values.put(t, new LinkedHashMap<>());
        }
    }

    public Object registerItem(String id, Object item) {
        return register(Type.ITEM, id, item);
    }

    public Object registerBlock(String id, Object block) {
        return register(Type.BLOCK, id, block);
    }

    public Object registerEntity(String id, Object entity) {
        return register(Type.ENTITY, id, entity);
    }

    public Object register(Type type, String id, Object value) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(value, "value");
        if (id == null || !ID_PATTERN.matcher(id).matches()) {
            throw new IllegalArgumentException("invalid registry id: " + id);
        }
        Map<String, Object> map = values.get(type);
        synchronized (map) {
            Object previous = map.putIfAbsent(id, value);
            if (previous != null) {
                throw new IllegalArgumentException(type + " id already registered: " + id);
            }
        }
        log.debug("registered " + type + " '" + id + "'");
        for (RegistryListener listener : snapshotListeners()) {
            try {
                listener.onRegister(type, id, value);
            } catch (RuntimeException e) {
                log.warn("registry listener failed for " + id + ": " + e);
            }
        }
        return value;
    }

    public Object get(Type type, String id) {
        Map<String, Object> map = values.get(type);
        synchronized (map) {
            return map.get(id);
        }
    }

    public boolean contains(Type type, String id) {
        return get(type, id) != null;
    }

    public Map<String, Object> entries(Type type) {
        Map<String, Object> map = values.get(type);
        synchronized (map) {
            return Collections.unmodifiableMap(new LinkedHashMap<>(map));
        }
    }

    public int totalCount() {
        int total = 0;
        for (Type t : Type.values()) {
            total += entries(t).size();
        }
        return total;
    }

    public void addListener(RegistryListener listener) {
        if (listener != null) {
            synchronized (listeners) {
                listeners.add(listener);
            }
        }
    }

    /** Unmodifiable snapshot of everything registered. */
    public Map<Type, Map<String, Object>> snapshot() {
        Map<Type, Map<String, Object>> snap = new LinkedHashMap<>();
        for (Type t : Type.values()) {
            snap.put(t, entries(t));
        }
        return snap;
    }

    private List<RegistryListener> snapshotListeners() {
        synchronized (listeners) {
            return new ArrayList<>(listeners);
        }
    }
}
