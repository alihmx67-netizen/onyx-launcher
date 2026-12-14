package net.onyx.api.command;

import net.onyx.loader.api.OnyxLogger;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Registry for mod commands. Full execution wiring into the game console is
 * part of the future game adapter; the loader-side data store and dispatch
 * are functional now.
 */
public final class CommandRegistry {

    private static final Pattern NAME_PATTERN = Pattern.compile("^[a-z][a-z0-9_]{0,31}$");

    private final Map<String, CommandExecutor> commands = new LinkedHashMap<>();
    private final OnyxLogger log = OnyxLogger.get("onyx-commands");

    public void register(String name, CommandExecutor executor) {
        if (name == null || !NAME_PATTERN.matcher(name).matches()) {
            throw new IllegalArgumentException("invalid command name: " + name);
        }
        if (executor == null) {
            throw new IllegalArgumentException("executor required for command: " + name);
        }
        synchronized (commands) {
            if (commands.containsKey(name)) {
                throw new IllegalArgumentException("command already registered: " + name);
            }
            commands.put(name, executor);
        }
        log.debug("command registered: " + name);
    }

    /** Executes a command if present. */
    public Optional<String> execute(String name, String[] args) {
        CommandExecutor executor;
        synchronized (commands) {
            executor = commands.get(name);
        }
        if (executor == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(executor.execute(args == null ? new String[0] : args));
    }

    public boolean contains(String name) {
        synchronized (commands) {
            return commands.containsKey(name);
        }
    }

    public int count() {
        synchronized (commands) {
            return commands.size();
        }
    }

    public Map<String, CommandExecutor> snapshot() {
        synchronized (commands) {
            return Collections.unmodifiableMap(new LinkedHashMap<>(commands));
        }
    }
}
