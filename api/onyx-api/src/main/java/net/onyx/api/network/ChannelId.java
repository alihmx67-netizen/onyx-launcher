package net.onyx.api.network;

/**
 * Identifier of a networking channel: {@code namespace:channel}.
 *
 * <p><b>Scaffold status:</b> contract only. Actual packet transport is a
 * future game adapter feature; this class defines the naming rules so mod
 * code can already be written against it.</p>
 */
public final class ChannelId {

    private final String namespace;
    private final String channel;

    public ChannelId(String namespace, String channel) {
        if (namespace == null || !namespace.matches("^[a-z][a-z0-9_-]{1,63}$")) {
            throw new IllegalArgumentException("invalid namespace: " + namespace);
        }
        if (channel == null || !channel.matches("^[a-z][a-z0-9_/.-]{0,127}$")) {
            throw new IllegalArgumentException("invalid channel: " + channel);
        }
        this.namespace = namespace;
        this.channel = channel;
    }

    public static ChannelId parse(String raw) {
        if (raw == null) throw new IllegalArgumentException("null channel id");
        int idx = raw.indexOf(':');
        if (idx <= 0 || idx == raw.length() - 1) {
            throw new IllegalArgumentException("channel id must be 'namespace:channel': " + raw);
        }
        return new ChannelId(raw.substring(0, idx), raw.substring(idx + 1));
    }

    public String namespace() {
        return namespace;
    }

    public String channel() {
        return channel;
    }

    @Override
    public String toString() {
        return namespace + ":" + channel;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ChannelId)) return false;
        ChannelId that = (ChannelId) o;
        return namespace.equals(that.namespace) && channel.equals(that.channel);
    }

    @Override
    public int hashCode() {
        return 31 * namespace.hashCode() + channel.hashCode();
    }
}
