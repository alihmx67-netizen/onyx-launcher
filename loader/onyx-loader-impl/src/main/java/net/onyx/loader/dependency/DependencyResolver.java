package net.onyx.loader.dependency;

import net.onyx.loader.metadata.DependencySpec;
import net.onyx.loader.metadata.ModMetadata;
import net.onyx.loader.version.VersionRange;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * System 5 - DependencyResolver.
 *
 * <p>Resolves required/optional/incompatible dependencies, detects missing
 * dependencies and requirement mismatches, declares incompatible pairs, and
 * computes a topological order (Kahn's algorithm) with explicit cycle
 * detection and a clear error report.</p>
 */
public final class DependencyResolver {

    public static final class MissingDependency {
        public final String modId;
        public final String depId;
        public final String depVersion;

        MissingDependency(String modId, String depId, String depVersion) {
            this.modId = modId;
            this.depId = depId;
            this.depVersion = depVersion;
        }
    }

    public static final class IncompatiblePair {
        public final String declarerId;
        public final String otherId;

        IncompatiblePair(String declarerId, String otherId) {
            this.declarerId = declarerId;
            this.otherId = otherId;
        }
    }

    public static final class ResolutionResult {
        public final List<String> sortedIds = new ArrayList<>();
        /** mod id -> drop reason (unresolvable). */
        public final Map<String, String> drops = new LinkedHashMap<>();
        public final List<MissingDependency> missing = new ArrayList<>();
        public final List<String> mismatches = new ArrayList<>();
        public final List<IncompatiblePair> incompatible = new ArrayList<>();
        public final List<String> cycles = new ArrayList<>();
        public final List<String> warnings = new ArrayList<>();
    }

    private DependencyResolver() {
    }

    public static ResolutionResult resolve(List<ModMetadata> mods) {
        ResolutionResult result = new ResolutionResult();
        Map<String, ModMetadata> byId = new LinkedHashMap<>();
        for (ModMetadata m : mods) {
            if (m.id != null) {
                byId.put(m.id, m);
            }
        }
        Set<String> dropped = new LinkedHashSet<>();

        // pass 1: required dependencies
        for (ModMetadata mod : mods) {
            for (DependencySpec dep : mod.required) {
                ModMetadata target = dep.id == null ? null : byId.get(dep.id);
                if (target == null) {
                    result.missing.add(new MissingDependency(mod.id, dep.id, dep.version));
                    markDrop(result, dropped, mod.id,
                            "missing required dependency '" + dep.id + "'" + versionSuffix(dep));
                } else if (!versionSatisfied(dep, target.version, result, mod, target)) {
                    result.mismatches.add(mod.id + " requires " + dep.id + " " + dep.version
                            + " but installed version is " + target.version);
                    markDrop(result, dropped, mod.id,
                            "requires " + dep.id + " " + dep.version + " but installed is " + target.version);
                }
            }
        }

        // pass 2: optional dependencies (informational only)
        for (ModMetadata mod : mods) {
            for (DependencySpec dep : mod.optional) {
                ModMetadata target = dep.id == null ? null : byId.get(dep.id);
                if (target == null) {
                    result.warnings.add("optional dependency '" + dep.id + "' of '" + mod.id + "' not installed");
                } else if (!versionSatisfied(dep, target.version, result, mod, target)) {
                    result.warnings.add("optional dependency '" + dep.id + "' of '" + mod.id
                            + "' installed with incompatible version " + target.version + " - treated as absent");
                }
            }
        }

        // pass 3: incompatible declarations
        for (ModMetadata mod : mods) {
            for (DependencySpec dep : mod.incompatible) {
                ModMetadata target = dep.id == null ? null : byId.get(dep.id);
                if (target != null && versionSatisfied(dep, target.version, result, mod, target)) {
                    result.incompatible.add(new IncompatiblePair(mod.id, target.id));
                    markDrop(result, dropped, mod.id,
                            "declares itself incompatible with installed mod '" + dep.id + "'");
                }
            }
        }

        // pass 4: transitive collapse - mods that depend on dropped mods are dropped too
        boolean changed = true;
        while (changed) {
            changed = false;
            for (ModMetadata mod : mods) {
                if (dropped.contains(mod.id)) {
                    continue;
                }
                for (DependencySpec dep : mod.required) {
                    if (dep.id != null && dropped.contains(dep.id)) {
                        markDrop(result, dropped, mod.id, "dependency '" + dep.id + "' was dropped");
                        changed = true;
                        break;
                    }
                }
            }
        }

        // pass 5: topological sort (Kahn) over kept mods using required edges
        List<ModMetadata> kept = new ArrayList<>();
        for (ModMetadata m : mods) {
            if (!dropped.contains(m.id)) {
                kept.add(m);
            }
        }
        Map<String, Integer> indegree = new HashMap<>();
        Map<String, List<String>> dependents = new HashMap<>();
        Map<String, Integer> originalIndex = new HashMap<>();
        for (int i = 0; i < kept.size(); i++) {
            ModMetadata m = kept.get(i);
            originalIndex.put(m.id, i);
            indegree.putIfAbsent(m.id, 0);
            dependents.putIfAbsent(m.id, new ArrayList<>());
        }
        for (ModMetadata m : kept) {
            for (DependencySpec dep : m.required) {
                if (dep.id != null && indegree.containsKey(dep.id)) {
                    indegree.merge(m.id, 1, Integer::sum);
                    dependents.get(dep.id).add(m.id);
                }
            }
        }
        TreeSet<String> ready = new TreeSet<>((a, b) -> Integer.compare(originalIndex.get(a), originalIndex.get(b)));
        for (Map.Entry<String, Integer> e : indegree.entrySet()) {
            if (e.getValue() == 0) {
                ready.add(e.getKey());
            }
        }
        while (!ready.isEmpty()) {
            String id = ready.pollFirst();
            result.sortedIds.add(id);
            for (String dependent : dependents.get(id)) {
                if (indegree.merge(dependent, -1, Integer::sum) == 0) {
                    ready.add(dependent);
                }
            }
        }

        // pass 6: cycle detection
        Set<String> leftover = new LinkedHashSet<>(indegree.keySet());
        leftover.removeAll(new HashSet<>(result.sortedIds));
        if (!leftover.isEmpty()) {
            Map<String, List<String>> edges = new HashMap<>();
            for (ModMetadata m : kept) {
                if (!leftover.contains(m.id)) {
                    continue;
                }
                List<String> deps = new ArrayList<>();
                for (DependencySpec dep : m.required) {
                    if (dep.id != null && leftover.contains(dep.id)) {
                        deps.add(dep.id);
                    }
                }
                edges.put(m.id, deps);
            }
            List<String> cyclePath = findCycle(edges);
            String cycleText = String.join(" -> ", cyclePath);
            result.cycles.add(cycleText);
            for (String id : leftover) {
                markDrop(result, dropped, id, "unresolvable dependency cycle: " + cycleText);
            }
        }
        return result;
    }

    /** DFS based cycle finder; returns the first cycle found or a leftover node. */
    private static List<String> findCycle(Map<String, List<String>> edges) {
        Set<String> visited = new HashSet<>();
        LinkedHashSet<String> path = new LinkedHashSet<>();
        for (String start : edges.keySet()) {
            List<String> cycle = dfs(start, edges, visited, path);
            if (cycle != null) {
                return cycle;
            }
        }
        return edges.isEmpty() ? java.util.Collections.emptyList() : java.util.Arrays.asList(edges.keySet().iterator().next());
    }

    private static List<String> dfs(String node, Map<String, List<String>> edges,
                                    Set<String> visited, LinkedHashSet<String> path) {
        if (visited.contains(node)) {
            return null;
        }
        if (path.contains(node)) {
            List<String> cycle = new ArrayList<>(path);
            while (!cycle.isEmpty() && !cycle.get(0).equals(node)) {
                cycle.remove(0);
            }
            cycle.add(node);
            return cycle;
        }
        path.add(node);
        for (String dep : edges.getOrDefault(node, java.util.Collections.emptyList())) {
            List<String> cycle = dfs(dep, edges, visited, path);
            if (cycle != null) {
                return cycle;
            }
        }
        path.remove(node);
        visited.add(node);
        return null;
    }

    private static boolean versionSatisfied(DependencySpec dep, String actual,
                                            ResolutionResult result, ModMetadata mod, ModMetadata target) {
        if (dep.anyVersion()) {
            return true;
        }
        try {
            VersionRange range = VersionRange.parse(dep.version);
            if (range.matches(actual)) {
                return true;
            }
            return false;
        } catch (RuntimeException e) {
            result.mismatches.add(mod.id + " has unparseable requirement '" + dep.version
                    + "' for " + dep.id + " (installed: " + target.version + ")");
            return false;
        }
    }

    private static void markDrop(ResolutionResult result, Set<String> dropped, String modId, String reason) {
        if (modId == null) {
            return;
        }
        if (dropped.add(modId)) {
            result.drops.put(modId, reason);
        }
    }

    private static String versionSuffix(DependencySpec dep) {
        return dep.anyVersion() ? "" : " (version " + dep.version + ")";
    }
}
