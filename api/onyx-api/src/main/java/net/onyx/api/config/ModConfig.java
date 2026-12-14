package net.onyx.api.config;

import java.nio.file.Path;
import java.util.Map;

/**
 * Per-mod JSON configuration stored at {@code config/<modid>.json}.
 *
 * <p>The interface lives in the modding API; the JSON implementation
 * ({@code net.onyx.loader.config.JsonModConfig}) is provided by the loader
 * and handed to mods through {@code OnyxApi.getConfig(modId)}.</p>
 */
public interface ModConfig {

    Path file();

    Object get(String key);

    Object get(String key, Object defaultValue);

    String getString(String key, String defaultValue);

    int getInt(String key, int defaultValue);

    long getLong(String key, long defaultValue);

    boolean getBoolean(String key, boolean defaultValue);

    double getDouble(String key, double defaultValue);

    void set(String key, Object value);

    void remove(String key);

    boolean has(String key);

    Map<String, Object> asMap();

    /** Persists the current map to {@link #file()}. */
    void save();

    /** Re-reads the file, discarding unsaved changes. */
    void reload();
}
