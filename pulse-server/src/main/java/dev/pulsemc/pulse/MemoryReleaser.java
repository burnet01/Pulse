package dev.pulsemc.pulse;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryUsage;
import org.bukkit.Bukkit;

/**
 * Gives unused heap memory back to the operating system when the server has been empty for a while.
 * <p>
 * The JVM only shrinks the heap after a collection, and only down to -Xms. So when nobody is online for
 * {@code memory.release-after-idle-minutes}, one collection is requested; with -Xms below -Xmx the heap then
 * shrinks and the memory is returned. Runs at most once per empty period, never while players are online.
 */
public final class MemoryReleaser {

    private static long emptySince = -1L;
    private static boolean released;
    private static boolean warned;

    private MemoryReleaser() {}

    /** Called once per second from the server tick. */
    public static void tick() {
        final int idleMinutes = ConfigManager.memoryReleaseIdleMinutes;
        if (idleMinutes <= 0) {
            return;
        }
        if (!warned) {
            warned = true;
            final MemoryUsage heap = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
            if (heap.getInit() > 0 && heap.getMax() > 0 && heap.getInit() >= heap.getMax()) {
                System.out.println("[Pulse] Idle memory release is on, but -Xms equals -Xmx, so the JVM keeps all of its heap."
                    + " Start with a lower -Xms (for example -Xms1G) to let Pulse return unused memory when the server is empty.");
            }
            if (ManagementFactory.getRuntimeMXBean().getInputArguments().contains("-XX:+DisableExplicitGC")) {
                System.out.println("[Pulse] Idle memory release is on, but -XX:+DisableExplicitGC (part of Aikar's flags) blocks it."
                    + " Remove that flag, or use ZGC (-XX:+UseZGC), which returns unused memory by itself.");
            }
        }
        if (!Bukkit.getOnlinePlayers().isEmpty()) {
            emptySince = -1L;
            released = false;
            return;
        }
        final long now = System.currentTimeMillis();
        if (emptySince < 0L) {
            emptySince = now;
            return;
        }
        if (!released && now - emptySince >= idleMinutes * 60_000L) {
            released = true;
            final Runtime runtime = Runtime.getRuntime();
            final long before = runtime.totalMemory();
            System.gc();
            final long after = runtime.totalMemory();
            System.out.println("[Pulse] Server empty for " + idleMinutes + " min: released memory, heap " + (before >> 20) + " MB -> " + (after >> 20) + " MB");
        }
    }
}
