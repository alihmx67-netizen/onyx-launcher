package net.onyx.loader.mapping;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** HashMap-backed {@link MappingSet} built by the Tiny v2 reader. */
public final class SimpleMappingSet implements MappingSet {

    private final String sourceNamespace;
    private final String targetNamespace;
    private final Map<String, String> classes = new HashMap<>();
    private final Map<String, String> fields = new HashMap<>();   // owner#name -> name
    private final Map<String, String> methods = new HashMap<>();  // owner#name(desc) -> name

    public SimpleMappingSet(String sourceNamespace, String targetNamespace) {
        this.sourceNamespace = sourceNamespace;
        this.targetNamespace = targetNamespace;
    }

    public void putClass(String from, String to) {
        classes.put(from, to);
    }

    public void putField(String ownerInternal, String from, String to) {
        fields.put(ownerInternal + "#" + from, to);
    }

    public void putMethod(String ownerInternal, String from, String to) {
        methods.put(ownerInternal + "#" + from, to);
    }

    public List<String> classEntries() {
        return new ArrayList<>(classes.keySet());
    }

    @Override
    public String sourceNamespace() {
        return sourceNamespace;
    }

    @Override
    public String targetNamespace() {
        return targetNamespace;
    }

    @Override
    public String mapClass(String internalClassName) {
        return classes.getOrDefault(internalClassName, internalClassName);
    }

    @Override
    public String mapField(String ownerInternalName, String fieldName) {
        return fields.getOrDefault(ownerInternalName + "#" + fieldName, fieldName);
    }

    @Override
    public String mapMethod(String ownerInternalName, String methodName, String descriptor) {
        return methods.getOrDefault(ownerInternalName + "#" + methodName + "(" + descriptor + ")",
                methods.getOrDefault(ownerInternalName + "#" + methodName, methodName));
    }

    @Override
    public boolean isIdentity() {
        return classes.isEmpty() && fields.isEmpty() && methods.isEmpty();
    }

    @Override
    public String describe() {
        return sourceNamespace + "->" + targetNamespace
                + " (" + classes.size() + " classes, " + fields.size() + " fields, " + methods.size() + " methods)";
    }
}
