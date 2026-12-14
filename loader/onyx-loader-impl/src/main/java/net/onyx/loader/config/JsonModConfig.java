package net.onyx.loader.config;

import net.onyx.api.config.ModConfig;
import net.onyx.loader.util.FileUtil;
import net.onyx.loader.util.JsonUtils;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * JSON implementation of the {@link ModConfig} API (system: Config API).
 * Data lives at {@code config/<modid>.json}.
 */
public final class JsonModConfig implements ModConfig {

    private final Path file;
    private Map<String, Object> data = new LinkedHashMap<>();

    public JsonModConfig(Path file) {
        this.file = file;
        reload();
    }

    private synchronized void ensureLoaded() {
        // data is loaded eagerly; hook kept for future async needs
    }

    @Override
    public Path file() {
        return file;
    }

    @Override
    public synchronized Object get(String key) {
        ensureLoaded();
        return data.get(key);
    }

    @Override
    public synchronized Object get(String key, Object defaultValue) {
        Object v = get(key);
        return v == null ? defaultValue : v;
    }

    @Override
    public synchronized String getString(String key, String defaultValue) {
        Object v = get(key);
        return v == null ? defaultValue : String.valueOf(v);
    }

    @Override
    public synchronized int getInt(String key, int defaultValue) {
        Object v = get(key);
        if (v instanceof Number) {
            return ((Number) v).intValue();
        }
        if (v instanceof String) {
            try {
                return Integer.parseInt(((String) v).trim());
            } catch (NumberFormatException ignored) {
                // fall through
            }
        }
        return defaultValue;
    }

    @Override
    public synchronized long getLong(String key, long defaultValue) {
        Object v = get(key);
        if (v instanceof Number) {
            return ((Number) v).longValue();
        }
        if (v instanceof String) {
            try {
                return Long.parseLong(((String) v).trim());
            } catch (NumberFormatException ignored) {
                // fall through
            }
        }
        return defaultValue;
    }

    @Override
    public synchronized boolean getBoolean(String key, boolean defaultValue) {
        Object v = get(key);
        if (v instanceof Boolean) {
            return (Boolean) v;
        }
        if (v instanceof String) {
            String s = (String) v;
            return s.equalsIgnoreCase("true") || s.equals("1");
        }
        return defaultValue;
    }

    @Override
    public synchronized double getDouble(String key, double defaultValue) {
        Object v = get(key);
        if (v instanceof Number) {
            return ((Number) v).doubleValue();
        }
        if (v instanceof String) {
            try {
                return Double.parseDouble(((String) v).trim());
            } catch (NumberFormatException ignored) {
                // fall through
            }
        }
        return defaultValue;
    }

    @Override
    public synchronized void set(String key, Object value) {
        ensureLoaded();
        data.put(key, value);
    }

    @Override
    public synchronized void remove(String key) {
        ensureLoaded();
        data.remove(key);
    }

    @Override
    public synchronized boolean has(String key) {
        ensureLoaded();
        return data.containsKey(key);
    }

    @Override
    public synchronized Map<String, Object> asMap() {
        ensureLoaded();
        return new LinkedHashMap<>(data);
    }

    @Override
    public synchronized void save() {
        FileUtil.writeString(file, JsonUtils.write(data, true));
    }

    @Override
    public synchronized void reload() {
        if (java.nio.file.Files.exists(file)) {
            try {
                Map<String, Object> parsed = JsonUtils.parseObject(FileUtil.readString(file));
                data = parsed == null ? new LinkedHashMap<>() : parsed;
                return;
            } catch (RuntimeException e) {
                // fall through to empty defaults
            }
        }
        data = new LinkedHashMap<>();
    }
}
