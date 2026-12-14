package net.onyx.api.network;

/**
 * Receives raw packet payloads on a {@link ChannelId}.
 *
 * <p><b>Scaffold status:</b> contract only - the transport (client/server
 * sockets or game-internal packets) belongs to the future game adapter
 * layer. Keeping the contract now lets mods declare listeners without
 * API churn later.</p>
 */
public interface PacketListener {

    /**
     * Called when a payload arrives on the subscribed channel.
     *
     * @param channel the channel the payload arrived on
     * @param payload raw bytes (encoding defined by the mod)
     * @return optional reply bytes, or {@code null} for fire-and-forget
     */
    byte[] onReceive(ChannelId channel, byte[] payload);
}
