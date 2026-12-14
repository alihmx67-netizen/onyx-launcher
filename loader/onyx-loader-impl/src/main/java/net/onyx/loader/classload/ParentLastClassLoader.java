package net.onyx.loader.classload;

import java.net.URL;

/**
 * Parent-last class loader that assembles the game classpath (from
 * {@code onyx.gameClasspath}) and loads the game main class.
 * Used by {@code OnyxLoaderBootstrap} to hand control to the game inside the
 * loader's own classloading architecture.
 */
public final class ParentLastClassLoader extends ModClassLoader {

    public ParentLastClassLoader(String name, URL[] urls, ClassLoader parent, PackageOwnerRegistry owner) {
        super(name, urls, parent, owner, null);
    }
}
