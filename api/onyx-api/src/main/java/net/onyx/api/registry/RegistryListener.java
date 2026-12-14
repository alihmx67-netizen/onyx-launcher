package net.onyx.api.registry;

/**
 * Notified whenever something is registered. The future game adapter will
 * consume these notifications to inject objects into the real game registry.
 */
public interface RegistryListener {

    void onRegister(OnyxRegistry.Type type, String id, Object value);
}
