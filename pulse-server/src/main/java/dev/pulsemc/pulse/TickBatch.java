package dev.pulsemc.pulse;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntConsumer;

/** A pool's helpers may start late. Only a successful slice claim grants access to tick state. */
public final class TickBatch {
    private final Semaphore helpers;

    public TickBatch(int workerCount) {
        this.helpers = new Semaphore(workerCount);
    }

    public void run(Executor pool, int workers, int slices, IntConsumer action) {
        final AtomicInteger next = new AtomicInteger();
        final CountDownLatch done = new CountDownLatch(slices);
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Runnable drain = () -> {
            int slice;
            while ((slice = next.getAndIncrement()) < slices) {
                try {
                    action.accept(slice);
                } catch (Throwable thrown) {
                    failure.compareAndSet(null, thrown);
                } finally {
                    done.countDown();
                }
            }
        };
        final Runnable helper = () -> {
            try {
                drain.run();
            } finally {
                this.helpers.release();
            }
        };
        // Bound queued wakeups even when a worker is descheduled for several ticks.
        for (int i = 0; i < workers && next.get() < slices && this.helpers.tryAcquire(); ++i) {
            try {
                pool.execute(helper);
            } catch (RejectedExecutionException rejected) {
                this.helpers.release();
                break;
            } catch (Throwable thrown) {
                this.helpers.release();
                failure.compareAndSet(null, thrown);
                break;
            }
        }
        drain.run();
        // A claimed slice must finish before the next phase can mutate its inputs.
        boolean interrupted = false;
        for (;;) {
            try {
                done.await();
                break;
            } catch (InterruptedException ignored) {
                interrupted = true;
            }
        }
        if (interrupted) Thread.currentThread().interrupt();
        if (failure.get() != null) throw new IllegalStateException("Tick batch failed", failure.get());
    }
}
