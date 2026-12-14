package net.onyx.loader.classload;

import net.onyx.loader.transform.ClassTransformationFramework;

import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * System 6 - ClassLoadingArchitecture.
 *
 * <p>Per-mod {@link URLClassLoader} with <b>parent-last</b> delegation: the
 * mod's own jar (and its nested jars) are searched first, then the parent.
 * Reserved packages can only come from the parent loader:</p>
 * <ul>
 *   <li>{@code net.minecraft.*} and {@code com.mojang.*} - game internals</li>
 *   <li>{@code net.onyx.*} - loader/API classes must stay a single identity</li>
 *   <li>JDK internals ({@code java.*}, {@code javax.*}, {@code jdk.*},
 *       {@code sun.*}, {@code com.sun.*}, DOM/SAX)</li>
 * </ul>
 */
public class ModClassLoader extends URLClassLoader {

    static {
        ClassLoader.registerAsParallelCapable();
    }

    /** Packages that are never served from a mod jar. */
    public static final String[] PARENT_ONLY_PREFIXES = {
            "java.", "javax.", "jdk.", "sun.", "com.sun.",
            "org.w3c.dom.", "org.xml.sax.",
            "net.minecraft.", "com.mojang.", "net.onyx."
    };

    private final String modId;
    private final PackageOwnerRegistry packageOwner;
    private final ClassTransformationFramework transformations;
    private final Map<Path, JarFile> jarCache = new HashMap<>();

    public ModClassLoader(String modId, URL[] urls, ClassLoader parent,
                          PackageOwnerRegistry packageOwner, ClassTransformationFramework transformations) {
        super(urls, parent);
        this.modId = modId;
        this.packageOwner = packageOwner;
        this.transformations = transformations;
    }

    public String modId() {
        return modId;
    }

