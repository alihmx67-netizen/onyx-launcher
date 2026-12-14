package net.onyx.client.module.setting;

import net.onyx.client.util.Colors;

/** Color setting stored as {@code #RRGGBB} (alpha optional but preserved). */
public final class ColorSetting extends Setting {

    private int argb;

    public ColorSetting(String id, String label, String defaultHex) {
        super(id, label);
        this.argb = Colors.parseHex(defaultHex);
    }

    /** Current color as ARGB int. */
    public int get() {
        return argb;
    }

    public void set(int argb) {
        this.argb = argb;
    }

    public void setHex(String hex) {
        this.argb = Colors.parseHex(hex);
    }

    /** Current color as {@code #RRGGBB} (alpha dropped). */
    public String hex() {
        return Colors.toHex(argb);
    }

    @Override
    public String type() {
        return "color";
    }

    @Override
    protected Object valueAsJson() {
        return Colors.toHexWithAlpha(argb);
    }

    @Override
    public void readFromJson(Object value) {
        if (value instanceof String) {
            setHex((String) value);
        } else if (value instanceof Number) {
            set(((Number) value).intValue());
        }
    }
}
