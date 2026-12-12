package dev.pulsemc.pulse;
public final class TickClock {
    static final java.util.LinkedHashMap<String, long[]> M = new java.util.LinkedHashMap<>();
    static long last; static int ticks; static final Thread[] T = new Thread[1];
    public static void start() { last = System.nanoTime(); }
    public static void mark(String s) {
        if (!ca.spottedleaf.moonrise.common.util.TickThread.isTickThread()) return;
        long n = System.nanoTime();
        M.computeIfAbsent(s, k -> new long[8])[net.minecraft.server.MinecraftServer.currentTick & 7] += n - last;
        last = System.nanoTime();
    }
    public static void end() {
        mark("end");
        if (++ticks == 800) {
            StringBuilder b = new StringBuilder("CLOCK us per tick, by tick % 8\n");
            long[] sum = new long[8];
            for (var e : M.entrySet()) {
                long t = 0; StringBuilder r = new StringBuilder();
                for (int i = 0; i < 8; i++) { long v = e.getValue()[i]; sum[i] += v; t += v; r.append(String.format("%7.0f", v / 100e3)); }
                b.append(String.format("%-28s %7.1f |%s\n", e.getKey(), t / 800e3, r));
            }
            long t = 0; StringBuilder r = new StringBuilder(); for (long v : sum) { t += v; r.append(String.format("%7.0f", v / 100e3)); }
            b.append(String.format("%-28s %7.1f |%s\n", "TOTAL", t / 800e3, r));
            System.out.println(b); M.clear(); ticks = 0;
        }
    }
}
