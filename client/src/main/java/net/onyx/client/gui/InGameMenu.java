package net.onyx.client.gui;

import net.onyx.client.input.MouseInput;
import net.onyx.client.render.FontSpec;
import net.onyx.client.render.RenderContext;
import net.onyx.client.theme.ClientTheme;
import net.onyx.client.util.Colors;
import net.onyx.loader.api.OnyxLogger;

import java.awt.Desktop;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * In-game ONYX menu rendered over the Minecraft window.
 *
 * <p>The menu is deliberately built from the same primitives as the HUD
 * ({@link RenderContext}) and uses Minecraft-style bevelled buttons. It has
 * two real destinations:</p>
 * <ul>
 *   <li><b>Mod Menu</b> - lists the jars in the instance {@code mods} folder
 *       and enables/disables them by renaming {@code .jar} to
 *       {@code .jar.disabled} (the same convention the launcher uses),</li>
 *   <li><b>Shaders</b> - lists the instance {@code shaderpacks} folder and
 *       writes the active pack to Iris ({@code config/iris.properties}) or
 *       OptiFine ({@code optionsshaders.txt}) when one of them is installed.
 *       When neither engine is present the menu says so explicitly instead
 *       of pretending to render shaders.</li>
 * </ul>
 *
 * <p>Geometry is computed once per frame by {@link #layout(float, float)}
 * and shared by rendering and hit-testing, exactly like the Click GUI.</p>
 */
public final class InGameMenu {

    public static final int DEFAULT_OPEN_KEY = 344; // GLFW right shift

    private static final OnyxLogger LOG = OnyxLogger.get("onyx-menu");

    private static final float PANEL_W = 420.0f;
    private static final float PANEL_H = 320.0f;
    private static final float MAIN_PANEL_H = 272.0f;
    private static final float ROW_H = 22.0f;
    private static final float LIST_BOTTOM = 62.0f;
    private static final int MAX_ROWS = 9;

    private enum View {
        MAIN, MODS, SHADERS
    }

    private static final class ModEntry {
        final Path path;
        final String name;
        final boolean enabled;

        ModEntry(Path path, String name, boolean enabled) {
            this.path = path;
            this.name = name;
            this.enabled = enabled;
        }
    }

    private static final class ShaderEntry {
        final Path path;
        final String name;
        final boolean active;

        ShaderEntry(Path path, String name, boolean active) {
            this.path = path;
            this.name = name;
            this.active = active;
        }
    }

    private static final class Button {
        final String id;
        final String label;
        final float x;
        final float y;
        final float w;
        final float h;
        final boolean enabled;
        final boolean selected;

        Button(String id, String label, float x, float y, float w, float h,
               boolean enabled, boolean selected) {
            this.id = id;
            this.label = label;
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.enabled = enabled;
            this.selected = selected;
        }

        boolean contains(float px, float py) {
            return px >= x && px <= x + w && py >= y && py <= y + h;
        }
    }

    private static final class Row {
        final String id;
        final String title;
        final String status;
        final boolean on;
        final float x;
        final float y;
        final float w;
        final float h;

        Row(String id, String title, String status, boolean on,
            float x, float y, float w, float h) {
            this.id = id;
            this.title = title;
            this.status = status;
            this.on = on;
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
        }

        boolean contains(float px, float py) {
            return px >= x && px <= x + w && py >= y && py <= y + h;
        }
    }

    private static final class Layout {
        float panelX;
        float panelY;
        float panelW;
        float panelH;
        float listX;
        float listY;
        float listW;
        float listH;
        boolean hasList;
        final List<Button> buttons = new ArrayList<>();
        final List<Row> rows = new ArrayList<>();
        String footer = "";
    }

    private final net.onyx.client.runtime.ClientRuntime runtime;
    private boolean open;
    private View view = View.MAIN;
    private String status = "";
    private int modScroll;
    private int shaderScroll;
    private boolean leftWasDown;
    private float mouseX;
    private float mouseY;

    private final List<ModEntry> mods = new ArrayList<>();
    private final List<ShaderEntry> shaders = new ArrayList<>();
    private boolean modsScanned;
    private boolean shadersScanned;
    private String engine = "not found";
    private boolean irisPresent;
    private boolean optifinePresent;

    public InGameMenu(net.onyx.client.runtime.ClientRuntime runtime) {
        this.runtime = runtime;
    }

    // ------------------------------------------------------------- open state

    public boolean isOpen() {
        return open;
    }

    public void setOpen(boolean open) {
        boolean wasOpen = this.open;
        this.open = open;
        if (open && !wasOpen) {
            view = View.MAIN;
            status = "";
            refreshMods();
            refreshShaders();
        }
    }

    public void toggleOpen() {
        setOpen(!open);
    }

    public int defaultOpenKey() {
        return DEFAULT_OPEN_KEY;
    }

    /** The instance name passed by the launcher, used in the header/watermark. */
    public String instanceName() {
        String name = System.getProperty("onyx.instanceName");
        if (name == null || name.trim().isEmpty()) {
            name = System.getProperty("onyx.gameVersion");
        }
        return name == null || name.trim().isEmpty() ? "ONYX Native" : name.trim();
    }

    // ------------------------------------------------------------------ input

    /** Consumes menu-only keys. Returns true when the key was handled. */
    public boolean handleKeyPress(int keyCode) {
        if (!open) {
            return false;
        }
        if (keyCode == 259) { // GLFW ESC
            if (view != View.MAIN) {
                view = View.MAIN;
            } else {
                open = false;
            }
            return true;
        }
        if (view == View.MAIN && keyCode == 77) { // M
            view = View.MODS;
            refreshMods();
            return true;
        }
        if (view == View.MAIN && keyCode == 83) { // S
            view = View.SHADERS;
            refreshShaders();
            return true;
        }
        return false;
    }

    /** Per-frame mouse handling (edge-detected clicks + wheel scrolling). */
    public void handleMouse(MouseInput mouse, float screenW, float screenH) {
        if (mouse == null) {
            return;
        }
        mouseX = mouse.x();
        mouseY = mouse.y();
        boolean down = mouse.leftDown();
        boolean pressed = down && !leftWasDown;
        leftWasDown = down;
        if (!open) {
            return;
        }

        Layout layout = layout(screenW, screenH);
        float wheel = mouse.scrollDelta();
        if (wheel != 0.0f && layout.hasList
                && inRect(layout.listX, layout.listY, layout.listW, layout.listH, mouseX, mouseY)) {
            int step = wheel > 0.0f ? -1 : 1;
            if (view == View.MODS) {
                modScroll = clampScroll(modScroll + step, mods.size());
            } else if (view == View.SHADERS) {
                shaderScroll = clampScroll(shaderScroll + step, shaderCount());
            }
        }

        if (!pressed) {
            return;
        }
        for (Button button : layout.buttons) {
            if (button.enabled && button.contains(mouseX, mouseY)) {
                onClick(button.id);
                return;
            }
        }
        for (Row row : layout.rows) {
            if (row.contains(mouseX, mouseY)) {
                onClick(row.id);
                return;
            }
        }
    }

    private void onClick(String id) {
        if ("close".equals(id)) {
            open = false;
        } else if ("mods".equals(id)) {
            view = View.MODS;
            refreshMods();
        } else if ("shaders".equals(id)) {
            view = View.SHADERS;
            refreshShaders();
        } else if ("back".equals(id)) {
            view = View.MAIN;
        } else if ("refresh_mods".equals(id)) {
            refreshMods();
        } else if ("refresh_shaders".equals(id)) {
            refreshShaders();
        } else if ("open_mods".equals(id)) {
            openFolder(modsDir());
        } else if ("open_shaderpacks".equals(id)) {
            openFolder(shaderpacksDir());
        } else if ("get_iris".equals(id)) {
            openUrl("https://irisshaders.dev/");
        } else if (id.startsWith("mod:")) {
            toggleMod(parseIndex(id, "mod:"));
        } else if (id.startsWith("shader:")) {
            activateShader(parseIndex(id, "shader:"));
        }
    }

    private static int parseIndex(String id, String prefix) {
        try {
            return Integer.parseInt(id.substring(prefix.length()));
        } catch (RuntimeException e) {
            return -1;
        }
    }

    private static int clampScroll(int value, int total) {
        int max = Math.max(0, total - MAX_ROWS);
        return Math.max(0, Math.min(max, value));
    }

    // --------------------------------------------------------------- rendering

    /** Draws the menu (call only when {@link #isOpen()} is true). */
    public void render(RenderContext ctx, ClientTheme.Palette palette) {
        if (!open || ctx == null) {
            return;
        }
        Layout layout = layout(ctx.getScreenWidth(), ctx.getScreenHeight());

        // dim the world behind the menu
        ctx.fillRect(0, 0, ctx.getScreenWidth(), ctx.getScreenHeight(), 0x66000000);

        // panel + gold frame (the launcher's beige/gold identity)
        ctx.fillRect(layout.panelX, layout.panelY, layout.panelW, layout.panelH, 0xF218120B);
        ctx.outlineRect(layout.panelX, layout.panelY, layout.panelW, layout.panelH, 0xFFC9A227, 1.5f);
        ctx.outlineRect(layout.panelX + 2, layout.panelY + 2, layout.panelW - 4, layout.panelH - 4,
                0x55E8C979, 1.0f);

        // header
        float headerX = layout.panelX + 16;
        ctx.drawText(headerX, layout.panelY + 13, "ONYX", 0xFFE8C979, FontSpec.TITLE);
        ctx.drawText(headerX, layout.panelY + 36, instanceName(), 0xFFF7EEDA, FontSpec.BUTTON);
        ctx.drawText(layout.panelX + layout.panelW - 16
                        - ctx.textWidth("Right Shift / ESC", FontSpec.DEFAULT),
                layout.panelY + 40, "Right Shift / ESC", 0xFFBDae90, FontSpec.DEFAULT);

        if (view == View.MAIN) {
            for (Button button : layout.buttons) {
                drawMcButton(ctx, palette, button);
            }
            if (!layout.footer.isEmpty()) {
                ctx.drawText(headerX, layout.panelY + layout.panelH - 18,
                        layout.footer, 0xFFBDae90, FontSpec.DEFAULT);
            }
        } else {
            // back button on the header line
            for (Button button : layout.buttons) {
                if ("back".equals(button.id)) {
                    drawMcButton(ctx, palette, button);
                    break;
                }
            }
            if (view == View.SHADERS) {
                String engineLine = "Engine: " + engine;
                int engineColor = irisPresent || optifinePresent ? 0xFF9FE6A0 : 0xFFE8A0A0;
                ctx.drawText(headerX, layout.panelY + 36, engineLine, engineColor, FontSpec.DEFAULT);
            }

            ctx.fillRect(layout.listX - 2, layout.listY - 2, layout.listW + 4, layout.listH + 4,
                    0xFF120C06);
            ctx.outlineRect(layout.listX - 2, layout.listY - 2, layout.listW + 4, layout.listH + 4,
                    0x66C9A227, 1.0f);
            ctx.pushClip(layout.listX, layout.listY, layout.listW, layout.listH);
            for (Row row : layout.rows) {
                drawRow(ctx, palette, row);
            }
            ctx.popClip();
            drawScrollbar(ctx, layout, view == View.MODS ? mods.size() : shaderCount(),
                    view == View.MODS ? modScroll : shaderScroll);

            // footer buttons (refresh/open folder) + status line
            for (Button button : layout.buttons) {
                if (!"back".equals(button.id)) {
                    drawMcButton(ctx, palette, button);
                }
            }
            if (!status.isEmpty()) {
                ctx.drawText(headerX, layout.panelY + layout.panelH - 50,
                        trim(ctx, status, FontSpec.DEFAULT, layout.panelW - 32),
                        0xFFE8C979, FontSpec.DEFAULT);
            }
        }
    }

    /** Small, unobtrusive instance badge while the menu is closed. */
    public void renderWatermark(RenderContext ctx, ClientTheme.Palette palette) {
        if (open || ctx == null) {
            return;
        }
        String text = "ONYX \u00b7 " + instanceName();
        float width = ctx.textWidth(text, FontSpec.DEFAULT) + 12;
        ctx.fillRect(5, 5, width, 16, 0x99120C06);
        ctx.outlineRect(5, 5, width, 16, 0x66C9A227, 1.0f);
        ctx.drawText(9, 7, text, 0xFFE8C979, FontSpec.DEFAULT);
    }

    private void drawMcButton(RenderContext ctx, ClientTheme.Palette palette, Button button) {
        boolean hovered = button.enabled && button.contains(mouseX, mouseY);
        int baseTop = hovered ? 0xFF7F886E : 0xFF707070;
        int baseBottom = hovered ? 0xFF5F6850 : 0xFF525252;
        int highlight = hovered ? 0xFFC9A227 : 0xFFADADAD;
        int shadow = 0xFF2E2E2E;

        ctx.fillRect(button.x, button.y, button.w, button.h, baseTop);
        ctx.fillRect(button.x, button.y + button.h - 3, button.w, 3, baseBottom);
        ctx.fillRect(button.x, button.y, button.w, 2, highlight);
        ctx.fillRect(button.x, button.y, 2, button.h, highlight);
        ctx.fillRect(button.x, button.y + button.h - 2, button.w, 2, shadow);
        ctx.fillRect(button.x + button.w - 2, button.y, 2, button.h, shadow);
        ctx.outlineRect(button.x, button.y, button.w, button.h, 0xFF000000, 1.0f);
        ctx.outlineRect(button.x + 2, button.y + 2, button.w - 4, button.h - 4,
                hovered ? 0xFFE8C979 : 0x66FFFFFF, 1.0f);

        int textColor = !button.enabled ? 0xFF9A9A9A
                : button.selected ? 0xFFFFE9A8 : 0xFFFFFFFF;
        float textWidth = ctx.textWidth(button.label, FontSpec.BUTTON);
        float tx = button.x + (button.w - textWidth) / 2.0f;
        float ty = button.y + (button.h - 12.0f) / 2.0f;
        ctx.drawText(tx + 1, ty + 1, button.label, 0xFF333333, FontSpec.BUTTON);
        ctx.drawText(tx, ty, button.label, textColor, FontSpec.BUTTON);
    }

    private void drawRow(RenderContext ctx, ClientTheme.Palette palette, Row row) {
        boolean hovered = row.contains(mouseX, mouseY);
        int background = hovered ? 0xFF3B3220 : 0xCC211A11;
        ctx.fillRect(row.x, row.y, row.w, row.h - 1, background);
        ctx.fillRect(row.x, row.y, 3, row.h - 1, row.on ? 0xFFC9A227 : 0xFF5A4A33);
        ctx.drawText(row.x + 10, row.y + 4,
                trim(ctx, row.title, FontSpec.BUTTON, row.w - 100), 0xFFF7EEDA, FontSpec.BUTTON);
        int color = row.on ? 0xFF9FE6A0 : 0xFFE8A0A0;
        if ("ACTIVE".equals(row.status)) {
            color = 0xFFFFE9A8;
        }
        ctx.drawText(row.x + row.w - ctx.textWidth(row.status, FontSpec.BUTTON) - 10,
                row.y + 4, row.status, color, FontSpec.BUTTON);
    }

    private void drawScrollbar(RenderContext ctx, Layout layout, int total, int scroll) {
        if (total <= MAX_ROWS) {
            return;
        }
        float trackX = layout.listX + layout.listW - 4;
        float trackY = layout.listY;
        float trackH = layout.listH;
        ctx.fillRect(trackX, trackY, 3, trackH, 0x66000000);
        float thumbH = Math.max(18.0f, trackH * (MAX_ROWS / (float) total));
        float maxScroll = Math.max(1, total - MAX_ROWS);
        float thumbY = trackY + (trackH - thumbH) * (scroll / maxScroll);
        ctx.fillRect(trackX, thumbY, 3, thumbH, 0xFFC9A227);
    }

    // ----------------------------------------------------------------- layout

    private Layout layout(float screenW, float screenH) {
        Layout layout = new Layout();
        layout.panelW = Math.min(PANEL_W, Math.max(300.0f, screenW - 40.0f));
        layout.panelH = Math.min(view == View.MAIN ? MAIN_PANEL_H : PANEL_H,
                Math.max(240.0f, screenH - 40.0f));
        layout.panelX = (screenW - layout.panelW) / 2.0f;
        layout.panelY = (screenH - layout.panelH) / 2.0f;

        if (view == View.MAIN) {
            float buttonW = Math.min(260.0f, layout.panelW - 80.0f);
            float buttonH = 30.0f;
            float x = layout.panelX + (layout.panelW - buttonW) / 2.0f;
            float y = layout.panelY + 84.0f;
            layout.buttons.add(new Button("mods", "Mod Menu", x, y, buttonW, buttonH, true, false));
            layout.buttons.add(new Button("shaders", "Shaders", x, y + buttonH + 10, buttonW, buttonH,
                    true, false));
            layout.buttons.add(new Button("close", "Close", x, y + (buttonH + 10) * 2, buttonW, buttonH,
                    true, false));
            layout.footer = "M = Mods  \u00b7  S = Shaders  \u00b7  ESC = Close";
            return layout;
        }

        // list views
        float headerY = layout.panelY + 10;
        float backW = 74.0f;
        layout.buttons.add(new Button("back", "Back", layout.panelX + layout.panelW - backW - 14,
                headerY, backW, 22, true, false));

        layout.listX = layout.panelX + 14;
        layout.listY = layout.panelY + (view == View.SHADERS ? 56 : 48);
        layout.listW = layout.panelW - 28;
        layout.listH = layout.panelH - (layout.listY - layout.panelY) - LIST_BOTTOM;
        layout.hasList = true;

        if (view == View.MODS) {
            int start = Math.min(modScroll, Math.max(0, mods.size() - MAX_ROWS));
            int end = Math.min(mods.size(), start + MAX_ROWS);
            for (int i = start; i < end; i++) {
                ModEntry entry = mods.get(i);
                float rowY = layout.listY + (i - start) * ROW_H;
                layout.rows.add(new Row("mod:" + i, entry.name,
                        entry.enabled ? "ON" : "OFF", entry.enabled,
                        layout.listX, rowY, layout.listW, ROW_H));
            }
            float buttonY = layout.panelY + layout.panelH - 36;
            layout.buttons.add(new Button("refresh_mods", "Refresh", layout.panelX + 14, buttonY,
                    96, 24, true, false));
            layout.buttons.add(new Button("open_mods", "Open Folder", layout.panelX + 118, buttonY,
                    120, 24, true, false));
        } else {
            int total = shaderCount();
            int start = Math.min(shaderScroll, Math.max(0, total - MAX_ROWS));
            int end = Math.min(total, start + MAX_ROWS);
            for (int i = start; i < end; i++) {
                String name;
                boolean active;
                boolean off = i == 0;
                if (off) {
                    name = "OFF (no shaders)";
                    active = activeShader().isEmpty() || "OFF".equalsIgnoreCase(activeShader());
                } else {
                    ShaderEntry entry = shaders.get(i - 1);
                    name = entry.name;
                    active = entry.active;
                }
                float rowY = layout.listY + (i - start) * ROW_H;
                layout.rows.add(new Row("shader:" + i, name,
                        active ? "ACTIVE" : "USE", active,
                        layout.listX, rowY, layout.listW, ROW_H));
            }
            float buttonY = layout.panelY + layout.panelH - 36;
            layout.buttons.add(new Button("refresh_shaders", "Refresh", layout.panelX + 14, buttonY,
                    90, 24, true, false));
            layout.buttons.add(new Button("open_shaderpacks", "Open Folder",
                    layout.panelX + 112, buttonY, 118, 24, true, false));
            layout.buttons.add(new Button("get_iris", "Get Iris", layout.panelX + 238, buttonY,
                    84, 24, true, false));
        }
        return layout;
    }

    // ------------------------------------------------------------------ mods

    private void refreshMods() {
        mods.clear();
        modsScanned = true;
        Path dir = modsDir();
        if (!Files.isDirectory(dir)) {
            status = "mods folder not found: " + dir;
            return;
        }
        List<Path> files = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path path : stream) {
                if (!Files.isRegularFile(path)) {
                    continue;
                }
                String name = path.getFileName().toString();
                if (name.equalsIgnoreCase("onyx-client.jar")
                        || name.startsWith(".")
                        || (!name.endsWith(".jar") && !name.endsWith(".jar.disabled"))) {
                    continue;
                }
                files.add(path);
            }
        } catch (IOException e) {
            LOG.error("could not read mods folder " + dir, e);
            status = "could not read mods folder";
            return;
        }
        Collections.sort(files, new Comparator<Path>() {
            @Override
            public int compare(Path a, Path b) {
                return a.getFileName().toString().compareToIgnoreCase(b.getFileName().toString());
            }
        });
        for (Path path : files) {
            String name = path.getFileName().toString();
            boolean enabled = !name.endsWith(".disabled");
            String display = enabled ? stripSuffix(name, ".jar") : stripSuffix(name, ".jar.disabled");
            mods.add(new ModEntry(path, display, enabled));
        }
        modScroll = clampScroll(modScroll, mods.size());
        status = mods.isEmpty() ? "No mods installed in this instance." : "";
    }

    private void toggleMod(int index) {
        if (index < 0 || index >= mods.size()) {
            return;
        }
        ModEntry entry = mods.get(index);
        String fileName = entry.path.getFileName().toString();
        Path target;
        if (entry.enabled) {
            target = entry.path.resolveSibling(fileName + ".disabled");
        } else {
            target = entry.path.resolveSibling(stripSuffix(fileName, ".disabled"));
        }
        if (Files.exists(target)) {
            status = "Already exists: " + target.getFileName();
            return;
        }
        try {
            Files.move(entry.path, target, StandardCopyOption.REPLACE_EXISTING);
            boolean wasEnabled = entry.enabled;
            refreshMods();
            status = wasEnabled
                    ? "Disabled " + entry.name + " - restart the game to unload it."
                    : "Enabled " + entry.name + " - restart the game to load it.";
        } catch (IOException e) {
            LOG.error("could not toggle mod " + entry.path, e);
            status = "Could not toggle " + entry.name;
        }
    }

    private static String stripSuffix(String value, String suffix) {
        return value.endsWith(suffix)
                ? value.substring(0, value.length() - suffix.length())
                : value;
    }

    private Path modsDir() {
        String property = System.getProperty("onyx.modsDir");
        if (property != null && !property.trim().isEmpty()) {
            return Paths.get(property);
        }
        return Paths.get(System.getProperty("user.dir", ".")).resolve("mods");
    }

    // --------------------------------------------------------------- shaders

    private void refreshShaders() {
        shaders.clear();
        shadersScanned = true;
        detectEngine();
        Path dir = shaderpacksDir();
        if (!Files.isDirectory(dir)) {
            status = "shaderpacks folder not found: " + dir;
            return;
        }
        String active = activeShader();
        List<Path> entries = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path path : stream) {
                String name = path.getFileName().toString();
                if (name.startsWith(".")) {
                    continue;
                }
                if (Files.isDirectory(path) || name.toLowerCase(Locale.ROOT).endsWith(".zip")) {
                    entries.add(path);
                }
            }
        } catch (IOException e) {
            LOG.error("could not read shaderpacks folder " + dir, e);
            status = "could not read shaderpacks folder";
            return;
        }
        Collections.sort(entries, new Comparator<Path>() {
            @Override
            public int compare(Path a, Path b) {
                return a.getFileName().toString().compareToIgnoreCase(b.getFileName().toString());
            }
        });
        for (Path path : entries) {
            String name = path.getFileName().toString();
            shaders.add(new ShaderEntry(path, name, name.equalsIgnoreCase(active)));
        }
        shaderScroll = clampScroll(shaderScroll, shaderCount());
        status = shaders.isEmpty() ? "No shader packs installed." : "";
    }

    private int shaderCount() {
        return shaders.size() + 1; // + OFF
    }

    private void activateShader(int index) {
        if (index == 0) {
            applyShader("OFF");
            return;
        }
        int real = index - 1;
        if (real < 0 || real >= shaders.size()) {
            return;
        }
        applyShader(shaders.get(real).name);
    }

    private void applyShader(String name) {
        if (irisPresent) {
            try {
                writeProperty(configDir().resolve("iris.properties"), "shaderPack", name);
                refreshShaders();
                status = "Iris: " + name + " selected. Reload the world to apply.";
                return;
            } catch (IOException e) {
                LOG.error("could not write Iris shader config", e);
                status = "Could not write Iris config.";
                return;
            }
        }
        if (optifinePresent) {
            try {
                writeProperty(gameDir().resolve("optionsshaders.txt"), "shaderPack", name);
                refreshShaders();
                status = "OptiFine: " + name + " selected. Reload the world to apply.";
                return;
            } catch (IOException e) {
                LOG.error("could not write OptiFine shader config", e);
                status = "Could not write OptiFine config.";
                return;
            }
        }
        status = "Shaders need Iris (Fabric) or OptiFine. ONYX Native cannot load Iris.";
    }

    private void detectEngine() {
        irisPresent = Files.exists(configDir().resolve("iris.properties"));
        optifinePresent = Files.exists(gameDir().resolve("optionsshaders.txt"));
        Path dir = modsDir();
        if (Files.isDirectory(dir)) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
                for (Path path : stream) {
                    String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (name.endsWith(".jar.disabled")) {
                        continue;
                    }
                    if (name.contains("iris") && name.endsWith(".jar")) {
                        irisPresent = true;
                    }
                    if (name.contains("optifine") && name.endsWith(".jar")) {
                        optifinePresent = true;
                    }
                }
            } catch (IOException e) {
                LOG.warn("could not inspect mods folder for shader engines: " + e.getMessage());
            }
        }
        if (irisPresent) {
            engine = "Iris";
        } else if (optifinePresent) {
            engine = "OptiFine";
        } else {
            engine = "not found - install Iris on Fabric";
        }
    }

    private String activeShader() {
        String value = readProperty(configDir().resolve("iris.properties"), "shaderPack");
        if (value == null) {
            value = readProperty(gameDir().resolve("optionsshaders.txt"), "shaderPack");
        }
        return value == null ? "" : value.trim();
    }

    private static String readProperty(Path file, String key) {
        if (!Files.isRegularFile(file)) {
            return null;
        }
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String trimmed = line.trim();
                if (trimmed.startsWith(key + "=")) {
                    return trimmed.substring(key.length() + 1);
                }
                if (trimmed.startsWith(key + ":")) {
                    return trimmed.substring(key.length() + 1).trim();
                }
            }
        } catch (IOException e) {
            LOG.warn("could not read " + file + ": " + e.getMessage());
        }
        return null;
    }

    private static void writeProperty(Path file, String key, String value) throws IOException {
        List<String> lines = new ArrayList<>();
        boolean replaced = false;
        if (Files.isRegularFile(file)) {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                String trimmed = line.trim();
                if (trimmed.startsWith(key + "=") || trimmed.startsWith(key + ":")) {
                    lines.add(key + "=" + value);
                    replaced = true;
                } else {
                    lines.add(line);
                }
            }
        }
        if (!replaced) {
            lines.add(key + "=" + value);
        }
        if (file.getParent() != null) {
            Files.createDirectories(file.getParent());
        }
        Files.write(file, lines, StandardCharsets.UTF_8);
    }

    private Path shaderpacksDir() {
        return gameDir().resolve("shaderpacks");
    }

    private Path configDir() {
        String property = System.getProperty("onyx.configDir");
        if (property != null && !property.trim().isEmpty()) {
            return Paths.get(property);
        }
        return gameDir().resolve("config");
    }

    private Path gameDir() {
        String property = System.getProperty("onyx.gameDir");
        if (property != null && !property.trim().isEmpty()) {
            return Paths.get(property);
        }
        return Paths.get(System.getProperty("user.dir", "."));
    }

    private void openFolder(Path dir) {
        try {
            Files.createDirectories(dir);
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(dir.toFile());
                status = "Opened " + dir;
            } else {
                status = "Desktop integration unavailable: " + dir;
            }
        } catch (IOException | UnsupportedOperationException e) {
            LOG.error("could not open folder " + dir, e);
            status = "Could not open " + dir;
        }
    }

    private void openUrl(String url) {
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().browse(URI.create(url));
                status = "Opened " + url;
            } else {
                status = "Desktop integration unavailable.";
            }
        } catch (IOException | RuntimeException e) {
            LOG.error("could not open " + url, e);
            status = "Could not open the browser.";
        }
    }

    // ----------------------------------------------------------------- helpers

    private static boolean inRect(float x, float y, float w, float h, float px, float py) {
        return px >= x && px <= x + w && py >= y && py <= y + h;
    }

    private static String trim(RenderContext ctx, String text, FontSpec font, float maxWidth) {
        if (text == null) {
            return "";
        }
        if (ctx.textWidth(text, font) <= maxWidth) {
            return text;
        }
        String ellipsis = "\u2026";
        String result = text;
        while (result.length() > 1
                && ctx.textWidth(result + ellipsis, font) > maxWidth) {
            result = result.substring(0, result.length() - 1);
        }
        return result + ellipsis;
    }
}
