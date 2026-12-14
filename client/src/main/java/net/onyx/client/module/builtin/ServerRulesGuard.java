package net.onyx.client.module.builtin;

import net.onyx.api.event.EventBus;
import net.onyx.client.module.Module;
import net.onyx.client.module.ModuleCategory;
import net.onyx.client.module.ModuleToggledEvent;
import net.onyx.client.module.setting.BoolSetting;
import net.onyx.client.module.setting.ModeSetting;
import net.onyx.client.notify.NotificationManager;
import net.onyx.client.util.Json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * ServerRulesGuard - the client's honest-rules companion.
 *
 * <p>When enabled, it watches module toggles and shows a clear warning
 * whenever a <b>rule-sensitive</b> feature (e.g. {@code Freelook}) is
 * activated: such features are allowed on many servers but explicitly
 * disallowed on others. The warning tells the user to check the server's
 * rules - it never claims a feature is universally fine.</p>
 */
public final class ServerRulesGuard extends Module {

    public static final String WARNING_TITLE = "Server Rules";

    /** Modules that may violate the rules of some servers. */
    private static final List<String> RULE_SENSITIVE = java.util.Arrays.asList("freelook");

    private final List<NotificationManager> notificationTargets = new ArrayList<>();

    public ServerRulesGuard() {
        super("server_rules_guard", "Server Rules Guard",
                "Warns when a rule-sensitive feature (like Freelook) is enabled. Check server rules.",
                ModuleCategory.UTILITY,
                java.util.Arrays.asList(
                        new ModeSetting("strictness", "Strictness",
                                java.util.Arrays.asList("notify", "notify+log"), "notify"),
                        new BoolSetting("include_chat_hint", "Chat hint", true)));
    }

    /** Registers the notification manager used to surface warnings. */
    public void bindNotifications(NotificationManager notifications) {
        if (notifications != null && !notificationTargets.contains(notifications)) {
            notificationTargets.add(notifications);
        }
    }

    /** Rule-sensitive module ids. */
    public static List<String> ruleSensitiveModules() {
        return RULE_SENSITIVE;
    }

    /**
     * Policy check for a module: returns the honest warning text when the
     * module is rule-sensitive, otherwise empty.
     */
    public Optional<String> ruleWarningFor(Module module) {
        if (module == null) {
            return Optional.empty();
        }
        if (RULE_SENSITIVE.contains(module.id())) {
            return Optional.of(module.name()
                    + " may be disallowed on some servers. Check the server's rules (/rules) "
                    + "before using it.");
        }
        return Optional.empty();
    }

    /** Event hook: called for every module toggle (subscribed by the runtime). */
    public void onModuleToggled(ModuleToggledEvent event) {
        if (!isEnabled() || !event.isEnabled()) {
            return;
        }
        Optional<String> warning = ruleWarningFor(event.module());
        if (!warning.isPresent()) {
            return;
        }
        String message = warning.get();
        for (NotificationManager notifications : notificationTargets) {
            notifications.push(WARNING_TITLE, message, NotificationManager.Priority.HIGH, 6000);
        }
        if ("notify+log".equals(((ModeSetting) setting("strictness")).get())) {
            net.onyx.loader.api.OnyxLogger.get("onyx-client")
                    .warn("[ServerRulesGuard] " + message);
        }
    }

    /** True when this guard should currently warn about the given module id. */
    public boolean isRuleSensitive(String moduleId) {
        return RULE_SENSITIVE.contains(moduleId);
    }

    // ------------------------------------------------------------ persistence

    public Map<String, Object> extraStateToJson() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("ruleSensitive", RULE_SENSITIVE);
        return map;
    }

    public void extraStateFromJson(Map<String, Object> map) {
        // rule-sensitive ids are static policy - nothing to restore, kept for symmetry
        Json.getMap(map, "ruleSensitive"); // tolerant read; unknown content ignored
    }
}
