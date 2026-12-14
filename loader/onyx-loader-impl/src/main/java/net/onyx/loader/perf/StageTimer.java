package net.onyx.loader.perf;

import java.util.ArrayList;
import java.util.List;

/**
 * Sequential stage timer used by the loading pipeline (system 2 stage log +
 * system 23 timing measurement).
 */
public final class StageTimer {

    public static final class Entry {
        public final String stage;
        public final long millis;
        public final String note;

        Entry(String stage, long millis, String note) {
            this.stage = stage;
            this.millis = millis;
            this.note = note;
        }
    }

    private final List<Entry> entries = new ArrayList<>();
    private long currentStart;
    private String currentStage;

    public void begin(String stage) {
        currentStage = stage;
        currentStart = System.nanoTime();
    }

    public void end(String note) {
        if (currentStage == null) {
            return;
        }
        entries.add(new Entry(currentStage, (System.nanoTime() - currentStart) / 1_000_000L, note));
        currentStage = null;
    }

    public List<Entry> entries() {
        return new ArrayList<>(entries);
    }

    public String format() {
        StringBuilder sb = new StringBuilder("stage timings:\n");
        for (Entry e : entries) {
            sb.append(String.format("  %-28s %6d ms  %s%n", e.stage, e.millis, e.note));
        }
        return sb.toString();
    }
}
