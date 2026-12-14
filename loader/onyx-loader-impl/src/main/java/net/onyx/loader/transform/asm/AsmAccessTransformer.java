package net.onyx.loader.transform.asm;

import net.onyx.loader.transform.OnyxClassTransformer;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.ArrayList;
import java.util.List;

/**
 * AccessTransformer based on ASM 9.7 (asm-tree).
 *
 * <p>Rules (from {@code transformations.access}):
 * <ul>
 *   <li>{@code com/example/Foo} - make the class public and remove final</li>
 *   <li>{@code com/example/Foo#member} - make the matching field(s)/method(s)
 *       public and remove final/private/protected</li>
 * </ul>
 * Only access flags are rewritten; class files are round-tripped through
 * ASM ({@code ClassReader -> ClassNode -> ClassWriter}), never hand-crafted.</p>
 */
public final class AsmAccessTransformer implements OnyxClassTransformer {

    private final List<String> rules;

    public AsmAccessTransformer(List<String> rules) {
        this.rules = new ArrayList<>();
        if (rules != null) {
            for (String rule : rules) {
                if (rule != null && !rule.trim().isEmpty()) {
                    this.rules.add(rule.trim());
                }
            }
        }
    }

    @Override
    public byte[] transform(String className, byte[] bytes) {
        String internal = className.replace('.', '/');
        List<String> applicable = new ArrayList<>();
        for (String rule : rules) {
            String cls = rule.indexOf('#') >= 0 ? rule.substring(0, rule.indexOf('#')) : rule;
            if (cls.replace('.', '/').equals(internal)) {
                applicable.add(rule);
            }
        }
        if (applicable.isEmpty()) {
            return bytes;
        }
        ClassReader reader = new ClassReader(bytes);
        ClassNode node = new ClassNode();
        reader.accept(node, 0);
        boolean changed = false;
        for (String rule : applicable) {
            int hash = rule.indexOf('#');
            if (hash < 0) {
                node.access = publicize(node.access);
                changed = true;
            } else {
                String member = rule.substring(hash + 1);
                for (FieldNode field : node.fields) {
                    if (field.name.equals(member)) {
                        field.access = publicize(field.access);
                        changed = true;
                    }
                }
                for (MethodNode method : node.methods) {
                    if (method.name.equals(member)) {
                        method.access = publicize(method.access);
                        changed = true;
                    }
                }
            }
        }
        if (!changed) {
            return bytes;
        }
        ClassWriter writer = new ClassWriter(0);
        node.accept(writer);
        return writer.toByteArray();
    }

    private static int publicize(int access) {
        return (access & ~(Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED | Opcodes.ACC_FINAL)) | Opcodes.ACC_PUBLIC;
    }

    @Override
    public String describe() {
        return "AsmAccessTransformer(" + rules.size() + " rule(s), ASM 9.7)";
    }
}
