package net.onyx.loader.registry;

import net.onyx.loader.ModContainer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

/**
 * System 14 - ModRegistrySystem: registry of loaded mods (id -&gt; ModContainer)
 * with query, counter and a read/write lock.
 */
public final class ModRegistrySystem {

    private final ReadWriteLock lock = new ReentrantReadWriteLock();
    private final Map<String, ModContainer> mods = new LinkedHashMap<>();

    public void register(ModContainer container) {
        if (container == null || container.id == null) {
            throw new IllegalArgumentException("container and id are required");
        }
        lock.writeLock().lock();
        try {
            ModContainer previous = mods.putIfAbsent(container.id, container);
            if (previous != null) {
                throw new IllegalStateException("mod id already registered: " + container.id);
            }
        } finally {
            lock.writeLock().unlock();
        }
    }

    public ModContainer get(String id) {
        lock.readLock().lock();
        try {
            return mods.get(id);
        } finally {
            lock.readLock().unlock();
        }
    }

    public boolean contains(String id) {
        lock.readLock().lock();
        try {
            return mods.containsKey(id);
        } finally {
            lock.readLock().unlock();
        }
    }

    public List<ModContainer> all() {
        lock.readLock().lock();
        try {
            return new ArrayList<>(mods.values());
        } finally {
            lock.readLock().unlock();
        }
    }

    public int count() {
        lock.readLock().lock();
        try {
            return mods.size();
        } finally {
            lock.readLock().unlock();
        }
    }
}
