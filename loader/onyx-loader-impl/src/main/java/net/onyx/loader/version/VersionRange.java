package net.onyx.loader.version;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * ONYX version range parser (no external semver library).
 *
 * <p>Grammar (documented in docs/ONYX-MOD-FORMAT.md):
 * <pre>
 *   spec      := alternative ( "," alternative )*        // comma = OR
 *   alternative := clause ( whitespace clause )*        // whitespace = AND
 *   clause    := "*" | wildcard | comparator version | version
 *   wildcard  := digits ( "." ( digits | "x" | "X" | "*" ) )+   // e.g. 1.x, 1.2.x
 *   comparator:= "&gt;=" | "&lt;=" | "!=" | "&gt;" | "&lt;" | "=" | "=="
 * </pre>
 * A bare version means exact match. {@code *} matches everything.</p>
 */
public final class VersionRange {

    /** One comparator + version pair. */
    private static class Clause {
        final String op;
        final OnyxVersion version;

        Clause(String op, OnyxVersion version) {
            this.op = op;
            this.version = version;
        }
    }

    private final String spec;
    private final List<List<Clause>> alternatives = new ArrayList<>();

    private VersionRange(String spec) {
        this.spec = spec;
    }

    public static VersionRange parse(String spec) {
        if (spec == null || spec.trim().isEmpty() || spec.trim().equals("*")) {
            VersionRange any = new VersionRange(spec == null ? "*" : spec.trim());
            any.alternatives.add(new ArrayList<>()); // empty clause list = always true
            return any;
        }
        VersionRange range = new VersionRange(spec.trim());
        for (String altSpec : range.spec.split(",")) {
            String alt = altSpec.trim();
            if (alt.isEmpty()) {
                continue;
            }
            List<Clause> clauses = new ArrayList<>();
            for (String part : alt.split("\\s+")) {
                clauses.add(parseClause(part));
            }
            range.alternatives.add(clauses);
        }
        if (range.alternatives.isEmpty()) {
            throw new IllegalArgumentException("empty version range: " + spec);
        }
        return range;
    }

    private static Clause parseClause(String token) {
        String t = token.trim();
        if (t.equals("*") || t.equalsIgnoreCase("x")) {
            return new Clause("*", null);
        }
        String op = "=";
        String value = t;
        for (String candidate : new String[]{">=", "<=", "!=", "==", ">", "<", "=", "~="}) {
            if (t.startsWith(candidate)) {
                op = candidate;
                value = t.substring(candidate.length());
                break;
            }
        }
        // wildcard support: 1.x / 1.2.x / 1.*
        String lower = value.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".x") || lower.endsWith(".*")) {
            int idx = lower.lastIndexOf('.');
            String prefix = value.substring(0, idx);
            OnyxVersion lowerBound = OnyxVersion.parse(prefix);           // >= 1  (for 1.x)
            List<Long> bumped = new ArrayList<>();
            for (String p : prefix.split("\\.")) {
                bumped.add(Long.parseLong(p));
            }
            bumped.set(bumped.size() - 1, bumped.get(bumped.size() - 1) + 1);
            StringBuilder upper = new StringBuilder();
            for (int i = 0; i < bumped.size(); i++) {
                if (i > 0) upper.append('.');
                upper.append(bumped.get(i));
            }
            OnyxVersion upperBound = OnyxVersion.parse(upper.toString()); // < 2  (for 1.x)
            List<Clause> and = new ArrayList<>();
            and.add(new Clause(">=", lowerBound));
            and.add(new Clause("<", upperBound));
            // encode as synthetic: use op ">" + "<" markers via two clauses - handled by matches()
            // We cheat by returning a wildcard clause carrying both bounds.
            return new WildcardClause(lowerBound, upperBound);
        }
        OnyxVersion v;
        try {
            v = OnyxVersion.parse(value);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("unparseable version '" + value + "' in range token '" + token + "'");
        }
        return new Clause(op, v);
    }

    private static final class WildcardClause extends Clause {
        final OnyxVersion lower;
        final OnyxVersion upper;

        WildcardClause(OnyxVersion lower, OnyxVersion upper) {
            super("wildcard", null);
            this.lower = lower;
            this.upper = upper;
        }
    }

    public boolean matches(String version) {
        try {
            return matches(OnyxVersion.parse(version));
        } catch (RuntimeException e) {
            return false;
        }
    }

    public boolean matches(OnyxVersion version) {
        for (List<Clause> alternative : alternatives) {
            if (alternative.isEmpty()) {
                return true; // "*" spec
            }
            boolean all = true;
            for (Clause clause : alternative) {
                if (!clauseMatches(clause, version)) {
                    all = false;
                    break;
                }
            }
            if (all) {
                return true;
            }
        }
        return false;
    }

    private static boolean clauseMatches(Clause clause, OnyxVersion v) {
        if (clause instanceof WildcardClause) {
            WildcardClause w = (WildcardClause) clause;
            return v.compareTo(w.lower) >= 0 && v.compareTo(w.upper) < 0;
        }
        if (clause.op.equals("*")) {
            return true;
        }
        int cmp = v.compareTo(clause.version);
        switch (clause.op) {
            case ">=": return cmp >= 0;
            case "<=": return cmp <= 0;
            case ">": return cmp > 0;
            case "<": return cmp < 0;
            case "!=": return cmp != 0;
            case "=":
            case "==":
            default: return cmp == 0;
        }
    }

    @Override
    public String toString() {
        return spec;
    }
}
