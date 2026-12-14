package net.onyx.client.module.setting;

/** Boolean setting (checkbox in the Click GUI). */
public final class BoolSetting extends Setting {

    private boolean value;

    public BoolSetting(String id, String label, boolean defaultValue) {
        super(id, label);
        this.value = defaultValue;
    }

    public boolean get() {
        return value;
    }

    public void set(boolean value) {
        this.value = value;
    }

    public void toggle() {
        this.value = !this.value;
    }

    @Override
    public String type() {
        return "bool";
    }

    @Override
    protected Object valueAsJson() {
        return value;
    }

    @Override
    public void readFromJson(Object value) {
        if (value instanceof Boolean) {
            this.value = (Boolean) value;
        }
    }
}
