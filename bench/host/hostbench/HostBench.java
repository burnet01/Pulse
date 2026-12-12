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
            + ", max heap " + r.maxMemory() / 1048576 + " MB, " + r.availableProcessors() + " cpus (" + model() + "), bots on " + BOT_CPUS + ", load " + read("/proc/loadavg"));
    }

    @Override public void onDisable() { if (bots != null) bots.destroy(); }

    private synchronized void say(String s) {
        getLogger().info(s);
        try { Files.writeString(LOG, s + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND); } catch (IOException ignored) {}
    }

    private static boolean botsOnline() {
        for (var p : Bukkit.getOnlinePlayers()) if (p.getName().matches("bot\\d+")) return true;
        return false;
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
                if (a[0].equals("toggle")) toggle(a[1], count, seconds, a[4], a.length > 5 ? Integer.parseInt(a[5]) : 4, a.length > 6 ? a[6] : "crowd");
                else if (a[0].equals("joins")) joins(a[1], count, seconds);
                else if (a[0].equals("threads")) threads(a[1], count, seconds, a[4]);
                else if (a[0].equals("run")) run(a[1], count, seconds, a.length > 4 ? a[4] : "crowd");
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

    private static final String BOT_CPUS = botCpus(); // before this process is ever limited to fewer CPUs

    private static String model() {
        for (String l : read("/proc/cpuinfo").split("\n")) if (l.startsWith("model name")) return l.substring(l.indexOf(':') + 1).trim();
        return "unknown";
    }

    /** Limits every thread of this server to n CPU threads (whole cores, lowest first, none of the bots'). Null: too few. */
    private static String limit(int n) throws Exception {
        TreeSet<Integer> bots = cpus(BOT_CPUS), picked = new TreeSet<>();
        for (int cpu = 0; cpu < 1024 && picked.size() < n; cpu++) {
            TreeSet<Integer> core = cpus(read("/sys/devices/system/cpu/cpu" + cpu + "/topology/thread_siblings_list"));
            if (!core.isEmpty() && !core.removeAll(bots)) picked.addAll(core);
        }
        if (picked.size() != n) return null;
        String list = String.join(",", picked.stream().map(String::valueOf).toList());
        return affinity(list) ? list : null;
    }

    private static boolean affinity(String list) throws Exception {
        for (int i = 0; i < 10; i++) // it fails when one of our threads ends meanwhile
            if (new ProcessBuilder("/usr/bin/taskset", "-acp", list, "" + ProcessHandle.current().pid())
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor() == 0) return true;
        return false;
    }

    /**
     * Finds the best number of player tick threads: one crowd stays online while the CPU limit and the thread count change.
     * plan: cpus:threads,cpus:threads,... where cpus "all" means no limit. It runs forwards, then backwards, so drift hits every setting alike.
     */
    private void threads(String name, int count, int seconds, String plan) throws Exception {
        List<String> steps = new ArrayList<>(List.of(plan.split(",")));
        List<String> back = new ArrayList<>(steps); Collections.reverse(back); steps.addAll(back);
        Class<?> config = Class.forName("dev.pulsemc.pulse.ConfigManager");
        String all = "";
        for (String l : read("/proc/self/status").split("\n")) if (l.startsWith("Cpus_allowed_list:")) all = l.substring(18).trim();
        boolean wasOn = config.getField("parallelPlayerTicks").getBoolean(null); int before = config.getField("parallelPlayerThreads").getInt(null);
        Process crowd = null;
        try {
            Path log = DIR.resolve(name + "-bots.log");
            crowd = join(name, count, steps.size() * (seconds + 5) + 20, "crowd", log);
            if (crowd == null) return;
            config.getField("parallelPlayerTicks").setBoolean(null, true);
            for (String step : steps) {
                String[] s = step.split(":");
                config.getField("parallelPlayerThreads").setInt(null, Integer.parseInt(s[1]));
                String on = s[0].equals("all") ? (affinity(all) ? all : null) : limit(Integer.parseInt(s[0]));
                if (on == null) { say("SKIPPED " + step + ": cannot limit the server to that many CPU threads"); continue; }
                String label = name + "-c" + s[0] + "-t" + s[1];
                command("bench label " + name + "-settle"); Thread.sleep(5000);
                command("bench label " + label);
                long[] x = cpu(); Thread.sleep(seconds * 1000L); long[] y = cpu();
                say(String.format(Locale.ROOT, "%s on %s: machine busy %.0f%%, this server used %.1f cores", label, on,
                    100 - 100.0 * (y[1] - x[1]) / (y[0] - x[0]), (y[2] - x[2]) / 100.0 / seconds));
            }
            command("bench label " + name + "-cooldown"); Thread.sleep(1000);
            affinity(all);
            crowd.waitFor();
            for (String l : Files.readAllLines(log)) if (l.contains("pairs=") || l.contains("done.")) say(l);
            for (String step : new LinkedHashSet<>(steps)) summary(name + "-c" + step.replace(":", "-t"), count);
        } finally {
            if (crowd != null) crowd.destroy();
            affinity(all);
            config.getField("parallelPlayerTicks").setBoolean(null, wasOn); config.getField("parallelPlayerThreads").setInt(null, before);
        }
    }

    /**
     * Switches one static boolean (class#field, or a ConfigManager field) off and on while the same crowd stays online.
     * Separate runs differ by 1-2 ms on a shared machine, which hides small gains. Parallel player ticks are on.
     */
    private void toggle(String name, int count, int seconds, String what, int rounds, String mode) throws Exception {
        String[] w = what.contains("#") ? what.split("#") : new String[]{"dev.pulsemc.pulse.ConfigManager", what};
        var field = Class.forName(w[0]).getField(w[1]);
        var parallel = Class.forName("dev.pulsemc.pulse.ConfigManager").getField("parallelPlayerTicks");
        boolean before = field.getBoolean(null), parallelBefore = parallel.getBoolean(null);
        Process crowd = null;
        try {
            Path log = DIR.resolve(name + "-bots.log");
            crowd = join(name, count, rounds * 2 * (seconds + 3) + 20, mode, log);
            if (crowd == null) return;
            if (mode.equals("crowd")) parallel.setBoolean(null, true);
            for (int i = 0; i < rounds * 2; i++) { // off on, on off, off on, ...
                boolean on = (i & 1) != (i >> 1 & 1);
                field.setBoolean(null, on);
                command("bench label " + name + "-settle"); Thread.sleep(3000);
                command("bench label " + name + (on ? "-on" : "-off")); Thread.sleep(seconds * 1000L);
            }
            command("bench label " + name + "-cooldown");
            crowd.waitFor();
            for (String l : Files.readAllLines(log)) if (l.contains("pairs=") || l.contains("done.")) say(l);
            summary(name + "-off", count); summary(name + "-on", count);
        } finally {
            if (crowd != null) crowd.destroy();
            field.setBoolean(null, before); parallel.setBoolean(null, parallelBefore);
        }
    }

    /** The last third of the physical cores we may use, with their hyperthreads: 4,5,10,11 on a 5600G, 8-11,20-23 on a 5900X. */
    private static String botCpus() {
        TreeSet<Integer> allowed = new TreeSet<>();
        for (String l : read("/proc/self/status").split("\n")) if (l.startsWith("Cpus_allowed_list:")) allowed.addAll(cpus(l.substring(18)));
        TreeMap<Integer, TreeSet<Integer>> cores = new TreeMap<>(); // lowest thread of the core -> its usable threads
        for (int cpu : allowed) {
            TreeSet<Integer> threads = cpus(read("/sys/devices/system/cpu/cpu" + cpu + "/topology/thread_siblings_list"));
            cores.computeIfAbsent(threads.isEmpty() ? cpu : threads.first(), k -> new TreeSet<>()).add(cpu);
        }
        TreeSet<Integer> picked = new TreeSet<>();
        for (int i = Math.max(1, cores.size() / 3); i > 0 && !cores.isEmpty(); i--) picked.addAll(cores.pollLastEntry().getValue());
        return String.join(",", picked.stream().map(String::valueOf).toList());
    }

    private static TreeSet<Integer> cpus(String list) {
        TreeSet<Integer> out = new TreeSet<>();
        for (String part : list.trim().split(",")) if (!part.isBlank()) {
            String[] ends = part.trim().split("-");
            for (int i = Integer.parseInt(ends[0]); i <= Integer.parseInt(ends[ends.length - 1]); i++) out.add(i);
        }
        return out;
    }

    /** total, idle and this process's CPU time in clock ticks (100 per second) */
    private static long[] cpu() {
        String[] f = read("/proc/stat").split("\n")[0].trim().split("\\s+");
        long total = 0; for (int i = 1; i <= 8; i++) total += Long.parseLong(f[i]);
        String self = read("/proc/self/stat"); String[] s = self.substring(self.lastIndexOf(')') + 2).split(" ");
        return new long[]{total, Long.parseLong(f[4]) + Long.parseLong(f[5]), Long.parseLong(s[11]) + Long.parseLong(s[12])};
    }

    /** Joins the bots and waits until all are online; null if they did not make it. They stay for the given time. */
    private Process join(String label, int count, int stay, String mode, Path log) throws Exception {
        int joinTimeout = count / 50 + 150;
        // Quits are spread over several ticks. Fresh player files put the crowd back at spawn for every run.
        for (int i = 0; i < 60 && botsOnline(); i++) Thread.sleep(1000);
        Thread.sleep(3000);
        Set<String> ids = new HashSet<>(); // only the bots' files, never a real player's
        for (int i = 0; i <= 5000; i++) ids.add(UUID.nameUUIDFromBytes(("OfflinePlayer:bot" + i).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString());
        for (String w : new String[]{"world", "world_nether", "world_the_end"}) if (Files.isDirectory(Path.of(w, "playerdata")))
            try (var files = Files.list(Path.of(w, "playerdata"))) {
                for (Path f : files.toList()) if (ids.contains(f.getFileName().toString().split("\\.")[0])) Files.deleteIfExists(f);
            }
        command("bench platform"); Thread.sleep(10_000);
        command("bench label " + label + "-warmup");
        List<String> cmd = new ArrayList<>();
        if (Files.isExecutable(Path.of("/usr/bin/taskset"))) cmd.addAll(List.of("/usr/bin/taskset", "-c", BOT_CPUS));
        cmd.addAll(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(), count > 1000 ? "-Xmx2500m" : "-Xmx700m", "-XX:+UseParallelGC", "-Dverify=true", "-Dreaders=4",
            "-cp", "bench/bots.jar", "PulseBots", "127.0.0.1", "" + Bukkit.getPort(), "774", "bench/packets.json", "" + count, "50", mode, "" + stay, "bot", "" + joinTimeout));
        bots = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        long deadline = System.currentTimeMillis() + (joinTimeout + 30) * 1000L;
        while (!Files.readString(log).contains("online=" + count + " ")) {
            if (!bots.isAlive() || System.currentTimeMillis() > deadline) { bots.destroy(); say("INVALID " + label + ": bots did not all join"); return null; }
            Thread.sleep(1000);
        }
        Thread.sleep(10_000);
        return bots;
    }

    private void run(String label, int count, int seconds, String mode) throws Exception {
        Path log = DIR.resolve(label + "-bots.log");
        if (join(label, count, seconds + 35, mode, log) == null) return;
        // First half without a profiler, second half (<label>-jfr) with one: starting and stopping JFR stops the server
        // for 60 to 90 ms, and sampling every millisecond slows the ticks it looks at.
        int plain = seconds / 2, profiled = seconds - plain;
        long[] x = cpu();
        command("bench label " + label); Thread.sleep(plain * 1000L);
        command("bench label " + label + "-settle");
        var recording = new jdk.jfr.Recording(jdk.jfr.Configuration.getConfiguration("profile"));
        recording.enable("jdk.ExecutionSample").withPeriod(Duration.ofMillis(1)); // ticks are far shorter than the default 10 ms
        recording.enable("jdk.CPUTimeSample").with("throttle", "1ms");
        recording.setDestination(DIR.resolve(label + ".jfr")); recording.start();
        Thread.sleep(1000);
        command("bench label " + label + "-jfr"); Thread.sleep(profiled * 1000L);
        command("bench label " + label + "-cooldown"); Thread.sleep(1000);
        recording.stop(); recording.close();
        long[] y = cpu();
        say(String.format(Locale.ROOT, "%s: machine busy %.0f%%, this server used %.1f cores, heap %d of %d MB committed", label,
            100 - 100.0 * (y[1] - x[1]) / (y[0] - x[0]), (y[2] - x[2]) / 100.0 / seconds,
            (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1048576, Runtime.getRuntime().totalMemory() / 1048576));
        bots.waitFor();
        long left = System.currentTimeMillis(), worst = 0; // the mass quit: how long until everyone is gone, and the longest tick
        while (botsOnline() && System.currentTimeMillis() - left < 60_000) {
            for (long tick : Bukkit.getServer().getTickTimes()) worst = Math.max(worst, tick);
            Thread.sleep(50);
        }
        for (long tick : Bukkit.getServer().getTickTimes()) worst = Math.max(worst, tick);
        say(String.format(Locale.ROOT, "%s: all %d quit within %.1f s, longest tick %d ms", label, count, (System.currentTimeMillis() - left) / 1000.0, worst / 1_000_000));
        String last = "";
        for (String l : Files.readAllLines(log)) { if (l.contains("online=" + count + " ")) last = l; if (l.contains("[verify]") || l.contains("done.")) say(l); }
        say(last);
        summary(label, count);
        summary(label + "-jfr", count);
    }

    /** One bot joins again and again and stays for the given seconds: the longest tick around each join, with a profile of it all. */
    private void joins(String label, int times, int stay) throws Exception {
        Path log = DIR.resolve(label + "-bots.log");
        var recording = new jdk.jfr.Recording(jdk.jfr.Configuration.getConfiguration("profile"));
        recording.enable("jdk.ExecutionSample").withPeriod(Duration.ofMillis(1));
        recording.enable("jdk.CPUTimeSample").with("throttle", "1ms");
        recording.setDestination(DIR.resolve(label + ".jfr")); recording.start();
        command("bench label " + label);
        List<Double> worst = new ArrayList<>();
        for (int i = 0; i < times; i++) {
            List<String> cmd = new ArrayList<>();
            if (Files.isExecutable(Path.of("/usr/bin/taskset"))) cmd.addAll(List.of("/usr/bin/taskset", "-c", BOT_CPUS));
            cmd.addAll(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx300m", "-XX:+UseSerialGC",
                "-cp", "bench/bots.jar", "PulseBots", "127.0.0.1", "" + Bukkit.getPort(), "774", "bench/packets.json", "1", "50", "crowd", "" + stay, "bot", "60"));
            bots = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(log.toFile()).start();
            for (int t = 0; t < 400 && !botsOnline(); t++) Thread.sleep(25);
            Thread.sleep(1500); // the last 100 ticks then hold the join and everything it caused
            long[] ticks = Bukkit.getServer().getTickTimes(); long most = 0; // a ring of the last 100 ticks, so also ticks before the join
            int now = Bukkit.getCurrentTick(); for (int t = 1; t <= 34; t++) most = Math.max(most, ticks[Math.floorMod(now - t, ticks.length)]);
            worst.add(most / 1e6);
            bots.waitFor();
            for (int t = 0; t < 400 && botsOnline(); t++) Thread.sleep(25);
            Thread.sleep(500);
        }
        recording.stop(); recording.close();
        command("bench label " + label + "-cooldown");
        say(label + " longest tick of each join, in order: " + String.join(" ", worst.stream().map(w -> String.format(Locale.ROOT, "%.2f", w)).toList()));
        Collections.sort(worst);
        say(String.format(Locale.ROOT, "RESULT %s joins=%d longest tick p50=%.2f p90=%.2f max=%.2f ms", label, times, worst.get(times / 2), worst.get(times * 9 / 10), worst.get(times - 1)));
    }

    private void summary(String label, int count) throws IOException {
        double ms = 0, ticks = 0; boolean full = true; int most = 0; // real players may join meanwhile, they just add load
        for (String l : Files.readAllLines(Path.of("plugins", "PulseBench", "results.csv"))) {
            String[] f = l.split(","); if (!f[1].equals(label)) continue;
            say(f[6] + " ms avg | min " + (f.length > 12 ? f[12] : "?") + " p50 " + f[7] + " p95 " + f[8] + " p99 " + f[9] + " max " + f[10] + " | tps " + f[11] + " | players " + f[2] + " entities " + f[3] + " chunks " + f[4]);
            ticks += Double.parseDouble(f[5]); ms += Double.parseDouble(f[5]) * Double.parseDouble(f[6]); int on = Integer.parseInt(f[2]); full &= on >= count; most = Math.max(most, on);
        }
        say(String.format(Locale.ROOT, "%s %s players=%d avg_mspt=%.2f", full && ticks > 0 ? "RESULT" : "INVALID", label, most, ms / ticks));
    }
}
