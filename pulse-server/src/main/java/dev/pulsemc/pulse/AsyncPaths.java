package dev.pulsemc.pulse;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * Async pathfinding: mob path searches (A*) run on worker threads. The search only reads a snapshot region built on
 * the tick thread; the finished path is applied by the mob's navigation on its next tick.
 */
public final class AsyncPaths {

    private static final ThreadLocal<Boolean> WORKER = ThreadLocal.withInitial(() -> Boolean.FALSE);
    private static volatile ExecutorService executor;
    private static int executorThreads;

    private AsyncPaths() {}

    /** True on a path worker thread (shared caches must not be used there). */
    public static boolean isWorker() {
        return WORKER.get();
    }

    public static <T> CompletableFuture<T> submit(final Supplier<T> job) {
        return CompletableFuture.supplyAsync(job, executor());
    }

    private static ExecutorService executor() {
        final int wanted = ConfigManager.asyncPathThreads > 0 ? ConfigManager.asyncPathThreads
            : Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 3));
        ExecutorService current = executor;
        if (current == null || executorThreads != wanted) {
            synchronized (AsyncPaths.class) {
                current = executor;
                if (current == null || executorThreads != wanted) {
                    if (current != null) {
                        current.shutdown();
                    }
                    final AtomicInteger id = new AtomicInteger();
                    current = Executors.newFixedThreadPool(wanted, runnable -> {
                        final Thread thread = new Thread(() -> {
                            WORKER.set(Boolean.TRUE);
                            runnable.run();
                        }, "Pulse Pathfinder #" + id.incrementAndGet());
                        thread.setDaemon(true);
                        return thread;
                    });
                    executorThreads = wanted;
                    executor = current;
                }
            }
        }
        return current;
    }
}
