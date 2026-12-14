package net.onyx.loader.mapping;

import java.util.ArrayList;
import java.util.List;

/**
 * Simplified Tiny v2 mapping reader (system 17).
 *
 * <p>Supported subset (tab separated, two namespaces):
 * <pre>
 * tiny	2	0	official	named
 * c	net/minecraft/ClassicNet	ms/net/minecraft/ClassicNet
 * 	f	Lnet/minecraft/ClassicNet;age	Lms/net/minecraft/ClassicNet;age
 * 	m	(I)I	net/minecraft/ClassicNet;getHeight	net/minecraft/ClassicNet;height
 * </pre>
 * Class lines start with {@code c}, member lines are indented with one tab
 * and start with {@code f} (fields) or {@code m} (methods). Method lines use
 * {@code owner#name(desc)} keys internally; descriptor is kept raw.</p>
 */
public final class TinyV2MappingReader {

    private TinyV2MappingReader() {
    }

    public static SimpleMappingSet parse(String tinyText) {
        String[] lines = tinyText.split("\r?\n");
        if (lines.length == 0) {
            throw new IllegalArgumentException("empty mapping file");
        }
        String[] header = lines[0].split("\t");
        if (header.length < 5 || !"tiny".equals(header[0]) || !"2".equals(header[1])) {
            throw new IllegalArgumentException("not a tiny v2 header: " + lines[0]);
        }
        String fromNs = header[3];
        String toNs = header[4];
        SimpleMappingSet set = new SimpleMappingSet(fromNs, toNs);

        String currentClassFrom = null;
        for (String line : lines) {
            if (line.isEmpty()) {
                continue;
            }
            boolean indented = line.startsWith("\t");
            String content = indented ? line.substring(1) : line;
            String[] parts = content.split("\t");
            if (indented) {
                if (currentClassFrom == null) {
                    continue;
                }
                String kind = parts[0];
                if ("f".equals(kind) && parts.length >= 3) {
                    String nameFrom = parts[parts.length - 2];
                    String nameTo = parts[parts.length - 1];
                    set.putField(currentClassFrom, nameFrom, nameTo);
                } else if ("m".equals(kind) && parts.length >= 3) {
                    String descriptor = parts[1];
                    String nameFrom = parts[parts.length - 2];
                    String nameTo = parts[parts.length - 1];
                    set.putMethod(currentClassFrom, nameFrom + "(" + descriptor + ")", nameTo);
                    set.putMethod(currentClassFrom, nameFrom, nameTo);
                }
            } else if (parts.length >= 2) {
                if ("c".equals(parts[0])) {
                    if (parts.length >= 3) {
                        currentClassFrom = parts[1];
                        set.putClass(parts[1], parts[2]);
                    } else {
                        currentClassFrom = parts[1];
                    }
                } else {
                    currentClassFrom = null;
                }
            }
        }
        return set;
    }

    /** Helper used by tests: pretty print a parsed set. */
    public static List<String> summary(SimpleMappingSet set) {
        List<String> out = new ArrayList<>();
        out.add(set.describe());
        return out;
    }
}
