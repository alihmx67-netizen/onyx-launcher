package net.onyx.loader.api;

import java.nio.file.Path;

/** Writable configuration directory for a single mod. */
public final class ConfigDir {

    private final Path root;

    public ConfigDir(Path root) {
        this.root = root == null ? java.nio.file.Paths.get(".") : root;
    }

    /** Directory root ({@code <config>/<modid>}). */
    public Path root() {
        return root;
    }

    /** Resolve a file inside this config dir. */
    public Path file(String name) {
        return root.resolve(name);
    }

    @Override
    public String toString() {
        return root.toString();
    }
}
