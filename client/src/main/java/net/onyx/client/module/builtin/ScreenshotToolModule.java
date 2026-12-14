package net.onyx.client.module.builtin;

import net.onyx.client.capture.ScreenshotManager;
import net.onyx.client.module.Module;
import net.onyx.client.module.ModuleCategory;
import net.onyx.client.module.setting.BoolSetting;
import net.onyx.client.notify.NotificationManager;
import net.onyx.client.notify.NotificationManager.Priority;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Screenshot utility module: triggers {@link ScreenshotManager#capture()}.
 * Without the game-adapter capture sink the manager honestly reports that
 * capture is pending (no fake file is written); the module shows that as a
 * notification.
 */
public final class ScreenshotToolModule extends Module {

    private ScreenshotManager screenshots;
    private NotificationManager notifications;

    public ScreenshotToolModule() {
        super("screenshot_tool", "Screenshot Tool",
                "Saves a screenshot into the instance folder (dated filename).",
                ModuleCategory.UTILITY,
                Arrays.asList(new BoolSetting("notify_on_capture", "Notify on capture", true)));
    }

    /** Wires the managers (called by the runtime at startup). */
    public void bind(ScreenshotManager screenshots, NotificationManager notifications) {
        this.screenshots = screenshots;
        this.notifications = notifications;
    }

    /** Performs a capture attempt and reports the honest result. */
    public void capture() {
        if (screenshots == null) {
            return;
        }
        Optional<Path> result = screenshots.capture();
        if (notifications != null && ((BoolSetting) setting("notify_on_capture")).get()) {
            if (result.isPresent()) {
                notifications.push("Screenshot", "Saved: " + result.get().getFileName(),
                        Priority.NORMAL, 4000);
            } else {
                notifications.push("Screenshot", "Capture pending - game adapter not bound",
                        Priority.NORMAL, 4000);
            }
        }
    }
}
