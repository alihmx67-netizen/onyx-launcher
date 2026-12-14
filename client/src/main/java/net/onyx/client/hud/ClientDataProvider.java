package net.onyx.client.hud;

import java.util.List;

/**
 * Data source of the HUD elements.
 *
 * <p><b>Honest status:</b> this interface is filled by real game data later,
 * through the game-adapter layer (the piece that reads the real client
 * state inside the game engine). The default implementation,
 * {@link NullDataProvider}, answers {@code null} for every value; HUD
 * elements render an explicit "—" for unknown values instead of inventing
 * numbers.</p>
 *
 * <p>Every getter returns {@code null} (or a {@code null} list) while the
 * value is unavailable - never a fabricated number.</p>
 */
public interface ClientDataProvider {

    /** One armor slot snapshot (Java 8 form of a record). */
    final class ArmorPiece {
        private final String name;
        private final int durability;
        private final int maxDurability;

        public ArmorPiece(String name, int durability, int maxDurability) {
            this.name = name;
            this.durability = durability;
            this.maxDurability = maxDurability;
        }

        public String name() {
            return name;
        }

        public int durability() {
            return durability;
        }

        public int maxDurability() {
            return maxDurability;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof ArmorPiece)) {
                return false;
            }
            ArmorPiece other = (ArmorPiece) o;
            return this.durability == other.durability
                    && this.maxDurability == other.maxDurability
                    && java.util.Objects.equals(this.name, other.name);
        }

        @Override
        public int hashCode() {
            int result = name == null ? 0 : name.hashCode();
            result = 31 * result + durability;
            result = 31 * result + maxDurability;
            return result;
        }

        @Override
        public String toString() {
            return "ArmorPiece[name=" + name + ", durability=" + durability
                    + ", maxDurability=" + maxDurability + "]";
        }
    }

    /** One active status effect snapshot (Java 8 form of a record). */
    final class PotionEffect {
        private final String name;
        private final int amplifier;
        private final int durationSeconds;

        public PotionEffect(String name, int amplifier, int durationSeconds) {
            this.name = name;
            this.amplifier = amplifier;
            this.durationSeconds = durationSeconds;
        }

        public String name() {
            return name;
        }

        public int amplifier() {
            return amplifier;
        }

        public int durationSeconds() {
            return durationSeconds;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof PotionEffect)) {
                return false;
            }
            PotionEffect other = (PotionEffect) o;
            return this.amplifier == other.amplifier
                    && this.durationSeconds == other.durationSeconds
                    && java.util.Objects.equals(this.name, other.name);
        }

        @Override
        public int hashCode() {
            int result = name == null ? 0 : name.hashCode();
            result = 31 * result + amplifier;
            result = 31 * result + durationSeconds;
            return result;
        }

        @Override
        public String toString() {
            return "PotionEffect[name=" + name + ", amplifier=" + amplifier
                    + ", durationSeconds=" + durationSeconds + "]";
        }
    }

    /** Frames per second, or {@code null} when unknown. */
    Integer fps();

    /** Network ping in milliseconds, or {@code null}. */
    Integer pingMs();

    /** Player position X, or {@code null}. */
    Integer posX();

    /** Player position Y, or {@code null}. */
    Integer posY();

    /** Player position Z, or {@code null}. */
    Integer posZ();

    /** Yaw in degrees, or {@code null}. */
    Double yaw();

    /** Pitch in degrees, or {@code null}. */
    Double pitch();

    /** Raw facing string from the game (may be null; DirectionHud derives N/E/S/W). */
    String facing();

    /** Whether the player is in a world right now, or {@code null} when unknown. */
    Boolean inGame();

    /** World/dimension name, or {@code null}. */
    String worldName();

    /** Server address, or {@code null} in single player. */
    String serverAddress();

    /** Server MOTD, or {@code null}. */
    String serverMotd();

    /** Players online on the server, or {@code null}. */
    Integer playersOnline();

    /** Server max players, or {@code null}. */
    Integer playersMax();

    /** CPU load 0..100, or {@code null} (needs the adapter/OS hooks). */
    Double cpuLoadPercent();

    /** JVM/game memory used in bytes, or {@code null}. */
    Long memoryUsedBytes();

    /** JVM/game memory max in bytes, or {@code null}. */
    Long memoryMaxBytes();

    /** GPU name, or {@code null} (needs the adapter). */
    String gpuName();

    /** Armor pieces (up to 4), or {@code null} when unknown. */
    List<ArmorPiece> armor();

    /** Active status effects, or {@code null} when unknown. */
    List<PotionEffect> effects();

    /** Hotbar item labels (9 entries), or {@code null} when unknown. */
    List<String> hotbarItems();
}
