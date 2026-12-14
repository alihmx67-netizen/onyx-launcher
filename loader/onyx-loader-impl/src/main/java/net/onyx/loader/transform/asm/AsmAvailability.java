package net.onyx.loader.transform.asm;

/** Reflective ASM availability probe (no compile-time dependency here). */
public final class AsmAvailability {

    private AsmAvailability() {
    }

    public static boolean available() {
        try {
            Class.forName("org.objectweb.asm.tree.ClassNode", false, AsmAvailability.class.getClassLoader());
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
}