    public static boolean isParentOnly(String className) {
        for (String prefix : PARENT_ONLY_PREFIXES) {
            if (className.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
        synchronized (getClassLoadingLock(name)) {
            Class<?> c = findLoadedClass(name);
            if (c == null) {
                if (name.startsWith("[")) {
                    c = loadArrayClass(name, resolve);
                } else if (isParentOnly(name)) {
                    try {
                        c = getParent().loadClass(name);
                    } catch (ClassNotFoundException e) {
                        throw new ClassNotFoundException("Class '" + name + "' is in a reserved package"
                                + " and can only be loaded from the parent loader (mod '" + modId + "')", e);
                    }
                } else {
                    try {
                        c = findClass(name);
                    } catch (ClassNotFoundException e) {
                        c = getParent().loadClass(name);
                    }
                }
            }
            if (resolve) {
                resolveClass(c);
            }
            return c;
        }
    }

    private Class<?> loadArrayClass(String name, boolean resolve) throws ClassNotFoundException {
        int dims = 0;
        while (dims < name.length() && name.charAt(dims) == '[') {
            dims++;
        }
        char tag = name.charAt(dims);
        Class<?> element;
        if (tag == 'L') {
            element = loadClass(name.substring(dims + 1, name.length() - 1), false);
        } else {
            element = primitiveFor(tag);
            if (element == null) {
                throw new ClassNotFoundException("invalid array descriptor: " + name);
            }
        }
        Class<?> result = element;
        for (int i = 0; i < dims; i++) {
            // Class.arrayType() is Java 12+; construct the array class by name for Java 8.
            String arrayName;
            if (result.isArray()) {
                arrayName = "[" + result.getName();
            } else if (result == boolean.class) {
                arrayName = "[Z";
            } else if (result == byte.class) {
                arrayName = "[B";
            } else if (result == char.class) {
                arrayName = "[C";
            } else if (result == short.class) {
                arrayName = "[S";
            } else if (result == int.class) {
                arrayName = "[I";
            } else if (result == long.class) {
                arrayName = "[J";
            } else if (result == float.class) {
                arrayName = "[F";
            } else if (result == double.class) {
                arrayName = "[D";
            } else {
                arrayName = "[L" + result.getName() + ";";
            }
            try {
                result = Class.forName(arrayName, false, this);
            } catch (ClassNotFoundException e) {
                throw new NoClassDefFoundError(e.getMessage());
            }
        }
        if (resolve) {
            resolveClass(result);
        }
        return result;
    }

    private static Class<?> primitiveFor(char tag) {
        switch (tag) {
            case 'Z': return boolean.class;
            case 'B': return byte.class;
            case 'C': return char.class;
            case 'S': return short.class;
            case 'I': return int.class;
            case 'J': return long.class;
            case 'F': return float.class;
            case 'D': return double.class;
            default: return null;
        }
    }

    @Override
    protected Class<?> findClass(String name) throws ClassNotFoundException {
        String resource = name.replace('.', '/') + ".class";
        byte[] bytes = readResourceBytes(resource);
        if (bytes == null) {
            throw new ClassNotFoundException(name + " not found in classpath of mod '" + modId + "'");
        }
        if (transformations != null) {
            bytes = transformations.transform(name, bytes);
            if (bytes == null) {
                throw new ClassNotFoundException(name + " was dropped by the transformer chain of '" + modId + "'");
            }
        }
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            String pkgName = name.substring(0, dot);
            if (getPackage(pkgName) == null) {
                packageOwner.claim(modId, pkgName);
                try {
                    definePackage(pkgName, null, null, null, null, null, null, null);
                } catch (IllegalArgumentException alreadyDefined) {
                    // raced or parent-defined; safe to ignore
                }
            }
        }
        return defineClass(name, bytes, 0, bytes.length);
    }

    @Override
    public URL getResource(String name) {
        URL own = findResource(name);
        return own != null ? own : getParent().getResource(name);
    }

    @Override
    public Enumeration<URL> getResources(String name) throws IOException {
        List<URL> all = new ArrayList<>();
        Enumeration<URL> own = findResources(name);
        while (own.hasMoreElements()) {
            all.add(own.nextElement());
        }
        if (getParent() != null) {
            Enumeration<URL> parent = getParent().getResources(name);
            while (parent.hasMoreElements()) {
                URL url = parent.nextElement();
                if (!all.contains(url)) {
                    all.add(url);
                }
            }
        }
        return Collections.enumeration(all);
    }

    /** Reads a class resource from this loader's own URLs (jars and directories). */
    private byte[] readResourceBytes(String resource) {
        for (URL url : getURLs()) {
            if (!"file".equals(url.getProtocol())) {
                continue;
            }
            try {
                Path path = Paths.get(url.toURI());
                if (Files.isDirectory(path)) {
                    Path file = path.resolve(resource);
                    if (Files.exists(file)) {
                        return Files.readAllBytes(file);
                    }
                } else {
                    JarFile jarFile = jarFor(path);
                    if (jarFile == null) {
                        continue;
                    }
                    JarEntry entry = jarFile.getJarEntry(resource);
                    if (entry != null) {
                        try (InputStream in = jarFile.getInputStream(entry)) {
                            // InputStream.readAllBytes() is Java 9+; manual loop for Java 8.
                            java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
                            byte[] chunk = new byte[8192];
                            int n;
                            while ((n = in.read(chunk)) != -1) {
                                buffer.write(chunk, 0, n);
                            }
                            return buffer.toByteArray();
                        }
                    }
                }
            } catch (Exception e) {
                // try next URL
            }
        }
        return null;
    }

    private JarFile jarFor(Path path) throws IOException {
        synchronized (jarCache) {
            JarFile jarFile = jarCache.get(path);
            if (jarFile == null) {
                jarFile = new JarFile(path.toFile());
                jarCache.put(path, jarFile);
            }
            return jarFile;
        }
    }

    @Override
    public void close() throws IOException {
        synchronized (jarCache) {
            for (JarFile jarFile : jarCache.values()) {
                try {
                    jarFile.close();
                } catch (IOException ignored) {
                    // best effort
                }
            }
            jarCache.clear();
        }
        super.close();
    }
}
