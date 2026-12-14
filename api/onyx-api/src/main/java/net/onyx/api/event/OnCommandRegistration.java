package net.onyx.api.event;

import net.onyx.loader.api.Event;

/** A command was registered. Payload: command name. */
public final class OnCommandRegistration extends Event<String> {
    public OnCommandRegistration(String commandName) {
        super(commandName);
    }

    public String commandName() {
        return getPayload();
    }
}
