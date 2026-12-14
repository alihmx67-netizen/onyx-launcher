package net.onyx.client.config;

import net.onyx.client.module.ModuleManager;
import net.onyx.client.perf.PerformanceGuard;
import net.onyx.client.theme.ClientTheme;
import net.onyx.client.util.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The client's root configuration file ({@code client-config.json}):
 * theme, Click GUI key, keybinds, module states, HUD layout, guard tuning
 * and the active HUD profile name.
 */
public final class ClientConfig {

    public static final String FILE_NAME = "client-config.json";

    private final Path file;

    // plain fields, mirrored into JSON on save
    public String theme = ClientTheme.ThemeId.ONYX_PURPLE.name();
    public int clickGuiKey = 344; // GLFW right shift
    public Double manualScale = null;
    public double hudBudgetMillis = 2.5;
    public String activeHudProfile = "default";
    public Map<String, String> keybinds = new LinkedHashMap<>();

    public ClientConfig(Path configDir) {
        this.file = configDir == null ? java.nio.file.Paths.get(FILE_NAME) : configDir.resolve(FILE_NAME);
    }

    public Path file() {
        return file;
    }

    // ------------------------------------------------------------- serialize

    public Map<String, Object> toJson(ModuleManager modules) {
        Map<String, Object> keybindJson = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : keybinds.entrySet()) {
            keybindJson.put(entry.getKey(), entry.getValue());
        }
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("configVersion", 1);
        root.put("theme", theme);
        root.put("clickGuiKey", clickGuiKey);
        root.put("manualScale", manualScale);
        root.put("hudBudgetMillis", hudBudgetMillis);
        root.put("activeHudProfile", activeHudProfile);
        root.put("keybinds", keybindJson);
        root.putAll(modules.toJson());
        return root;
    }

    /**
     * Applies a parsed config document to this config object and to the
     * module states. Used by both {@link #load(ModuleManager)} (file) and
     * the runtime's full-settings import (string).
     */
    public void apply(Map<String, Object> root, ModuleManager modules) {
        theme = Json.getString(root, "theme", theme);
        clickGuiKey = Json.getInt(root, "clickGuiKey", clickGuiKey);
        Object manual = root.get("manualScale");
        if (manual instanceof Number) {
            manualScale = ((Number) manual).doubleValue();
        } else {
            manualScale = null;
        }
        hudBudgetMillis = Json.getDouble(root, "hudBudgetMillis", hudBudgetMillis);
        activeHudProfile = Json.getString(root, "activeHudProfile", activeHudProfile);
        keybinds = new LinkedHashMap<>();
        Map<String, Object> keybindJson = Json.getMap(root, "keybinds");
        for (Map.Entry<String, Object> entry : keybindJson.entrySet()) {
            if (entry.getValue() instanceof String) {
                keybinds.put(entry.getKey(), (String) entry.getValue());
            }
        }
        modules.fromJson(root);
    }

    /** Saves the config to disk. */
    public void save(ModuleManager modules) throws IOException {
        Files.createDirectories(file.getParent());
        // Java 11 Files.writeString replaced with Java 8 byte write
        Files.write(file, Json.writePretty(toJson(modules)).getBytes(StandardCharsets.UTF_8));
    }

    /** Loads the config from disk (missing file = defaults kept). @return false when no file existed */
    public boolean load(ModuleManager modules) throws IOException {
        if (!Files.exists(file)) {
            return false;
        }
        // Java 11 Files.readString replaced with Java 8 byte read
        apply(Json.parseObject(new String(Files.readAllBytes(file), StandardCharsets.UTF_8)), modules);
        return true;
    }

    // ------------------------------------------------------------ guard hook

    /** Applies the manual-scale / budget settings to the guard. */
    public void applyToGuard(PerformanceGuard guard) {
        guard.setManualScale(manualScale);
        guard.setFrameBudgetMillis(hudBudgetMillis);
    }
}
