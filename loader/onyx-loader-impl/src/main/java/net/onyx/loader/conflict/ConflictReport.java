package net.onyx.loader.conflict;

import java.util.ArrayList;
import java.util.List;

/** System 18 - aggregated conflict report. */
public final class ConflictReport {

    private final List<ConflictEntry> entries = new ArrayList<>();

    public void add(ConflictEntry.ConflictType type, String message, String... mods) {
        List<String> involved = new ArrayList<>();
        for (String m : mods) {
            involved.add(m);
        }
        entries.add(new ConflictEntry(type, message, involved));
    }

    public void addAll(List<ConflictEntry> entries) {
        this.entries.addAll(entries);
    }

    public List<ConflictEntry> entries() {
        return new ArrayList<>(entries);
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    public int count(ConflictEntry.ConflictType type) {
        int n = 0;
        for (ConflictEntry e : entries) {
            if (e.type == type) n++;
        }
        return n;
    }

    public List<String> formatted() {
        List<String> out = new ArrayList<>();
        for (ConflictEntry e : entries) {
            out.add(e.toString());
        }
        return out;
    }

    public String summary() {
        return "conflicts: " + entries.size();
    }
}
