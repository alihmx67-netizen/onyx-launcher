package net.onyx.loader.classload;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Package owner registry (system 6: package domains).
 * First mod that defines a package owns it; later claims are recorded as
 * conflicts and reported by the conflict system.
 */
public final class PackageOwnerRegistry {

    private final Map<String, String> owners = new HashMap<>();
    private final List<String> conflicts = new ArrayList<>();

    /**
     * @return true when the claim is accepted (new or same owner)
     */
    public synchronized boolean claim(String modId, String pkg) {
        String previous = owners.putIfAbsent(pkg, modId);
        if (previous == null || previous.equals(modId)) {
            return true;
        }
        String conflict = "package '" + pkg + "' already owned by '" + previous
                + "' - also claimed by '" + modId + "'";
        if (!conflicts.contains(conflict)) {
            conflicts.add(conflict);
        }
        return false;
    }

    public synchronized String ownerOf(String pkg) {
        return owners.get(pkg);
    }

    public synchronized List<String> conflicts() {
        return new ArrayList<>(conflicts);
    }
}
