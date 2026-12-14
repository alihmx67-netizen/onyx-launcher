package net.onyx.loader.transform;

import net.onyx.loader.api.OnyxLogger;
import net.onyx.loader.metadata.ModMetadata;
import net.onyx.loader.transform.asm.AsmAccessTransformer;
import net.onyx.loader.transform.asm.AsmAvailability;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * System 12 + 16 - ClassTransformationFramework / AccessTransformationSystem.
 *
 * <p>Builds a per-mod transformer chain from the {@code transformations}
 * section of {@code onyx.mod.json}:</p>
 * <pre>
 * "transformations": {
 *   "access":    [ "com/example/Foo", "com/example/Foo#fieldOrMethod" ],
 *   "classinfo": [ "com/example/Foo" ]
 * }
 * </pre>
 * {@code access} rules require ASM 9.7 ({@code loader/libs/}). When ASM is
 * missing the rule is skipped with a clear note.
 */
public final class ClassTransformationFramework {

    private static final OnyxLogger LOG = OnyxLogger.get("onyx-transform");

    private final List<OnyxClassTransformer> chain = new ArrayList<>();
    private final List<String> notes = new ArrayList<>();

    private ClassTransformationFramework() {
    }

    public static ClassTransformationFramework forMod(ModMetadata metadata) {
        ClassTransformationFramework framework = new ClassTransformationFramework();
        if (metadata == null) {
            return framework;
        }
        for (Map.Entry<String, List<String>> e : metadata.transformations.entrySet()) {
            String kind = e.getKey();
            List<String> rules = e.getValue();
            switch (kind) {
                case "access":
                    if (AsmAvailability.available()) {
                        framework.chain.add(new AsmAccessTransformer(rules));
                    } else {
                        framework.notes.add("ASM 9.7 not on the classpath - " + rules.size()
                                + " access rule(s) skipped (place asm-9.7.jar, asm-tree-9.7.jar, asm-commons-9.7.jar in loader/libs/)");
                    }
                    break;
                case "classinfo":
                    for (String rule : rules) {
                        framework.chain.add(new ClassInfoScannerTransformer(rule));
                    }
                    break;
                default:
                    framework.notes.add("unknown transformation kind '" + kind + "' - ignored");
            }
        }
        return framework;
    }

    public byte[] transform(String className, byte[] bytes) {
        for (OnyxClassTransformer transformer : chain) {
            try {
                bytes = transformer.transform(className, bytes);
                if (bytes == null) {
                    return null;
                }
            } catch (Throwable t) {
                LOG.error("transformer " + transformer.describe() + " failed for " + className, t);
                String message = String.valueOf(t.getMessage());
                if (message.contains("Unsupported class file major version")) {
                    LOG.warn("hint: ASM 9.7 supports class files up to Java 23 (v67). The mod was compiled with a"
                            + " newer class file version; transform skipped and original bytes kept."
                            + " Compile the mod with --release 21 or upgrade ASM in loader/libs/.");
                }
                return bytes; // keep original bytes on transformer failure
            }
        }
        return bytes;
    }

    public boolean isEmpty() {
        return chain.isEmpty();
    }

    public List<String> notes() {
        return new ArrayList<>(notes);
    }

    public String describe() {
        if (chain.isEmpty()) {
            return "no transformers";
        }
        List<String> names = new ArrayList<>();
        for (OnyxClassTransformer t : chain) {
            names.add(t.describe());
        }
        return String.join(" -> ", names);
    }
}
