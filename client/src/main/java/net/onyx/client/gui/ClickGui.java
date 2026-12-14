package net.onyx.client.gui;

import net.onyx.client.module.Module;
import net.onyx.client.module.ModuleCategory;
import net.onyx.client.module.setting.BoolSetting;
import net.onyx.client.module.setting.ColorSetting;
import net.onyx.client.module.setting.ModeSetting;
import net.onyx.client.module.setting.SliderSetting;
import net.onyx.client.module.setting.Setting;
import net.onyx.client.render.FontSpec;
import net.onyx.client.render.RenderContext;
import net.onyx.client.theme.ClientTheme;
import net.onyx.client.util.Colors;

import java.util.ArrayList;
import java.util.List;

/**
 * Click GUI of the ONYX client.
 *
 * <p>Panels per category (Render, HUD, Performance, Utility, Client), a live
 * search field that filters modules by name/id, per-module settings panels
 * (bools, sliders, colors, modes) and keybind capture. All interaction goes
 * through the abstract {@link net.onyx.client.input.MouseInput}, so the GUI
 * is fully drivable by tests/automation and later by the real mouse through
 * the game adapter.</p>
 *
 * <p>Honest note: the GUI draws through the abstract
 * {@link RenderContext}; on screen rendering requires the bound
 * VanillaRenderAdapter (documented later phase). State changes (toggle,
 * setting edits, keybinds) are fully functional at the API level now.</p>
 */
public final class ClickGui {

    public static final int DEFAULT_OPEN_KEY = 344; // GLFW right shift

    private static final float PANEL_WIDTH = 150.0f;
    private static final float PANEL_HEADER = 16.0f;
    private static final float ROW_HEIGHT = 16.0f;
    private static final float PANEL_GAP = 6.0f;
    private static final float SETTINGS_WIDTH = 170.0f;

    private static final int[] SWATCH_COLORS = {
            0xFFA855F7, 0xFF3B82F6, 0xFF00E5FF, 0xFF39FF14, 0xFFFFD700, 0xFFFF4477, 0xFFFFFFFF, 0xFF000000
    };

    /** Resolved layout for one frame: all interaction rects. */
    static final class Layout {
        final float screenW;
        final float screenH;
        final float[] searchRect = new float[4];
        final List<PanelLayout> panels = new ArrayList<>();
        PanelLayout settingsPanel; // when a module's settings are open
        List<SettingsRow> settingsRows; // rows of the open settings panel
        SettingsRow keybindRow; // capture row inside the settings panel
        float[] footerRect = new float[4];

        Layout(float screenW, float screenH) {
            this.screenW = screenW;
            this.screenH = screenH;
        }
    }

    static final class PanelLayout {
        final ModuleCategory category;
        final float x;
        final float y;
        final float width;
        final float height;
        final List<Row> rows = new ArrayList<>();

        PanelLayout(ModuleCategory category, float x, float y, float width, float height) {
            this.category = category;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }
    }

    static final class Row {
        final Module module;
        final float x;
        final float y;
        final float width;
        final float height;

        Row(Module module, float x, float y, float width, float height) {
            this.module = module;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }

        boolean in(float mx, float my) {
            return mx >= x && mx <= x + width && my >= y && my <= y + height;
        }
    }

    /** A settings row (setting + interaction rect). */
    static final class SettingsRow {
        final Setting setting;
        final float x;
        final float y;
        final float width;
        final float height;
        final float trackX; // for sliders: track start
        final float trackWidth;
        final boolean isKeybindRow;

        SettingsRow(Setting setting, float x, float y, float width, float height,
                    float trackX, float trackWidth, boolean isKeybindRow) {
            this.setting = setting;
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.trackX = trackX;
            this.trackWidth = trackWidth;
            this.isKeybindRow = isKeybindRow;
        }
    }

    private final net.onyx.client.runtime.ClientRuntime runtime;

    private boolean open;
    private String search = "";
    private Module settingsModule; // module whose settings panel is open
    private boolean searchFocused;
    private boolean keybindCapture; // next key press binds the settings module
    private SliderSetting draggingSlider;
    private boolean leftWasDown;

    public ClickGui(net.onyx.client.runtime.ClientRuntime runtime) {
        this.runtime = runtime;
    }

    // -------------------------------------------------------------- open state

    public boolean isOpen() {
        return open;
    }

    public void setOpen(boolean open) {
        this.open = open;
    }

    public void toggleOpen() {
        this.open = !this.open;
    }

