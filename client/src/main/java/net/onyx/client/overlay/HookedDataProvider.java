package net.onyx.client.overlay;

import net.onyx.client.hud.ClientDataProvider;
import net.onyx.client.hud.NullDataProvider;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Live {@link ClientDataProvider} for overlay mode: wraps
 * {@link NullDataProvider} (everything stays honestly "—") and adds ONLY
 * the values the global hooks can provide truthfully:
 *
 * <ul>
 *   <li><b>CPS</b> - real left/right clicks from the WH_MOUSE_LL hook,</li>
 *   <li><b>keystrokes</b> - real key state from the WH_KEYBOARD_LL hook,</li>
 *   <li><b>session</b> - the tracked game window's presence defines an
 *       active session,</li>
 *   <li><b>server address</b> - parsed from the last lines of the
 *       instance's {@code logs/onyx-game.log} (property
 *       {@code onyx.instanceLogsDir}; absent/null keeps the dash).</li>
 * </ul>
 *
 * <p>Never invented: FPS, ping, coordinates, armor, effects, hotbar, GPU,
 * players online, MOTD - those still come from the (null) delegate until a
 * real game-adapter provider exists.</p>
 */
public final class HookedDataProvider implements ClientDataProvider {

    /** Hold window for keys, identical to {@code KeystrokeTracker}. */
    public static final long KEY_HOLD_MILLIS = 150L;
    /** CPS sliding window. */
    public static final long CPS_WINDOW_MILLIS = 1000L;
    /** How much of a large log tail to read. */
    private static final int LOG_TAIL_BYTES = 128 * 1024;

    /** Last "Connecting to &lt;host&gt;" occurrence in the game log. */
    private static final Pattern CONNECT_PATTERN =
            Pattern.compile("(?i)connecting to\\s+([A-Za-z0-9.\\-_\\[\\]]+(?::\\d{1,5})?)");

    private final ClientDataProvider delegate;
    private final Path instanceLogsDir;

    private final ConcurrentLinkedDeque<Long> leftClicks = new ConcurrentLinkedDeque<>();
    private final ConcurrentLinkedDeque<Long> rightClicks = new ConcurrentLinkedDeque<>();
    private final Map<Integer, Long> heldKeys = new ConcurrentHashMap<>();

    private volatile boolean sessionActive;
    private volatile long sessionStartMillis;

    public HookedDataProvider() {
        this(NullDataProvider.INSTANCE, null);
    }

    /**
     * @param delegate the wrapped provider (defaults to
     *                 {@link NullDataProvider#INSTANCE} - unknown values stay "—")
     * @param instanceLogsDir value of {@code onyx.instanceLogsDir} (may be null)
     */
    public HookedDataProvider(ClientDataProvider delegate, Path instanceLogsDir) {
        this.delegate = delegate == null ? NullDataProvider.INSTANCE : delegate;
        this.instanceLogsDir = instanceLogsDir;
    }

    // ------------------------------------------------------------ hook feeds

    /** Records one real mouse button press (GLFW code; left/right counted). */
    public void recordClick(int glfwButton, long nowMillis) {
        if (glfwButton == 0) {
            leftClicks.addLast(nowMillis);
        } else if (glfwButton == 1) {
            rightClicks.addLast(nowMillis);
        }
    }

    /** Left-button clicks within the last second. */
    public int leftCps(long nowMillis) {
        return count(leftClicks, nowMillis);
    }

    /** Right-button clicks within the last second. */
    public int rightCps(long nowMillis) {
        return count(rightClicks, nowMillis);
    }

    /** Records a real key press (GLFW code) with the documented hold window. */
    public void recordKey(int glfwCode, long nowMillis) {
        heldKeys.put(glfwCode, nowMillis + KEY_HOLD_MILLIS);
    }

    /** Whether the key was pressed within the hold window. */
    public boolean isKeyDown(int glfwCode, long nowMillis) {
        Long until = heldKeys.get(glfwCode);
        if (until == null) {
            return false;
        }
        if (nowMillis >= until) {
            heldKeys.remove(glfwCode);
            return false;
        }
        return true;
    }

    /** Marks the session active/inactive (used with the tracked game window). */
    public void setSessionActive(boolean active, long startMillis) {
        this.sessionActive = active;
        if (active) {
            this.sessionStartMillis = startMillis;
        }
    }

    public boolean sessionActive() {
        return sessionActive;
    }

    public long sessionStartMillis() {
        return sessionStartMillis;
    }

    // ------------------------------------------------------------ log source

