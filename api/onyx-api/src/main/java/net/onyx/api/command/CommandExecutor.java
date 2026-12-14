package net.onyx.api.command;

/** Executes a registered command. @return an optional result message. */
public interface CommandExecutor {

    String execute(String[] args);
}
