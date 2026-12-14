package net.onyx.client.module;

import net.onyx.api.event.EventBus;
import net.onyx.client.module.setting.Setting;
import net.onyx.client.util.Json;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Registry and toggle logic for client modules.
 *
 * <h2>Cheat policy (enforced at registration)</h2>
 * <p>The official ONYX client contains no cheat functionality. A module is
 * rejected with a clear {@link IllegalArgumentException} when its id or
 * name matches one of the banned cheat keywords below, or when its
 * category is outside the {@link ModuleCategory} whitelist. This is a
 * deliberate, documented gate - quality-of-life only.</p>
 */
public final class ModuleManager {

    /**
     * Banned cheat keywords (substring match, case-insensitive) checked
     * against module id and name. ESP/killaura-style features are not
     * welcome in the official client.
     */
    private static final List<String> BANNED_NAME_KEYWORDS = java.util.Arrays.asList(
            "esp", "killaura", "aimbot", "aura", "xray", "wallhack", "reach",
            "triggerbot", "autoclicker", "auto-clicker", "speedhack", "nofall",
            "antiknockback", "anti-knockback", "anti-kb", "criticals", "crit",
            "nuker", "jesus", "tracer", "freecam", "fastbreak", "fastplace",
            "nametagfilter", "hitboxes", "fullbright-blocker");

    /** Category names that would constitute cheat families (defence in depth). */
    private static final List<String> BANNED_CATEGORY_NAMES = java.util.Arrays.asList(
            "combat", "movement", "world", "player", "cheat", "exploit", "misc", "hack");

    private final EventBus eventBus;
    private final Map<String, Module> modules = new LinkedHashMap<>();

    public ModuleManager(EventBus eventBus) {
        this.eventBus = eventBus;
    }

    // ------------------------------------------------------------- registry

    /**
     * Registers a module after the cheat-policy check.
     *
     * @throws IllegalArgumentException on duplicate id or a banned
     *         module (see class doc) - the message always names the reason.
     */
    public void register(Module module) {
        if (module == null) {
            throw new IllegalArgumentException("module is required");
        }
        String rejectReason = reasonIfBanned(module.id(), module.name(), module.category().name());
        if (rejectReason != null) {
            throw new IllegalArgumentException(rejectReason);
        }
        if (modules.containsKey(module.id())) {
            throw new IllegalArgumentException("module id already registered: " + module.id());
        }
        modules.put(module.id(), module);
    }

    /** The policy verdict: a human readable rejection message, or {@code null} when allowed. */
    public static String reasonIfBanned(String id, String name, String categoryName) {
        for (String keyword : BANNED_NAME_KEYWORDS) {
            String keywordLower = keyword.toLowerCase(Locale.ROOT);
            if (id != null && id.toLowerCase(Locale.ROOT).contains(keywordLower)) {
                return "ONYX client policy: module id '" + id + "' rejected - cheat keyword '"
                        + keyword + "' is banned (no ESP/killaura-style features in the official client)";
            }
            if (name != null && name.toLowerCase(Locale.ROOT).contains(keywordLower)) {
                return "ONYX client policy: module '" + name + "' rejected - cheat keyword '"
                        + keyword + "' is banned (no ESP/killaura-style features in the official client)";
            }
        }
        if (categoryName != null) {
            String categoryLower = categoryName.toLowerCase(Locale.ROOT);
            if (BANNED_CATEGORY_NAMES.contains(categoryLower)) {
                return "ONYX client policy: module '" + name + "' rejected - category '"
                        + categoryName + "' is a banned cheat category";
            }
        }
        return null;
    }

    public Module byId(String id) {
        return modules.get(id);
    }

    /** Case-insensitive lookup by display name. */
    public Module byName(String name) {
        if (name == null) {
            return null;
        }
        for (Module module : modules.values()) {
            if (module.name().equalsIgnoreCase(name)) {
                return module;
            }
        }
        return null;
    }

    public List<Module> all() {
        // value-independent immutable copy (Java 8 replacement for List.copyOf)
        return Collections.unmodifiableList(new ArrayList<>(modules.values()));
    }

    public List<Module> byCategory(ModuleCategory category) {
        List<Module> result = new ArrayList<>();
        for (Module module : modules.values()) {
            if (module.category() == category) {
                result.add(module);
            }
        }
        return result;
    }

    public int count() {
        return modules.size();
    }

    // ------------------------------------------------------------- toggling

    /**
     * Flips the module state and posts {@link ModuleToggledEvent} on the
     * event bus (listener errors are isolated by the bus).
     *
     * @return the new state
     */
    public boolean toggle(Module module) {
        return setEnabled(module, !module.isEnabled());
    }

    /** Sets the module state and posts {@link ModuleToggledEvent}. */
    public boolean setEnabled(Module module, boolean enabled) {
        if (module == null) {
            throw new IllegalArgumentException("module is required");
        }
        boolean newState = enabled;
        module.setEnabledInternal(newState);
        eventBus.post(new ModuleToggledEvent(module, newState));
        return newState;
    }

    // ---------------------------------------------------------- persistence

    /** Serializes enabled state, keybinds and settings of all modules. */
    public Map<String, Object> toJson() {
        Map<String, Object> modulesJson = new LinkedHashMap<>();
        for (Module module : modules.values()) {
            Map<String, Object> moduleJson = new LinkedHashMap<>();
            moduleJson.put("enabled", module.isEnabled());
            moduleJson.put("keybind", module.keybind());
            Map<String, Object> settingsJson = new LinkedHashMap<>();
            for (Setting setting : module.settings()) {
                settingsJson.put(setting.id(), setting.toJson());
            }
            moduleJson.put("settings", settingsJson);
            modulesJson.put(module.id(), moduleJson);
        }
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("modules", modulesJson);
        return root;
    }

    /** Restores module states; unknown ids are ignored (forward compatible). */
    public void fromJson(Map<String, Object> root) {
        if (root == null) {
            return;
        }
        Map<String, Object> modulesJson = Json.getMap(root, "modules");
        for (Map.Entry<String, Object> entry : modulesJson.entrySet()) {
            Module module = modules.get(entry.getKey());
            if (module == null || !(entry.getValue() instanceof Map)) {
                continue;
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> moduleJson = (Map<String, Object>) entry.getValue();
            if (Json.getBoolean(moduleJson, "enabled", module.isEnabled()) != module.isEnabled()) {
                setEnabled(module, Json.getBoolean(moduleJson, "enabled", module.isEnabled()));
            }
            int keybind = Json.getInt(moduleJson, "keybind", module.keybind());
            module.setKeybind(keybind);
            Map<String, Object> settingsJson = Json.getMap(moduleJson, "settings");
            for (Setting setting : module.settings()) {
                Map<String, Object> settingJson = Json.getMap(settingsJson, setting.id());
                if (!settingJson.isEmpty()) {
                    setting.fromJson(settingJson);
                }
            }
        }
    }

    /** Sorted id list, used by diagnostics. */
    public List<String> ids() {
        List<String> ids = new ArrayList<>(modules.keySet());
        Collections.sort(ids);
        return ids;
    }

    /** Ban keyword snapshot (sorted, for tests/diagnostics). */
    public static List<String> bannedKeywords() {
        return new ArrayList<>(new TreeMap<>(byKeyword()).keySet());
    }

    private static Map<String, String> byKeyword() {
        Map<String, String> map = new LinkedHashMap<>();
        for (String keyword : BANNED_NAME_KEYWORDS) {
            map.put(keyword, keyword);
        }
        return map;
    }
}
