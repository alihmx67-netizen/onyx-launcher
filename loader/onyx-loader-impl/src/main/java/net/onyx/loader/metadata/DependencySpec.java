package net.onyx.loader.metadata;

/** A single dependency declaration from {@code dependencies.*}. */
public final class DependencySpec {

    public final String id;
    public final String version; // may be null/empty -> any version

    public DependencySpec(String id, String version) {
        this.id = id;
        this.version = version;
    }

    public boolean anyVersion() {
        return version == null || version.trim().isEmpty();
    }

    @Override
    public String toString() {
        return anyVersion() ? id : id + " " + version;
    }
}