    /**
     * Resolves {@code logs/onyx-game.log} under the configured instance
     * logs dir. Accepts either the instance root (adds {@code logs}) or
     * the logs dir itself.
     */
    public Path gameLogFile() {
        if (instanceLogsDir == null || instanceLogsDir.toString().trim().isEmpty()) {
            return null;
        }
        String name = instanceLogsDir.getFileName() == null
                ? "" : instanceLogsDir.getFileName().toString();
        Path base = "logs".equalsIgnoreCase(name) ? instanceLogsDir : instanceLogsDir.resolve("logs");
        return base.resolve("onyx-game.log");
    }

    /** Server address parsed from the last log lines, or null (never invented). */
    public String serverAddressFromLog() {
        Path file = gameLogFile();
        if (file == null || !Files.isRegularFile(file)) {
            return null;
        }
        try {
            String tail = readTail(file);
            if (tail == null || tail.trim().isEmpty()) {
                return null;
            }
            String[] lines = tail.split("\r?\n");
            for (int i = lines.length - 1; i >= 0; i--) {
                Matcher matcher = CONNECT_PATTERN.matcher(lines[i]);
                if (matcher.find()) {
                    return matcher.group(1);
                }
            }
        } catch (IOException | RuntimeException e) {
            return null; // unreadable log -> honest dash
        }
        return null;
    }

    /** Reads the last {@link #LOG_TAIL_BYTES} bytes of a file as text. */
    private static String readTail(Path file) throws IOException {
        long size = Files.size(file);
        if (size <= LOG_TAIL_BYTES) {
            // Java 11 Files.readString replaced with Java 8 byte read
            return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        }
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r")) {
            raf.seek(size - LOG_TAIL_BYTES);
            byte[] buffer = new byte[LOG_TAIL_BYTES];
            int read = raf.read(buffer);
            // drop the first (probably cut) line
            String raw = new String(buffer, 0, Math.max(0, read), StandardCharsets.UTF_8);
            int firstNewline = raw.indexOf('\n');
            return firstNewline >= 0 ? raw.substring(firstNewline + 1) : raw;
        }
    }

    // -------------------------------------------------- ClientDataProvider

    // everything not hook-sourced comes honestly from the (null) delegate

    @Override
    public Integer fps() {
        return delegate.fps();
    }

    @Override
    public Integer pingMs() {
        return delegate.pingMs();
    }

    @Override
    public Integer posX() {
        return delegate.posX();
    }

    @Override
    public Integer posY() {
        return delegate.posY();
    }

    @Override
    public Integer posZ() {
        return delegate.posZ();
    }

    @Override
    public Double yaw() {
        return delegate.yaw();
    }

    @Override
    public Double pitch() {
        return delegate.pitch();
    }

    @Override
    public String facing() {
        return delegate.facing();
    }

    @Override
    public Boolean inGame() {
        return delegate.inGame();
    }

    @Override
    public String worldName() {
        return delegate.worldName();
    }

    @Override
    public String serverAddress() {
        // a real adapter-provided value wins; otherwise parse the game log
        String fromDelegate = delegate.serverAddress();
        return fromDelegate != null ? fromDelegate : serverAddressFromLog();
    }

    @Override
    public String serverMotd() {
        return delegate.serverMotd(); // not present in game logs -> stays null ("—")
    }

    @Override
    public Integer playersOnline() {
        return delegate.playersOnline();
    }

    @Override
    public Integer playersMax() {
        return delegate.playersMax();
    }

    @Override
    public Double cpuLoadPercent() {
        return delegate.cpuLoadPercent();
    }

    @Override
    public Long memoryUsedBytes() {
        return delegate.memoryUsedBytes();
    }

    @Override
    public Long memoryMaxBytes() {
        return delegate.memoryMaxBytes();
    }

    @Override
    public String gpuName() {
        return delegate.gpuName();
    }

    @Override
    public List<ArmorPiece> armor() {
        return delegate.armor();
    }

    @Override
    public List<PotionEffect> effects() {
        return delegate.effects();
    }

    @Override
    public List<String> hotbarItems() {
        return delegate.hotbarItems();
    }

    // ------------------------------------------------------------- internals

    private static int count(ConcurrentLinkedDeque<Long> presses, long nowMillis) {
        prune(presses, nowMillis);
        return presses.size();
    }

    private static void prune(ConcurrentLinkedDeque<Long> presses, long nowMillis) {
        Iterator<Long> iterator = presses.iterator();
        while (iterator.hasNext()) {
            Long at = iterator.next();
            if (at != null && nowMillis - at >= CPS_WINDOW_MILLIS) {
                iterator.remove();
            } else {
                break;
            }
        }
    }
}
