package net.onyx.loader.version;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Simple version model: numeric parts plus a textual suffix.
 * Examples: {@code 1.0.0}, {@code 1.2.1-beta}, {@code 25}, {@code 1.8.0_312}.
 *
 * <p>Comparison rules (documented, no external semver library):
 * numeric parts are compared element-wise (missing parts count as 0);
 * if all numeric parts are equal, a version with no suffix is a release and
 * is greater than any suffixed pre-release; two suffixes compare
 * lexicographically (case-insensitive).</p>
 */
public final class OnyxVersion implements Comparable<OnyxVersion> {

    private final String raw;
    private final long[] numbers;
    private final String suffix;

    private OnyxVersion(String raw, long[] numbers, String suffix) {
        this.raw = raw;
        this.numbers = numbers;
        this.suffix = suffix;
    }

    public static OnyxVersion parse(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            throw new IllegalArgumentException("empty version");
        }
        String v = raw.trim();
        if (v.startsWith("v") || v.startsWith("=")) {
            v = v.substring(1);
        }
        List<Long> nums = new ArrayList<>();
        List<String> tags = new ArrayList<>();
        String core = v;
        String tail = "";
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (c == '-' || c == '+') {
                core = v.substring(0, i);
                tail = v.substring(i + 1);
                break;
            }
        }
        for (String part : core.split("\\.")) {
            if (part.isEmpty()) {
                throw new IllegalArgumentException("invalid version: " + raw);
            }
            int digits = 0;
            while (digits < part.length() && Character.isDigit(part.charAt(digits))) {
                digits++;
            }
            if (digits == 0) {
                nums.add(0L);
                tags.add(part.toLowerCase(Locale.ROOT));
            } else {
                nums.add(Long.parseLong(part.substring(0, digits)));
                if (digits < part.length()) {
                    tags.add(part.substring(digits).toLowerCase(Locale.ROOT));
                }
            }
        }
        if (nums.isEmpty()) {
            throw new IllegalArgumentException("version has no numeric parts: " + raw);
        }
        boolean coreHasDigit = false;
        for (char c : core.toCharArray()) {
            if (Character.isDigit(c)) {
                coreHasDigit = true;
                break;
            }
        }
        if (!coreHasDigit) {
            throw new IllegalArgumentException("version has no numeric parts: " + raw);
        }
        if (!tail.isEmpty()) {
            tags.add(tail.toLowerCase(Locale.ROOT));
        }
        String suffix = String.join("-", tags);
        return new OnyxVersion(v, nums.stream().mapToLong(Long::longValue).toArray(), suffix);
    }

    public String raw() {
        return raw;
    }

    public String suffix() {
        return suffix;
    }

    @Override
    public int compareTo(OnyxVersion o) {
        int len = Math.max(numbers.length, o.numbers.length);
        for (int i = 0; i < len; i++) {
            long a = i < numbers.length ? numbers[i] : 0;
            long b = i < o.numbers.length ? o.numbers[i] : 0;
            if (a != b) {
                return Long.compare(a, b);
            }
        }
        if (suffix.isEmpty() && o.suffix.isEmpty()) {
            return 0;
        }
        if (suffix.isEmpty()) {
            return 1; // release > pre-release
        }
        if (o.suffix.isEmpty()) {
            return -1;
        }
        return suffix.compareTo(o.suffix);
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof OnyxVersion && compareTo((OnyxVersion) obj) == 0;
    }

    @Override
    public int hashCode() {
        int h = 0;
        for (long n : numbers) {
            h = 31 * h + (int) (n ^ (n >>> 32));
        }
        return 31 * h + suffix.hashCode();
    }

    @Override
    public String toString() {
        return raw;
    }
}
