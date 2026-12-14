package net.onyx.client.hud;

import java.util.List;

/**
 * Default {@link ClientDataProvider}: every value is {@code null}.
 *
 * <p>HUD elements render an explicit "—" for each unknown value, so the
 * HUD stays honest until a real provider is installed by the game-adapter
 * layer. It never fabricates FPS, ping, coordinates or any other stat.</p>
 */
public final class NullDataProvider implements ClientDataProvider {

    public static final NullDataProvider INSTANCE = new NullDataProvider();

    @Override
    public Integer fps() {
        return null;
    }

    @Override
    public Integer pingMs() {
        return null;
    }

    @Override
    public Integer posX() {
        return null;
    }

    @Override
    public Integer posY() {
        return null;
    }

    @Override
    public Integer posZ() {
        return null;
    }

    @Override
    public Double yaw() {
        return null;
    }

    @Override
    public Double pitch() {
        return null;
    }

    @Override
    public String facing() {
        return null;
    }

    @Override
    public Boolean inGame() {
        return null;
    }

    @Override
    public String worldName() {
        return null;
    }

    @Override
    public String serverAddress() {
        return null;
    }

    @Override
    public String serverMotd() {
        return null;
    }

    @Override
    public Integer playersOnline() {
        return null;
    }

    @Override
    public Integer playersMax() {
        return null;
    }

    @Override
    public Double cpuLoadPercent() {
        return null;
    }

    @Override
    public Long memoryUsedBytes() {
        return null;
    }

    @Override
    public Long memoryMaxBytes() {
        return null;
    }

    @Override
    public String gpuName() {
        return null;
    }

    @Override
    public List<ArmorPiece> armor() {
        return null;
    }

    @Override
    public List<PotionEffect> effects() {
        return null;
    }

    @Override
    public List<String> hotbarItems() {
        return null;
    }
}
