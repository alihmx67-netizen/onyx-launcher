package net.onyx.loader.transform;

import net.onyx.loader.api.OnyxLogger;

/**
 * Fallback transformer without ASM: scans the class file header
 * (magic, version, access flags) and logs the information, returning the
 * bytes untouched. Used by the {@code classinfo} transformation kind.
 */
public final class ClassInfoScannerTransformer implements OnyxClassTransformer {

    private static final OnyxLogger LOG = OnyxLogger.get("onyx-transform");
    private final String spec;

    public ClassInfoScannerTransformer(String spec) {
        this.spec = spec == null ? "*" : spec;
    }

    @Override
    public byte[] transform(String className, byte[] bytes) {
        if (bytes == null || bytes.length < 10) {
            return bytes;
        }
        int magic = ((bytes[0] & 0xFF) << 24) | ((bytes[1] & 0xFF) << 16)
                | ((bytes[2] & 0xFF) << 8) | (bytes[3] & 0xFF);
        if (magic != 0xCAFEBABE) {
            return bytes;
        }
        int minor = ((bytes[4] & 0xFF) << 8) | (bytes[5] & 0xFF);
        int major = ((bytes[6] & 0xFF) << 8) | (bytes[7] & 0xFF);
        int access = ((bytes[8] & 0xFF) << 8) | (bytes[9] & 0xFF);
        LOG.debug("[classinfo] " + className + " version " + major + "." + minor
                + " access 0x" + Integer.toHexString(access) + " (rule: " + spec + ")");
        return bytes; // scanner never modifies bytecode
    }

    @Override
    public String describe() {
        return "ClassInfoScannerTransformer(rule=" + spec + ", no-ASM scanner)";
    }
}
