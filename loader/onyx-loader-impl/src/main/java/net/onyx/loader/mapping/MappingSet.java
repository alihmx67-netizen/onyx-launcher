package net.onyx.loader.mapping;

/**
 * System 17 - a bidirectional-ish name mapping between two namespaces.
 * Names use the "internal" form ({@code net/minecraft/Foo}) for classes and
 * dotted owner names for members.
 */
public interface MappingSet {

    String sourceNamespace();

    String targetNamespace();

    String mapClass(String internalClassName);

    String mapField(String ownerInternalName, String fieldName);

    String mapMethod(String ownerInternalName, String methodName, String descriptor);

    boolean isIdentity();

    String describe();
}
