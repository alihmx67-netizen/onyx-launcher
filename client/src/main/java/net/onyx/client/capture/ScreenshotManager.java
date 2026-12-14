package net.onyx.client.capture;

import net.onyx.loader.api.OnyxLogger;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Screenshot management: path creation inside the game instance folder and
 * the capture contract.
 *
 * <p><b>Honest status:</b> actually capturing the framebuffer requires the
 * game-adapter layer. Until a {@link CaptureSink} is bound,
 * {@link #capture()} returns an empty {@link Optional} and logs a clear
 * note - no fake PNG is ever written.</p>
 */
public final class ScreenshotManager {

    private static final OnyxLogger LOG = OnyxLogger.get("onyx-client-screenshots");
    private static final DateTimeFormatter FILE_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss-SSS");

    /**
     * Contract implemented by the game-adapter layer to capture the real
     * framebuffer into the given target file.
     */
    public interface CaptureSink {
        boolean captureToFile(Path target);
    }

    private final Path instanceDir;
    private volatile CaptureSink sink;
    private final AtomicInteger collisionSuffix = new AtomicInteger(0);

    public ScreenshotManager(Path instanceDir) {
        this.instanceDir = instanceDir == null ? java.nio.file.Paths.get(".") : instanceDir;
    }

    /** Installs the real capture implementation (game-adapter layer). */
    public void setCaptureSink(CaptureSink captureSink) {
        this.sink = captureSink;
    }

    public boolean hasCaptureSink() {
        return sink != null;
    }

    /** The folder screenshots are saved into (inside the instance directory). */
    public Path screenshotsDir() {
        return instanceDir.resolve("screenshots");
    }

    /**
     * Builds a unique, dated target path:
     * {@code screenshots/screenshot_2026-12-10_22-57-39-890.png}
     * (with {@code _1}, {@code _2}... appended on name collisions).
     */
    public Path nextScreenshotPath(LocalDateTime now) {
        String base = "screenshot_" + FILE_FORMAT.format(now);
        Path dir = screenshotsDir();
        Path candidate = dir.resolve(base + ".png");
        int suffix = 0;
        while (Files.exists(candidate)) {
            suffix++;
            candidate = dir.resolve(base + "_" + suffix + ".png");
        }
        return candidate;
    }

    /** Last path produced by {@link #capture()} (null until then). */
    private volatile Path lastPath;

    public Path lastScreenshotPath() {
        return lastPath;
    }

    /**
     * Captures a screenshot. Returns the written file, or an empty
     * Optional when no capture sink is bound (adapter pending) or the
     * capture failed - the reason is logged either way.
     */
    public Optional<Path> capture() {
        CaptureSink current = sink;
        if (current == null) {
            LOG.warn("screenshot requested but no capture sink is bound - "
                    + "real framebuffer capture requires the game-adapter layer (documented later phase)");
            return Optional.empty();
        }
        try {
            Path target = nextScreenshotPath(LocalDateTime.now());
            Files.createDirectories(target.getParent());
            if (current.captureToFile(target)) {
                lastPath = target;
                return Optional.of(target);
            }
            LOG.warn("capture sink reported failure for " + target);
            return Optional.empty();
        } catch (Exception e) {
            LOG.error("screenshot capture failed", e);
            return Optional.empty();
        }
    }
}
