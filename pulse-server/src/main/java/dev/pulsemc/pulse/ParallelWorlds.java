package dev.pulsemc.pulse;

import ca.spottedleaf.moonrise.common.util.TickThread;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

/**
 * Parallel world ticking (opt-in): every world ticks on its own thread and the main thread waits for all of them,
 * so a tick costs about as much as the busiest world instead of the sum of all worlds.
 * <p>
 * Rules that keep it safe:
 * <ul>
 *   <li>Workers are Paper tick threads; each one only touches its own world.</li>
 *   <li>Anything that moves an entity or player to another world during the parallel phase (portals, plugin
 *       teleports from world events) is queued and runs on the main thread right after all worlds finished.</li>
 *   <li>A player's network buffer is only used by the thread of the world that player is in; any other thread
 *       sends through the thread-safe direct path.</li>
 *   <li>Packet processing, the Bukkit scheduler, joins and quits, and autosave stay on
 *       the main thread, before or after the parallel phase.</li>
 * </ul>
 * Plugins that share data between worlds without synchronization can still misbehave, which is why this is opt-in.
 */
public final class ParallelWorlds {

    private static volatile boolean phase;
    private static volatile boolean playerPhase;
    private static final ConcurrentLinkedQueue<Runnable> DEFERRED = new ConcurrentLinkedQueue<>();
    private static final Map<ServerLevel, ExecutorService> EXECUTORS = new ConcurrentHashMap<>();
    private static Semaphore permits;
    private static int permitCount;

    private ParallelWorlds() {}

    /** True while worlds are ticking in parallel. */
    public static boolean inParallelPhase() {
        return phase;
    }

    public static boolean inParallelPlayerPhase() {
        return playerPhase;
    }

    /** Whether a move from one world to another must be deferred until all worlds finished ticking. */
    public static boolean mustDefer(final Object fromLevel, final Object toLevel) {
        return phase && fromLevel != toLevel && !MinecraftServer.getServer().isSameThread();
    }

    public static void defer(final Runnable action) {
        DEFERRED.add(action);
    }

    /**
     * Whether the current thread may use the player's buffered (single-threaded) send path: the main thread outside
     * the parallel phase, or the tick thread of the player's own world during it.
     */
    public static boolean ownsConnection(final ServerCommonPacketListenerImpl listener) {
        if (!phase) {
            return TickThread.isTickThread();
        }
        return listener instanceof ServerGamePacketListenerImpl game && game.player != null
            && game.player.level() instanceof ServerLevel level && level.pulse$tickThread == Thread.currentThread();
    }

    /** Same as {@link #ownsConnection} for the connection outbox: main thread, or the player's world thread. */
    public static boolean ownsOutbox(final ServerPlayer player) {
        if (!phase) {
            return MinecraftServer.getServer().isSameThread();
        }
        return player != null && player.level() instanceof ServerLevel level && level.pulse$tickThread == Thread.currentThread();
    }

    /** Ticks all worlds in parallel and waits for them; then runs deferred cross-world actions on the main thread. */
    public static void tickLevels(final List<ServerLevel> levels, final BooleanSupplier hasTimeLeft) throws Throwable {
        runOnLevels(levels, level -> level.tick(hasTimeLeft));
    }

    public static void tickPlayers(final List<ServerLevel> levels) throws Throwable {
        final List<ServerLevel> occupiedLevels = new ArrayList<>(levels.size());
        for (final ServerLevel level : levels) {
            if (!level.players().isEmpty()) {
                occupiedLevels.add(level);
            }
        }
        if (occupiedLevels.size() < 2) {
            return;
        }
        playerPhase = true;
        try {
            runOnLevels(occupiedLevels, level -> {
                for (final ServerPlayer player : List.copyOf(level.players())) {
                    final ServerGamePacketListenerImpl connection = player.connection;
                    if (player.level() == level && connection != null && connection.player == player) {
                        connection.pulse$tickPlayerOnWorldThread();
                    }
                }
            });
        } finally {
            playerPhase = false;
        }
    }

    private static void runOnLevels(final List<ServerLevel> levels, final Consumer<ServerLevel> action) throws Throwable {
        final int wanted = ConfigManager.parallelWorldThreads <= 0 ? levels.size() : ConfigManager.parallelWorldThreads;
        if (permits == null || permitCount != wanted) {
            permitCount = wanted;
            permits = new Semaphore(wanted);
        }
        final Semaphore semaphore = permits;
        final List<Future<?>> futures = new ArrayList<>(levels.size());
        phase = true;
        try {
            for (final ServerLevel level : levels) {
                futures.add(executorFor(level).submit(() -> {
                    semaphore.acquireUninterruptibly();
                    level.pulse$tickThread = Thread.currentThread();
                    try {
                        action.accept(level);
                    } finally {
                        semaphore.release();
                    }
                    return null;
                }));
            }
            Throwable failure = null;
            for (final Future<?> future : futures) {
                try {
                    future.get();
                } catch (final ExecutionException exception) {
                    if (failure == null) {
                        failure = exception.getCause();
                    }
                }
            }
            if (failure != null) {
                throw failure;
            }
        } finally {
            phase = false;
        }
        Runnable deferred;
        while ((deferred = DEFERRED.poll()) != null) {
            try {
                deferred.run();
            } catch (final Throwable throwable) {
                MinecraftServer.LOGGER.error("Deferred cross-world action failed", throwable);
            }
        }
    }

    private static ExecutorService executorFor(final ServerLevel level) {
        return EXECUTORS.computeIfAbsent(level, key -> Executors.newSingleThreadExecutor(runnable -> {
            final TickThread thread = new TickThread(runnable, "Pulse World Ticker - " + key.getWorld().getName());
            thread.setDaemon(true);
            thread.setPriority(Thread.NORM_PRIORITY + 1);
            return thread;
        }));
    }

    /** Called when a world unloads. */
    public static void removeLevel(final ServerLevel level) {
        final ExecutorService executor = EXECUTORS.remove(level);
        if (executor != null) {
            executor.shutdown();
        }
    }
}
