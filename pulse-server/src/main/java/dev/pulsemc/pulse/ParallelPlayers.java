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

    private static final int MIN_PLAYERS = 64;
    private static final int SLICE = 16;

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

    private ParallelPlayers() {}
    static final java.util.concurrent.ConcurrentHashMap<String, LongAdder> WHY = new java.util.concurrent.ConcurrentHashMap<>();
    public static boolean no(String why, net.minecraft.world.entity.Entity e) {
        ServerPlayer p = (ServerPlayer) e;
        why += (p.isHurt() ? " hurt" : "") + (p.hurtTime > 0 ? " hurtTime" : "") + (p.onGround() ? "" : " air") + (p.getDeltaMovement().horizontalDistanceSqr() > 0 ? " moving" : "") + (p.getDeltaMovement().y > 0 ? " up" : "")
            + (p.getHealth() != p.lastHealthDebug() ? " health" : "") + (p.getFoodData().pulse$isSteady(p) ? "" : " food") + ((p.tickCount + p.getId()) % 20 == 0 ? " stats" : "");
        WHY.computeIfAbsent(why, k -> new LongAdder()).increment(); return false;
    }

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
        WHY.entrySet().stream().sorted((a, b) -> Long.compare(b.getValue().sum(), a.getValue().sum())).limit(14).forEach(e -> System.out.println("WHY " + e.getValue().sum() + " " + e.getKey())); WHY.clear();
        return share;
    }

    public static void tick(final List<ServerPlayer> online) {
        // Advancement criteria are checked all over the player tick and can run commands and loot tables.
        if (!ConfigManager.parallelPlayerTicks || broken || online.size() < MIN_PLAYERS || ConfigManager.advancementsEnabled) {
            return;
        }
        final int threads = ConfigManager.parallelPlayerThreads > 0 ? ConfigManager.parallelPlayerThreads
            : Math.clamp(Runtime.getRuntime().availableProcessors() / 3, 1, 4);
        if (threads < 2) {
            return;
        }
        if (pool == null || poolSize != threads) {
            if (pool != null) {
                pool.shutdown();
            }
            pool = Executors.newFixedThreadPool(threads - 1, task -> new Worker(task, "Pulse Player Worker #" + WORKER_ID.incrementAndGet()));
            poolSize = threads;
        }

        final ServerPlayer[] players = online.toArray(new ServerPlayer[0]);
        total += players.length;
        final int slices = (players.length + SLICE - 1) / SLICE;
        @SuppressWarnings("unchecked")
        final List<Runnable>[] deferred = new List[slices];
        final AtomicInteger next = new AtomicInteger();
        final Runnable work = () -> {
            int slice;
            while ((slice = next.getAndIncrement()) < slices) {
                final List<Runnable> queue = deferred[slice] = new ArrayList<>();
                if (Thread.currentThread() instanceof Worker worker) {
                    worker.deferred = queue;
                } else {
                    mainDeferred = queue;
                }
                int quiet = 0;
                for (int i = slice * SLICE, to = Math.min(players.length, i + SLICE); i < to; ++i) {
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
            }
        };

        final List<Future<?>> futures = new ArrayList<>(threads - 1);
        phase = true;
        try {
            for (int i = 1; i < threads; ++i) {
                futures.add(pool.submit(work));
            }
            work.run();
            for (final Future<?> future : futures) {
                future.get();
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