    public int defaultOpenKey() {
        return DEFAULT_OPEN_KEY;
    }

    // ----------------------------------------------------------------- search

    /** Sets the live search filter (matches module name or id, case-insensitive). */
    public void setSearch(String search) {
        this.search = search == null ? "" : search;
    }

    public String search() {
        return search;
    }

    public boolean isSearchFocused() {
        return searchFocused;
    }

    public Module settingsModule() {
        return settingsModule;
    }

    public boolean isKeybindCapture() {
        return keybindCapture;
    }

    /**
     * Consumes a key press while the GUI handles keybind capture.
     *
     * @return true when the GUI used the key (capture mode bound it)
     */
    public boolean handleKeyPress(int keyCode) {
        if (!open) {
            return false;
        }
        if (keybindCapture && settingsModule != null) {
            if (keyCode == 259) { // GLFW ESC releases capture without binding
                keybindCapture = false;
            } else {
                runtime.keybinds().bind(keyCode, settingsModule.id());
                settingsModule.setKeybind(keyCode);
                keybindCapture = false;
            }
            return true;
        }
        if (keyCode == 257 && searchFocused) { // GLFW ENTER leaves the search field
            searchFocused = false;
            return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- layout

    /** Computes the full layout for the given screen size (single source of truth). */
    public Layout layout(float screenW, float screenH) {
        Layout layout = new Layout(screenW, screenH);
        layout.searchRect[0] = 6;
        layout.searchRect[1] = 4;
        layout.searchRect[2] = 260;
        layout.searchRect[3] = 16;

        float x = 6;
        float y = layout.searchRect[1] + layout.searchRect[3] + 4;
        String filter = search.toLowerCase();

        for (ModuleCategory category : ModuleCategory.values()) {
            List<Module> modules = runtime.modules().byCategory(category);
            List<Module> visible = new ArrayList<>();
            for (Module module : modules) {
                if (filter.isEmpty()
                        || module.name().toLowerCase().contains(filter)
                        || module.id().contains(filter)) {
                    visible.add(module);
                }
            }
            if (visible.isEmpty()) {
                continue;
            }
            float height = PANEL_HEADER + visible.size() * ROW_HEIGHT;
            PanelLayout panel = new PanelLayout(category, x, y, PANEL_WIDTH, height);
            float rowY = y + PANEL_HEADER;
            for (Module module : visible) {
                panel.rows.add(new Row(module, x, rowY, PANEL_WIDTH, ROW_HEIGHT));
                rowY += ROW_HEIGHT;
            }
            layout.panels.add(panel);
            x += PANEL_WIDTH + PANEL_GAP;
        }

        if (settingsModule != null) {
            PanelLayout owner = null;
            for (PanelLayout panel : layout.panels) {
                for (Row row : panel.rows) {
                    if (row.module == settingsModule) {
                        owner = panel;
                    }
                }
            }
            float sx = owner == null ? 6 : owner.x + PANEL_WIDTH + PANEL_GAP;
            List<SettingsRow> rows = settingsRows(settingsModule, sx, y);
            float height = PANEL_HEADER;
            for (SettingsRow row : rows) {
                height += row.height;
            }
            PanelLayout panel = new PanelLayout(null, sx, y, SETTINGS_WIDTH, height);
            layout.settingsPanel = panel;
            layout.settingsRows = rows;
            layout.keybindRow = rows.get(rows.size() - 1);
        }

        layout.footerRect[0] = 6;
        layout.footerRect[1] = screenH - 18;
        layout.footerRect[2] = 4 * 62 + 6;
        layout.footerRect[3] = 14;
        return layout;
    }

    // ---------------------------------------------------------------- render

    public void render(RenderContext ctx, ClientTheme.Palette palette) {
        Layout layout = layout(ctx.getScreenWidth(), ctx.getScreenHeight());

        // dim background
        ctx.fillRect(0, 0, ctx.getScreenWidth(), ctx.getScreenHeight(), Colors.withAlpha(palette.bg, 0.45f));

        // search bar
        ctx.fillRect(layout.searchRect[0], layout.searchRect[1], layout.searchRect[2], layout.searchRect[3],
                Colors.withAlpha(palette.panel, 1.0f));
        ctx.outlineRect(layout.searchRect[0], layout.searchRect[1], layout.searchRect[2], layout.searchRect[3],
                Colors.withAlpha(searchFocused ? palette.accent2 : palette.accent, 1.0f), 1.0f);
        String searchText = search.isEmpty() ? "Search modules… (type when focused)" : search;
        ctx.drawText(layout.searchRect[0] + 4, layout.searchRect[1] + 3, searchText,
                Colors.withAlpha(search.isEmpty() ? 0xFF808080 : palette.text, 1.0f), FontSpec.DEFAULT);

        for (PanelLayout panel : layout.panels) {
            drawPanel(ctx, palette, panel.x, panel.y, panel.width, panel.height,
                    panel.category.displayName());
            for (Row row : panel.rows) {
                boolean enabled = row.module.isEnabled();
                int textColor = enabled ? palette.accent2 : palette.text;
                ctx.drawText(row.x + 4, row.y + 2, row.module.name(),
                        Colors.withAlpha(textColor, 1.0f), FontSpec.DEFAULT);
                String gear = row.module == settingsModule ? "[open]" : "[...]";
                ctx.drawText(row.x + row.width - ctx.textWidth(gear, FontSpec.DEFAULT) - 4,
                        row.y + 2, gear, Colors.withAlpha(palette.text, 1.0f), FontSpec.DEFAULT);
                if (row.module.keybind() > 0) {
                    ctx.drawText(row.x + row.width - 30, row.y + 2,
                            "[" + row.module.keybind() + "]",
                            Colors.withAlpha(palette.accent, 1.0f), FontSpec.DEFAULT);
                }
            }
        }

        if (settingsModule != null) {
            drawSettingsPanel(ctx, palette, layout);
        }

        drawFooter(ctx, palette, layout);
    }

    private void drawPanel(RenderContext ctx, ClientTheme.Palette palette,
                           float x, float y, float width, float height, String title) {
        ctx.fillRect(x, y, width, height, Colors.withAlpha(palette.panel, 0.95f));
        ctx.fillRect(x, y, width, PANEL_HEADER, Colors.withAlpha(palette.accent, 0.8f));
        ctx.outlineRect(x, y, width, height, Colors.withAlpha(palette.accent, 1.0f), 1.0f);
        ctx.drawText(x + 4, y + 2, title, Colors.withAlpha(palette.text, 1.0f), FontSpec.BOLD);
    }

    private void drawSettingsPanel(RenderContext ctx, ClientTheme.Palette palette, Layout layout) {
        PanelLayout panel = layout.settingsPanel;
        if (panel == null) {
            return;
        }
        drawPanel(ctx, palette, panel.x, panel.y, panel.width, panel.height, settingsModule.name());
        float y = panel.y + PANEL_HEADER;
        for (SettingsRow row : layout.settingsRows) {
            Setting setting = row.setting;
            if (setting instanceof BoolSetting) {
                BoolSetting bool = (BoolSetting) setting;
                String text = (bool.get() ? "[x] " : "[ ] ") + setting.label();
                ctx.drawText(row.x + 4, row.y + 2, text, Colors.withAlpha(palette.text, 1.0f), FontSpec.DEFAULT);
            } else if (setting instanceof SliderSetting) {
                SliderSetting slider = (SliderSetting) setting;
                ctx.drawText(row.x + 4, row.y + 1, setting.label() + ": " + formatValue(slider.get()),
                        Colors.withAlpha(palette.text, 1.0f), FontSpec.DEFAULT);
                ctx.fillRect(row.trackX, row.y + 11, row.trackWidth, 4,
                        Colors.withAlpha(palette.bg, 1.0f));
                float fillWidth = row.trackWidth * (float) slider.fraction();
                ctx.fillRect(row.trackX, row.y + 11, fillWidth, 4, Colors.withAlpha(palette.accent, 1.0f));
            } else if (setting instanceof ColorSetting) {
                ColorSetting color = (ColorSetting) setting;
                ctx.drawText(row.x + 4, row.y + 1, setting.label() + ": " + color.hex(),
                        Colors.withAlpha(palette.text, 1.0f), FontSpec.DEFAULT);
                float swatch = (row.width - 8) / SWATCH_COLORS.length;
                for (int i = 0; i < SWATCH_COLORS.length; i++) {
                    ctx.fillRect(row.x + 4 + i * swatch, row.y + 11, swatch - 1, 4, SWATCH_COLORS[i]);
                }
            } else if (setting instanceof ModeSetting) {
                ModeSetting mode = (ModeSetting) setting;
                ctx.drawText(row.x + 4, row.y + 2,
                        "< " + mode.get() + " >",
                        Colors.withAlpha(palette.text, 1.0f), FontSpec.DEFAULT);
            } else {
                ctx.drawText(row.x + 4, row.y + 2, setting.label(),
                        Colors.withAlpha(palette.text, 1.0f), FontSpec.DEFAULT);
            }
            y += row.height;
        }
        // keybind row
        SettingsRow keyRow = layout.keybindRow;
        if (keyRow != null) {
            Integer bound = runtime.keybinds().keyFor(settingsModule.id());
            String text = keybindCapture ? "Press a key to bind…" : "Bind: " + (bound == null ? "none" : bound);
            ctx.drawText(keyRow.x + 4, keyRow.y + 2, text,
                    Colors.withAlpha(keybindCapture ? palette.danger : palette.text, 1.0f), FontSpec.DEFAULT);
        }
    }

    private static String formatValue(double value) {
        return value == Math.floor(value) ? String.valueOf((long) value) : String.format("%.2f", value);
    }

    private void drawFooter(RenderContext ctx, ClientTheme.Palette palette, Layout layout) {
        float x = layout.footerRect[0];
        float y = layout.footerRect[1];
        ctx.fillRect(x, y, layout.footerRect[2], layout.footerRect[3], Colors.withAlpha(palette.panel, 0.95f));
        ctx.outlineRect(x, y, layout.footerRect[2], layout.footerRect[3], Colors.withAlpha(palette.accent, 1.0f),
                1.0f);
        String[] labels = {"Save", "Export", "Import", "Close"};
        for (int i = 0; i < labels.length; i++) {
            ctx.drawText(x + 6 + i * 62, y + 1, "[" + labels[i] + "]",
                    Colors.withAlpha(palette.text, 1.0f), FontSpec.DEFAULT);
        }
    }

    // ------------------------------------------------------------------ mouse

    /** Per-frame interaction handling (edge-detected press, held drag). */
    public void handleMouse(net.onyx.client.input.MouseInput mouse) {
        boolean leftDown = mouse.leftDown();
        boolean pressed = leftDown && !leftWasDown;
        boolean released = !leftDown && leftWasDown;
        leftWasDown = leftDown;
        if (!open) {
            draggingSlider = null;
            return;
        }

        Layout layout = layout(ctxWidth(runtime), ctxHeight(runtime));

        if (draggingSlider != null) {
            if (leftDown) {
                updateDraggingSlider(layout, mouse.x());
                return;
            }
            draggingSlider = null;
        }

        if (pressed) {
            handlePress(layout, mouse);
        }
        if (released) {
            draggingSlider = null;
        }
    }

    // screen size access for layout while handling mouse (adapter provides later;
    // tooling sets them explicitly)
    private static float ctxWidth(net.onyx.client.runtime.ClientRuntime rt) {
        return rt.screenWidth();
    }

    private static float ctxHeight(net.onyx.client.runtime.ClientRuntime rt) {
        return rt.screenHeight();
    }

    private void handlePress(Layout layout, net.onyx.client.input.MouseInput mouse) {
        float mx = mouse.x();
        float my = mouse.y();

        if (inRect(layout.searchRect, mx, my)) {
            searchFocused = true;
            return;
        }

        // settings rows first (they sit above panels)
        if (layout.settingsRows != null) {
            for (SettingsRow row : layout.settingsRows) {
                if (mx >= row.x && mx <= row.x + row.width && my >= row.y && my <= row.y + row.height) {
                    handleSettingClick(row, mx);
                    return;
                }
            }
            SettingsRow keyRow = layout.keybindRow;
            if (keyRow != null && mx >= keyRow.x && mx <= keyRow.x + keyRow.width
                    && my >= keyRow.y && my <= keyRow.y + keyRow.height) {
                keybindCapture = true;
                return;
            }
        }

        for (PanelLayout panel : layout.panels) {
            for (Row row : panel.rows) {
                if (!row.in(mx, my)) {
                    continue;
                }
                float gearX = row.x + row.width - 30;
                if (mx >= gearX) {
                    settingsModule = settingsModule == row.module ? null : row.module;
                } else {
                    runtime.modules().toggle(row.module);
                }
                return;
            }
        }

        // footer buttons
        if (inRect(layout.footerRect, mx, my)) {
            int index = (int) ((mx - layout.footerRect[0]) / 62);
            if (index == 0) {
                runtime.saveAll();
            } else if (index == 1) {
                runtime.exportAllSettings();
            } else if (index == 2) {
                runtime.importAllSettings();
            } else if (index == 3) {
                setOpen(false);
            } // index out of range: no-op (was the arrow-switch default)
        }
    }

    private void handleSettingClick(SettingsRow row, float mx) {
        Setting setting = row.setting;
        if (setting instanceof BoolSetting) {
            ((BoolSetting) setting).toggle();
        } else if (setting instanceof SliderSetting) {
            SliderSetting slider = (SliderSetting) setting;
            draggingSlider = slider;
            double fraction = row.trackWidth <= 0 ? 0 : (mx - row.trackX) / row.trackWidth;
            slider.setFromFraction(fraction);
        } else if (setting instanceof ColorSetting) {
            ColorSetting color = (ColorSetting) setting;
            int index = (int) ((mx - row.x - 4) / ((row.width - 8) / SWATCH_COLORS.length));
            index = Math.max(0, Math.min(SWATCH_COLORS.length - 1, index));
            color.set(SWATCH_COLORS[index]);
        } else if (setting instanceof ModeSetting) {
            ModeSetting mode = (ModeSetting) setting;
            // left half = previous, right half = next
            if (mx < row.x + row.width / 2) {
                mode.cycleBack();
            } else {
                mode.cycle();
            }
        }
    }

    private void updateDraggingSlider(Layout layout, float mx) {
        if (layout.settingsRows == null) {
            return;
        }
        for (SettingsRow row : layout.settingsRows) {
            if (row.setting == draggingSlider && row.trackWidth > 0) {
                double fraction = (mx - row.trackX) / row.trackWidth;
                draggingSlider.setFromFraction(fraction);
                return;
            }
        }
    }

    private static boolean inRect(float[] rect, float mx, float my) {
        return mx >= rect[0] && mx <= rect[0] + rect[2] && my >= rect[1] && my <= rect[1] + rect[3];
    }

    // ------------------------------------------------- layout query (tests/automation)

    /** Pixel rect {x, y, w, h} of a module row in the last layout, or null. */
    public float[] moduleRowRect(String moduleId) {
        Layout layout = layout(ctxWidth(runtime), ctxHeight(runtime));
        for (PanelLayout panel : layout.panels) {
            for (Row row : panel.rows) {
                if (row.module.id().equals(moduleId)) {
                    return new float[]{row.x, row.y, row.width, row.height};
                }
            }
        }
        return null;
    }

    /** Pixel rect {x, y, w, h} of a settings row, or null. */
    public float[] settingsRowRect(String moduleId, String settingId) {
        Module module = runtime.modules().byId(moduleId);
        if (module == null) {
            return null;
        }
        Layout layout = layout(ctxWidth(runtime), ctxHeight(runtime));
        if (layout.settingsRows != null) {
            for (SettingsRow row : layout.settingsRows) {
                if (row.setting.id().equals(settingId)) {
                    return new float[]{row.x, row.y, row.width, row.height};
                }
            }
        }
        return null;
    }

    public float[] searchRect() {
        Layout layout = layout(ctxWidth(runtime), ctxHeight(runtime));
        return new float[]{layout.searchRect[0], layout.searchRect[1], layout.searchRect[2], layout.searchRect[3]};
    }

    public float[] footerRect() {
        Layout layout = layout(ctxWidth(runtime), ctxHeight(runtime));
        return new float[]{layout.footerRect[0], layout.footerRect[1], layout.footerRect[2], layout.footerRect[3]};
    }

    // ------------------------------------------------------ settings layout

    private List<SettingsRow> settingsRows(Module module, float x, float y) {
        List<SettingsRow> rows = new ArrayList<>();
        float rowY = y + PANEL_HEADER;
        for (Setting setting : module.settings()) {
            float height = setting instanceof SliderSetting || setting instanceof ColorSetting ? 18.0f : ROW_HEIGHT;
            if (setting instanceof SliderSetting) {
                float trackX = x + 4;
                float trackWidth = SETTINGS_WIDTH - 8;
                rows.add(new SettingsRow(setting, x, rowY, SETTINGS_WIDTH, height, trackX, trackWidth, false));
            } else if (setting instanceof ColorSetting) {
                rows.add(new SettingsRow(setting, x, rowY, SETTINGS_WIDTH, height, x + 4, SETTINGS_WIDTH - 8, false));
            } else {
                rows.add(new SettingsRow(setting, x, rowY, SETTINGS_WIDTH, height, 0, 0, false));
            }
            rowY += height;
        }
        rows.add(new SettingsRow(null, x, rowY, SETTINGS_WIDTH, ROW_HEIGHT, 0, 0, true));
        return rows;
    }
}
