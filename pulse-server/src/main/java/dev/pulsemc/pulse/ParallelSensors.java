package dev.pulsemc.pulse;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.sensing.*;

/**
 * Parallel sensor phase (opt-in): before entities tick, the mob-AI sensors that are due this tick (nearest entities,
 * players, items, line-of-sight checks) run on a thread pool while the world thread waits. During the phase nothing
 * else changes the world; each sensor only writes its own mob's brain memories. Only sensors known to be read-only
 * against the world are run early; the rest (POI, block searches, plugin sensors) still run in the normal tick.
 */
public final class ParallelSensors {

    private static final Set<Class<?>> SAFE = Set.of(
        NearestLivingEntitySensor.class, PlayerSensor.class, HurtBySensor.class, NearestItemSensor.class,
        AdultSensor.class, AdultSensorAnyType.class, IsInWaterSensor.class, GolemSensor.class, TemptingSensor.class,
        VillagerBabiesSensor.class, VillagerHostilesSensor.class, AxolotlAttackablesSensor.class,
        FrogAttackablesSensor.class, WardenEntitySensor.class, BreezeAttackEntitySensor.class, MobSensor.class,
        DummySensor.class);
    private static final int MIN_BATCH = 16;
    private static volatile ExecutorService pool;
    private static int poolThreads;

    private ParallelSensors() {}

    public static boolean isSafe(final Sensor<?> sensor) {
        return SAFE.contains(sensor.getClass());
    }

    public static void preTick(final ServerLevel level) {
        if (!ConfigManager.parallelSensors || ConfigManager.mobAiMode != 0) {
            return;
        }
        final int now = MinecraftServer.currentTick;
        final List<LivingEntity> mobs = new ArrayList<>();
        level.pulse$forEachTicking(entity -> {
            if (entity instanceof LivingEntity living && !entity.isRemoved() && living.pulse$hasSensors()
                && entity.activatedTick >= now) {
                mobs.add(living);
            }
        });
        final int size = mobs.size();
        if (size < MIN_BATCH * 2) {
            return; // not worth the hand-off
        }
        final ExecutorService executor = pool();
        final int tasks = Math.min(poolThreads + 1, (size + MIN_BATCH - 1) / MIN_BATCH);
        final int per = (size + tasks - 1) / tasks;
        final List<Future<?>> futures = new ArrayList<>(tasks - 1);
        for (int t = 1; t < tasks; t++) {
            final int from = t * per;
            final int to = Math.min(size, from + per);
            if (from >= to) {
                break;
            }
            futures.add(executor.submit(() -> run(level, mobs, from, to)));
        }
        run(level, mobs, 0, Math.min(per, size));
        for (final Future<?> future : futures) {
            try {
                future.get();
            } catch (final Exception exception) {
                MinecraftServer.LOGGER.error("Parallel sensor task failed", exception);
            }
        }
    }

    private static void run(final ServerLevel level, final List<LivingEntity> mobs, final int from, final int to) {
        for (int i = from; i < to; i++) {
            final LivingEntity mob = mobs.get(i);
            try {
                mob.pulse$tickSensorsEarly(level);
            } catch (final Throwable throwable) {
                MinecraftServer.LOGGER.warn("Sensor for {} failed in the parallel phase", mob, throwable);
            }
        }
    }

    private static ExecutorService pool() {
        final int wanted = ConfigManager.parallelSensorThreads > 0 ? ConfigManager.parallelSensorThreads
            : Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 2 - 1));
        ExecutorService current = pool;
        if (current == null || poolThreads != wanted) {
            synchronized (ParallelSensors.class) {
                current = pool;
                if (current == null || poolThreads != wanted) {
                    if (current != null) {
                        current.shutdown();
                    }
                    final AtomicInteger id = new AtomicInteger();
                    current = Executors.newFixedThreadPool(wanted, runnable -> {
                        final Thread thread = new Thread(runnable, "Pulse Sensor #" + id.incrementAndGet());
                        thread.setDaemon(true);
                        return thread;
                    });
                    poolThreads = wanted;
                    pool = current;
                }
            }
        }
        return current;
    }
}
