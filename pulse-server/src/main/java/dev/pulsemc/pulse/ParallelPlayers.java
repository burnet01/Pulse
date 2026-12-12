package dev.pulsemc.pulse;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Parallel player ticks (opt-in): ticks the players of one world on several threads while the main thread takes part
 * and waits.
 * <p>
 * Only "quiet" ticks run here: the player stands or walks on plain blocks and nothing is about to happen to them (see
 * {@link ServerPlayer#pulse$canTickQuietly()}). Such a tick only changes that player's own fields, and nothing else in
 * the world changes meanwhile. Whatever turns up that reaches further (damage, pickups, pose and equipment changes,
 * slot updates) is queued with {@link #defer} and runs on the main thread right after, in player order. Every other
 * player ticks on the main thread as usual.
 * <p>
 * So plugins never see an event on a worker. Workers are deliberately not tick threads: Paper's own checks throw if one
 * fires an event or moves an entity. If that ever happens, the feature reports it and turns itself off.
 */
public final class ParallelPlayers {

    private static final int MIN_PLAYERS = 32;
    private static final int PLAYERS_PER_WORKER = 16;

    private static final class Worker extends Thread {
        private List<Runnable> deferred;

        private Worker(final Runnable task, final String name) {
            super(task, name);
            this.setDaemon(true);
            this.setPriority(Thread.NORM_PRIORITY + 1);
        }
    }

    private static final AtomicInteger WORKER_ID = new AtomicInteger();
    private static final LongAdder QUIET = new LongAdder();
    private static long total;
    private static volatile boolean phase;
    private static volatile boolean broken;
    private static List<Runnable> mainDeferred;
    private static ExecutorService pool;
    private static int poolSize;
    private static TickBatch tickBatch;

    private ParallelPlayers() {}

    /** True on a thread that is ticking players in parallel right now. */
    public static boolean active() {
        return phase && (Thread.currentThread() instanceof Worker || MinecraftServer.getServer().isSameThread());
    }

    /** Queues the action for the main thread if players are ticking in parallel; otherwise the caller runs it. */
    public static boolean defer(final ServerPlayer player, final Runnable action) {
        if (!active()) {
            return false;
        }
        final List<Runnable> queue = Thread.currentThread() instanceof Worker worker ? worker.deferred : mainDeferred;
        queue.add(() -> {
            if (!player.isRemoved()) {
                action.run();
            }
        });
        return true;
    }

    /** Share of player ticks that ran in parallel since the last call, 0 to 1. Main thread only. */
    public static double takeQuietShare() {
        final long quiet = QUIET.sumThenReset();
        final double share = total == 0L ? 0.0 : (double) quiet / total;
        total = 0L;
        return share;
    }

    public static void tick(final List<ServerPlayer> online) {
        // Advancement criteria are checked all over the player tick and can run commands and loot tables.
        if (!ConfigManager.parallelPlayerTicks || broken || online.size() < MIN_PLAYERS || ConfigManager.advancementsEnabled) {
            return;
        }
        final int capacity = ConfigManager.parallelPlayerThreads > 0 ? ConfigManager.parallelPlayerThreads
            : Math.clamp(Runtime.getRuntime().availableProcessors() / 2, 1, 8); // more than 8 gain nothing with 1000 players
        // Keep the pool across joins and quits. Only wake workers with enough players to amortize a handoff.
        final int threads = Math.min(capacity, Math.ceilDiv(online.size(), PLAYERS_PER_WORKER));
        if (threads < 2) {
            return;
        }
        if (pool == null || poolSize != capacity) {
            if (pool != null) {
                pool.shutdown();
            }
            pool = Executors.newFixedThreadPool(capacity - 1, task -> new Worker(task, "Pulse Player Worker #" + WORKER_ID.incrementAndGet()));
            poolSize = capacity;
            tickBatch = new TickBatch(capacity - 1);
        }

        final ServerPlayer[] players = online.toArray(new ServerPlayer[0]);
        total += players.length;
        // Leave several claims per participant so one batch of busy players cannot stall the whole phase.
        final int batch = Math.clamp(Math.ceilDiv(players.length, threads * 4), 4, 16);
        final int slices = Math.ceilDiv(players.length, batch);
        @SuppressWarnings("unchecked")
        final List<Runnable>[] deferred = new List[slices];
        final java.util.function.IntConsumer runSlice = slice -> {
            final List<Runnable> queue = deferred[slice] = new ArrayList<>();
            if (Thread.currentThread() instanceof Worker worker) {
                worker.deferred = queue;
            } else {
                mainDeferred = queue;
            }
            int quiet = 0;
            for (int i = slice * batch, to = Math.min(players.length, i + batch); i < to; ++i) {
                final ServerPlayer player = players[i];
                try {
                    if (player.connection != null && player.connection.player == player && player.connection.pulse$tickQuietly()) {
                        ++quiet;
                    }
                } catch (final Throwable failure) {
                    if (!broken) {
                        broken = true;
                        MinecraftServer.LOGGER.error("Ticking {} in parallel failed. Parallel player ticks are now off until the server restarts."
                            + " Please report this to Pulse.", player.getScoreboardName(), failure);
                    }
                }
            }
            QUIET.add(quiet);
        };

        phase = true;
        try {
            if (ConfigManager.joinTickSlices) {
                tickBatch.run(pool, threads - 1, slices, runSlice);
            } else {
                final AtomicInteger next = new AtomicInteger();
                final Runnable work = () -> {
                    int slice;
                    while ((slice = next.getAndIncrement()) < slices) runSlice.accept(slice);
                };
                final List<Future<?>> futures = new ArrayList<>(threads - 1);
                for (int i = 1; i < threads; ++i) futures.add(pool.submit(work));
                work.run();
                for (final Future<?> future : futures) future.get();
            }
        } catch (final Exception failure) {
            throw new IllegalStateException("Ticking players in parallel failed", failure);
        } finally {
            phase = false;
            mainDeferred = null;
        }
        for (final List<Runnable> queue : deferred) {
            for (final Runnable action : queue) {
                action.run();
            }
        }
    }
}
