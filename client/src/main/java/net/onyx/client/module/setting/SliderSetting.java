package net.onyx.client.module.setting;

/** Bounded numeric setting rendered as a draggable slider in the Click GUI. */
public final class SliderSetting extends Setting {

    private final double min;
    private final double max;
    private final double step;
    private double value;

    public SliderSetting(String id, String label, double min, double max, double step, double defaultValue) {
        super(id, label);
        if (max <= min) {
            throw new IllegalArgumentException("slider max must be greater than min");
        }
        this.min = min;
        this.max = max;
        this.step = step <= 0 ? 0.01 : step;
        this.value = clamp(defaultValue);
    }

    public double min() {
        return min;
    }

    public double max() {
        return max;
    }

    public double step() {
        return step;
    }

    public double get() {
        return value;
    }

    public void set(double value) {
        this.value = clamp(value);
    }

    /** Snaps a value to the step grid and clamps into the range. */
    private double clamp(double value) {
        double clamped = Math.max(min, Math.min(max, value));
        double steps = Math.round((clamped - min) / step);
        double snapped = min + steps * step;
        // guard against FP drift pushing beyond the bounds
        return Math.max(min, Math.min(max, snapped));
    }

    /** Maps a 0..1 slider position to a value (used by the Click GUI drag). */
    public void setFromFraction(double fraction) {
        double clamped = Math.max(0.0, Math.min(1.0, fraction));
        set(min + clamped * (max - min));
    }

    /** Current value as 0..1 fraction of the range. */
    public double fraction() {
        return (value - min) / (max - min);
    }

    @Override
    public String type() {
        return "slider";
    }

    @Override
    protected Object valueAsJson() {
        return value;
    }

    @Override
    public void readFromJson(Object value) {
        if (value instanceof Number) {
            set(((Number) value).doubleValue());
        }
    }
}
