package net.onyx.loader.mapping;

import net.onyx.loader.api.OnyxLogger;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * System 17 - MappingResolutionSystem.
 *
 * <p>Registry of named {@link MappingSet} sources with resolution of the set
 * that maps between two namespaces. <b>Honest status:</b> the reader and the
 * registry are functional on parsing level; full integration with real game
 * mappings (downloading/choosing official -&gt; intermediary -&gt; named chains and
 * remapping game jars) is an explicitly separate later phase, because it
 * needs a real game distribution and stable namespace policy.</p>
 */
public final class MappingResolutionSystem {

    private final OnyxLogger log = OnyxLogger.get("onyx-mappings");
    private final Map<String, MappingSet> sources = new LinkedHashMap<>();

    public void register(String name, MappingSet set) {
        if (name == null || set == null) {
            throw new IllegalArgumentException("mapping source name and set are required");
        }
        sources.put(name, set);
        log.debug("mapping source registered: " + name + " (" + set.describe() + ")");
    }

    /** Finds a direct source that maps between the two namespaces. */
    public MappingSet resolve(String fromNamespace, String toNamespace) {
        for (MappingSet set : sources.values()) {
            if (set.sourceNamespace().equals(fromNamespace) && set.targetNamespace().equals(toNamespace)) {
                return set;
            }
        }
        return null;
    }

    /**
     * Resolves a mapping or falls back to an identity mapping, always
     * returning a usable set.
     */
    public MappingSet resolveOrIdentity(String fromNamespace, String toNamespace) {
        MappingSet direct = resolve(fromNamespace, toNamespace);
        if (direct != null) {
            return direct;
        }
        return new SimpleMappingSet(fromNamespace, toNamespace);
    }

    public List<String> inventory() {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, MappingSet> e : sources.entrySet()) {
            out.add(e.getKey() + ": " + e.getValue().describe());
        }
        return out;
    }

    public String status() {
        return "mappings: " + sources.size() + " source(s) registered; "
                + "full game-mapping integration is a later phase (documented in README)";
    }
}
