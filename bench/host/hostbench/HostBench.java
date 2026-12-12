package dev.pulsemc.bench;

import java.io.IOException;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.command.*;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Runs the crowd bench on a hosted server that is started normally by the panel: no extra JVM flags and no CPU pinning
 * for the server. Only the bots are a second process. They share the container, and are kept on two cores so they can't
 * take the whole machine. Results go to bench/host.log.
 */
public final class HostBench extends JavaPlugin {
    private static final Path DIR = Path.of("bench"), LOG = DIR.resolve("host.log");
    private volatile Process bots;
    private volatile boolean busy;

    @Override public void onEnable() {
        Runtime r = Runtime.getRuntime();
        say("server started: " + java.lang.management.ManagementFactory.getRuntimeMXBean().getInputArguments()
            + ", max heap " + r.maxMemory() / 1048576 + " MB, " + r.availableProcessors() + " cpus, load " + read("/proc/loadavg"));
    }

    @Override public void onDisable() { if (bots != null) bots.destroy(); }

    private synchronized void say(String s) {
        getLogger().info(s);
        try { Files.writeString(LOG, s + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND); } catch (IOException ignored) {}
    }

    private static String read(String p) { try { return Files.readString(Path.of(p)).trim(); } catch (IOException e) { return ""; } }

    private void command(String s) { Bukkit.getScheduler().runTask(this, () -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), s)); }

    @Override public boolean onCommand(CommandSender sender, Command c, String l, String[] a) {
        if (a.length < 4) return false;
        if (busy) { sender.sendMessage("a run is in progress"); return true; }
        busy = true;
        Thread t = new Thread(() -> {
            try {
                int count = Integer.parseInt(a[2]), seconds = Integer.parseInt(a[3]);
                if (a[0].equals("run")) run(a[1], count, seconds, a.length > 4 ? a[4] : "crowd");
                else {
                    for (int i = 1; i <= Integer.parseInt(a[4]); i++) for (String mode : new String[]{"off", "on"}) {
                        boolean parallel = a.length > 5 && a[5].equals("parallel"); // what is switched off and on: parallel player ticks or the move listener
                        if (parallel) Class.forName("dev.pulsemc.pulse.ConfigManager").getField("parallelPlayerTicks").setBoolean(null, mode.equals("on"));
                        else command("movelistener " + mode);
                        Thread.sleep(1000);
                        run(a[1] + (parallel ? "-parallel-" : "-listener-") + mode + i, count, seconds, "crowd");
                        Thread.sleep(15_000);
                    }
                    command("movelistener off");
                }
                say("DONE " + a[1]);
            } catch (Exception e) { say("INVALID " + a[1] + ": " + e); } finally { busy = false; }
        }, "hostbench");
        t.setDaemon(true); t.start();
        return true;
    }

    /** total, idle and this process's CPU time in clock ticks (100 per second) */
    private static long[] cpu() {
        String[] f = read("/proc/stat").split("\n")[0].trim().split("\\s+");
        long total = 0; for (int i = 1; i <= 8; i++) total += Long.parseLong(f[i]);
        String self = read("/proc/self/stat"); String[] s = self.substring(self.lastIndexOf(')') + 2).split(" ");
        return new long[]{total, Long.parseLong(f[4]) + Long.parseLong(f[5]), Long.parseLong(s[11]) + Long.parseLong(s[12])};
    }

    private void run(String label, int count, int seconds, String mode) throws Exception {
        Path log = DIR.resolve(label + "-bots.log");
        int joinTimeout = count / 50 + 150;
        // Quits are spread over several ticks. Fresh player files put the crowd back at spawn for every run.
        for (int i = 0; i < 60 && !Bukkit.getOnlinePlayers().isEmpty(); i++) Thread.sleep(1000);
        Thread.sleep(3000);
        for (String w : new String[]{"world", "world_nether", "world_the_end"}) if (Files.isDirectory(Path.of(w, "playerdata")))
            try (var files = Files.list(Path.of(w, "playerdata"))) { for (Path f : files.toList()) Files.deleteIfExists(f); }
        command("bench platform"); Thread.sleep(10_000);
        command("bench label " + label + "-warmup");
        List<String> cmd = new ArrayList<>();
        if (Files.isExecutable(Path.of("/usr/bin/taskset"))) cmd.addAll(List.of("/usr/bin/taskset", "-c", "4,5,10,11"));
        cmd.addAll(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx700m", "-XX:+UseParallelGC", "-Dverify=true", "-Dreaders=4",
            "-cp", "bench/bots.jar", "PulseBots", "127.0.0.1", "" + Bukkit.getPort(), "774", "bench/packets.json", "" + count, "50", mode, "" + (seconds + 35), "bot", "" + joinTimeout));
        bots = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        long deadline = System.currentTimeMillis() + (joinTimeout + 30) * 1000L;
        while (!Files.readString(log).contains("online=" + count + " ")) {
            if (!bots.isAlive() || System.currentTimeMillis() > deadline) { bots.destroy(); say("INVALID " + label + ": bots did not all join"); return; }
            Thread.sleep(1000);
        }
        Thread.sleep(10_000);
        command("bench label " + label);
        var recording = new jdk.jfr.Recording(jdk.jfr.Configuration.getConfiguration("profile"));
        recording.setDestination(DIR.resolve(label + ".jfr")); recording.setDuration(Duration.ofSeconds(seconds)); recording.start();
        long[] x = cpu(); Thread.sleep(seconds * 1000L); long[] y = cpu();
        say(String.format(Locale.ROOT, "%s: machine busy %.0f%%, this server used %.1f cores, heap %d of %d MB committed", label,
            100 - 100.0 * (y[1] - x[1]) / (y[0] - x[0]), (y[2] - x[2]) / 100.0 / seconds,
            (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1048576, Runtime.getRuntime().totalMemory() / 1048576));
        command("bench label " + label + "-cooldown");
        bots.waitFor();
        long left = System.currentTimeMillis(), worst = 0; // the mass quit: how long until everyone is gone, and the longest tick
        while (!Bukkit.getOnlinePlayers().isEmpty() && System.currentTimeMillis() - left < 60_000) {
            for (long tick : Bukkit.getServer().getTickTimes()) worst = Math.max(worst, tick);
            Thread.sleep(50);
        }
        for (long tick : Bukkit.getServer().getTickTimes()) worst = Math.max(worst, tick);
        say(String.format(Locale.ROOT, "%s: all %d quit within %.1f s, longest tick %d ms", label, count, (System.currentTimeMillis() - left) / 1000.0, worst / 1_000_000));
        String last = "";
        for (String l : Files.readAllLines(log)) { if (l.contains("online=" + count + " ")) last = l; if (l.contains("[verify]") || l.contains("done.")) say(l); }
        say(last);
        double ms = 0, ticks = 0; boolean full = true;
        for (String l : Files.readAllLines(Path.of("plugins", "PulseBench", "results.csv"))) {
            String[] f = l.split(","); if (!f[1].equals(label)) continue;
            say(f[6] + " ms avg | p50 " + f[7] + " p95 " + f[8] + " p99 " + f[9] + " max " + f[10] + " | tps " + f[11] + " | players " + f[2] + " entities " + f[3] + " chunks " + f[4]);
            ticks += Double.parseDouble(f[5]); ms += Double.parseDouble(f[5]) * Double.parseDouble(f[6]); full &= Integer.parseInt(f[2]) == count;
        }
        say(String.format(Locale.ROOT, "%s %s players=%d avg_mspt=%.2f", full && ticks > 0 ? "RESULT" : "INVALID", label, count, ms / ticks));
    }
}
