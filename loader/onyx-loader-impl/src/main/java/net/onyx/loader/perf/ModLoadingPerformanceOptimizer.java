package net.onyx.loader.perf;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * System 23 - ModLoadingPerformanceOptimizer.
 *
 * <p>Provides parallel jar scanning, tracks cache hit/miss and jar read
 * counters, and collects per-stage timings that end up in the diagnostics
 * report.</p>
 */
public final class ModLoadingPerformanceOptimizer {

    /** One measured stage. */
    public static final class StageTiming {
        public final String stage;
        public final long millis;
        public final String note;

        StageTiming(String stage, long millis, String note) {
            this.stage = stage;
            this.millis = millis;
            this.note = note;
        }
    }

    private final List<StageTiming> timings = new ArrayList<>();
    private final List<String> notes = new ArrayList<>();
    public int cacheHits;
    public int cacheMisses;
    public int jarsRead;

    /** Runs a function over all inputs in parallel, preserving input order. */
    public <T, R> List<R> parallelMap(List<T> input, java.util.function.Function<T, R> fn) {
        if (input.isEmpty()) {
            return new ArrayList<>();
        }
        int threads = Math.min(4, Math.max(2, Runtime.getRuntime().availableProcessors() - 1));
        if (input.size() == 1 || threads < 2) {
            List<R> out = new ArrayList<>();
            for (T t : input) {
                out.add(fn.apply(t));
            }
            return out;
        }
        ExecutorService pool = Executors.newFixedThreadPool(threads, r -> {
            Thread t = new Thread(r, "onyx-scan");
            t.setDaemon(true);
            return t;
        });
        try {
            List<Callable<R>> tasks = new ArrayList<>();
            for (T t : input) {
                tasks.add(() -> fn.apply(t));
            }
            List<R> out = new ArrayList<>();
            for (Future<R> f : pool.invokeAll(tasks)) {
                out.add(f.get());
            }
            return out;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("parallel scan interrupted", e);
        } catch (java.util.concurrent.ExecutionException e) {
            throw new IllegalStateException("parallel scan failed: " + e.getCause(), e.getCause());
        } finally {
            pool.shutdownNow();
        }
    }

    /** Measures one stage. */
    public void measure(String stage, String note, Runnable body) {
        long start = System.nanoTime();
        try {
            body.run();
        } finally {
            long millis = (System.nanoTime() - start) / 1_000_000L;
            synchronized (timings) {
                timings.add(new StageTiming(stage, millis, note));
            }
        }
    }

    public void note(String note) {
        synchronized (notes) {
            notes.add(note);
        }
    }

    public List<StageTiming> timings() {
        synchronized (timings) {
            return new ArrayList<>(timings);
        }
    }

    public List<String> notes() {
        synchronized (notes) {
            return new ArrayList<>(notes);
        }
    }

    public String report() {
        StringBuilder sb = new StringBuilder("performance report:\n");
        for (StageTiming t : timings()) {
            sb.append(String.format("  %-28s %6d ms  %s%n", t.stage, t.millis, t.note));
        }
        sb.append("  cache: ").append(cacheHits).append(" hits / ").append(cacheMisses)
                .append(" misses, jars read: ").append(jarsRead).append('\n');
        return sb.toString();
    }
}
