import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.channels.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.regex.*;
import java.util.zip.*;

/**
 * Minimal raw-protocol load bot for Pulse benchmarking.
 *
 * Decodes only the handful of packets it must answer (keepalive, ping, teleport,
 * chunk batch, known packs, finish config, add/remove entity, disconnect); every
 * other packet is skipped without decompression, so bot CPU stays far below the server's.
 *
 * Usage: java PulseBots.java <host> <port> <protocol> <packets.json> <count> <joinPerSec> <mode> [seconds]
 * modes: idle | walk (spread out, flying, loads chunks) | crowd (ground random-walk near spawn + PvP)
 *        | factions (60% idle, 30% walking, 10% fighting near spawn)
 *        | mixed (35% AFK, 55% walking, 10% fighting near spawn)
 */
public class PulseBots {
    static String host; static int port, protocol;
    static Map<String, Integer> ids = new HashMap<>();
    static String mode;
    static final AtomicInteger online = new AtomicInteger(), failed = new AtomicInteger(), kicked = new AtomicInteger();
    static final AtomicLong bytesIn = new AtomicLong();
    static final List<Bot> bots = new CopyOnWriteArrayList<>();
    static final Map<String, AtomicInteger> kickReasons = new ConcurrentHashMap<>();

    static final boolean VERIFY = Boolean.getBoolean("verify");
    static final ConcurrentHashMap<Integer, Bot> byEntity = new ConcurrentHashMap<>();
    static int[] playIds; // ids the bots react to in the play phase; everything else is skipped in the read buffer
    static boolean[] wanted = new boolean[512];
    static int MOVE_POS, MOVE_POS_ROT, POS_SYNC, TELEPORT, LOGIN, KEEP_ALIVE, PING, PLAYER_POS, BATCH_DONE, ADD, REMOVE, KICK, RECONF;
    static int SET_HEALTH;

    static void resolvePlayIds() {
        KEEP_ALIVE = id("play", "clientbound", "keep_alive"); PING = id("play", "clientbound", "ping");
        PLAYER_POS = id("play", "clientbound", "player_position"); BATCH_DONE = id("play", "clientbound", "chunk_batch_finished");
        ADD = id("play", "clientbound", "add_entity"); REMOVE = id("play", "clientbound", "remove_entities");
        KICK = id("play", "clientbound", "disconnect"); RECONF = id("play", "clientbound", "start_configuration");
        MOVE_POS = id("play", "clientbound", "move_entity_pos"); MOVE_POS_ROT = id("play", "clientbound", "move_entity_pos_rot");
        POS_SYNC = id("play", "clientbound", "entity_position_sync"); TELEPORT = id("play", "clientbound", "teleport_entity");
        LOGIN = id("play", "clientbound", "login");
        SET_HEALTH = id("play", "clientbound", "set_health");
        for (int i : new int[]{KEEP_ALIVE, PING, PLAYER_POS, BATCH_DONE, ADD, REMOVE, KICK, RECONF}) wanted[i] = true;
        if (VERIFY) for (int i : new int[]{MOVE_POS, MOVE_POS_ROT, POS_SYNC, TELEPORT, LOGIN}) wanted[i] = true;
    }

    /** Compares where every bot believes the other bots are with where those bots really are. Run after all stopped moving. */
    static long verify(boolean print) {
        long pairs = 0, bad = 0, missing = 0; double worst = 0; int shown = 0;
        int missingShown = 0;
        for (Bot viewer : bots) {
            if (viewer.closed) continue;
            missing += Math.max(0, online.get() - 1 - viewer.seen.size());
            if (print && mode.equals("mixed") && missingShown < 5 && viewer.seen.size() < online.get() - 1) {
                for (var entry : byEntity.entrySet()) {
                    Bot target = entry.getValue();
                    if (target == viewer || target.closed || viewer.seen.containsKey(entry.getKey())) continue;
                    System.out.printf("[verify] %s missing %s at horizontal distance %.2f%n",
                        viewer.name, target.name, Math.hypot(viewer.x - target.x, viewer.z - target.z));
                    if (++missingShown == 5) break;
                }
            }
            for (Map.Entry<Integer, double[]> e : viewer.seen.entrySet()) {
                Bot target = byEntity.get(e.getKey());
                if (target == null || target.closed) continue;
                double[] p = e.getValue();
                double d = Math.sqrt((p[0] - target.x) * (p[0] - target.x) + (p[2] - target.z) * (p[2] - target.z));
                pairs++; worst = Math.max(worst, d);
                if (d > 0.1) { bad++; if (print && shown++ < 5) System.out.printf("[verify] %s sees %s off by %.3f: seen %.3f %.3f, really %.3f %.3f, last corrected to %.3f %.3f %.2fs ago, last step %.2fs ago%n", viewer.name, target.name, d,
                    p[0], p[2], target.x, target.z, target.fixX, target.fixZ, (System.nanoTime() - target.fixAt) / 1e9, (System.nanoTime() - target.stepAt) / 1e9); }
            }
        }
        if (print) System.out.printf("[verify] pairs=%d wrong=%d untracked=%d worst=%.4f%n", pairs, bad, missing, worst);
        return bad;
    }

    static int id(String phase, String dir, String name) {
        Integer v = ids.get(phase + "/" + dir + "/minecraft:" + name);
        if (v == null) throw new IllegalStateException("missing packet " + phase + "/" + dir + "/" + name);
        return v;
    }

    static void loadIds(Path json) throws IOException {
        String s = Files.readString(json);
        // packets.json: { phase: { clientbound|serverbound: { "minecraft:x": { "protocol_id": n } } } }
        Matcher phase = Pattern.compile("\"(handshake|status|login|configuration|play)\"\\s*:\\s*\\{").matcher(s);
        List<int[]> starts = new ArrayList<>(); List<String> names = new ArrayList<>();
        while (phase.find()) { starts.add(new int[]{phase.end()}); names.add(phase.group(1)); }
        for (int i = 0; i < names.size(); i++) {
            int a = starts.get(i)[0], b = i + 1 < names.size() ? starts.get(i + 1)[0] : s.length();
            String block = s.substring(a, b);
            for (String dir : new String[]{"clientbound", "serverbound"}) {
                int d = block.indexOf("\"" + dir + "\"");
                if (d < 0) continue;
                int other = block.indexOf(dir.equals("clientbound") ? "\"serverbound\"" : "\"clientbound\"");
                String sub = other > d ? block.substring(d, other) : block.substring(d);
                Matcher m = Pattern.compile("\"(minecraft:[a-z_/]+)\"\\s*:\\s*\\{\\s*\"protocol_id\"\\s*:\\s*(\\d+)").matcher(sub);
                while (m.find()) ids.put(names.get(i) + "/" + dir + "/" + m.group(1), Integer.parseInt(m.group(2)));
            }
        }
    }

    public static void main(String[] a) throws Exception {
        host = a[0]; port = Integer.parseInt(a[1]); protocol = Integer.parseInt(a[2]);
        loadIds(Path.of(a[3]));
        resolvePlayIds();
        Path reg = Path.of(a[3]).resolveSibling("registries.json");
        if (Files.exists(reg)) {
            String r = Files.readString(reg);
            int et = r.indexOf("\"minecraft:entity_type\"");
            Matcher m = Pattern.compile("\"minecraft:player\"\\s*:\\s*\\{\\s*\"protocol_id\"\\s*:\\s*(\\d+)").matcher(r);
            if (et >= 0 && m.find(et)) Bot.playerTypeId = Integer.parseInt(m.group(1));
        }
        int count = Integer.parseInt(a[4]); double perSec = Double.parseDouble(a[5]); mode = a[6];
        if ("mixed".equals(mode)) wanted[SET_HEALTH] = true;
        int seconds = a.length > 7 ? Integer.parseInt(a[7]) : Integer.MAX_VALUE;
        String prefix = a.length > 8 ? a[8] : "bot";

        boolean waitForFullJoin = a.length > 9;
        AtomicBoolean workloadStarted = new AtomicBoolean(!waitForFullJoin);
        ScheduledExecutorService ticker = Executors.newSingleThreadScheduledExecutor();
        ticker.scheduleAtFixedRate(() -> {
            if (!workloadStarted.get()) return;
            for (Bot b : bots) try { b.tick(); } catch (Throwable t) { b.close("tick " + t); }
        }, 50, 50, TimeUnit.MILLISECONDS);
        ticker.scheduleAtFixedRate(() -> System.out.printf("[bots] online=%d failed=%d kicked=%d in=%.1fMB/s%n",
                online.get(), failed.get(), kicked.get(), bytesIn.getAndSet(0) / 5e6), 5, 5, TimeUnit.SECONDS);

        Reader[] readers = new Reader[Integer.getInteger("readers", 6)];
        for (int i = 0; i < readers.length; i++) { readers[i] = new Reader(i); readers[i].start(); }
        long start = System.nanoTime();
        for (int i = 0; i < count; i++) {
            Bot b = new Bot(prefix + i, i);
            bots.add(b);
            readers[i % readers.length].add(b);
            long target = start + (long) ((i + 1) / perSec * 1e9);
            long wait = target - System.nanoTime();
            if (wait > 0) Thread.sleep(wait / 1_000_000, (int) (wait % 1_000_000));
        }
        if (waitForFullJoin) {
            long joinDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(Long.parseLong(a[9]));
            while (online.get() < count && kicked.get() == 0 && System.nanoTime() < joinDeadline) {
                Thread.sleep(250);
            }
            if (online.get() == count) {
                workloadStarted.set(true);
            } else {
                System.err.printf("[bots] could not start workload: %d/%d online, %d disconnected%n",
                        online.get(), count, kicked.get());
                seconds = 0;
            }
        }
        long end = System.currentTimeMillis() + seconds * 1000L;
        while (System.currentTimeMillis() < end) Thread.sleep(1000);
        if (VERIFY) { 
            // Lag shows up as errors that go away once the backlog drains, a desync as errors that stay.
            workloadStarted.set(false);
            // A real client repeats its position every second while standing still. Without that, a step the server
            // ignored (the first one after a correction) would stay wrong forever.
            Thread.sleep(1000);
            for (Bot b : bots) if (b.spawned && !b.closed) try {
                synchronized (b) { b.send(id("play", "serverbound", "move_player_pos"), new Buf().f64(b.x).f64(b.y).f64(b.z).u8(1)); b.flush(); }
            } catch (IOException e) { b.close("reminder " + e); }
            long stopped = System.nanoTime(), bad = -1;
            for (int i = 0; i < 80; i++) {
                Thread.sleep(250);
                if ((bad = verify(false)) == 0) break;
                if (i % 8 == 7) System.out.printf("[verify] %.1fs after stop: %d wrong%n", (System.nanoTime() - stopped) / 1e9, bad);
            }
            System.out.printf("[verify] clients %s %.2fs after stop%n", bad == 0 ? "caught up" : "STILL WRONG", (System.nanoTime() - stopped) / 1e9);
            verify(true);
        }
        for (Bot b : bots) b.close(null);
        System.out.println("[bots] done. kick reasons: " + kickReasons);
        System.exit(0);
    }

    /**
     * Reads for a share of the bots. One blocking reader per bot topped out around 40 MB/s in total, less than a 1000
     * player crowd sends: the backlog grew in the sockets, keepalives were answered too late, and the server timed
     * everyone out. Here a few threads each read large pieces from whichever sockets have data and parse in place.
     */
    static final class Reader extends Thread {
        final Selector selector; final ConcurrentLinkedQueue<Bot> joining = new ConcurrentLinkedQueue<>();
        byte[] buf = new byte[1 << 20]; ByteBuffer view = ByteBuffer.wrap(buf);
        Reader(int i) throws IOException { super("bot reader " + i); setDaemon(true); selector = Selector.open(); }
        void add(Bot b) { joining.add(b); selector.wakeup(); }

        @Override public void run() {
            while (true) {
                try {
                    selector.select();
                    for (Bot b; (b = joining.poll()) != null;) {
                        try { b.connect(); b.ch.register(selector, SelectionKey.OP_READ, b); } catch (Throwable t) { b.fail(t); }
                    }
                    for (Iterator<SelectionKey> it = selector.selectedKeys().iterator(); it.hasNext();) {
                        SelectionKey key = it.next(); it.remove();
                        Bot b = (Bot) key.attachment();
                        try { read(b); } catch (Throwable t) { b.fail(t); }
                        if (b.closed) key.cancel();
                    }
                } catch (Throwable t) { t.printStackTrace(); }
            }
        }

        void read(Bot b) throws IOException {
            int have = b.carry.length;
            if (have > buf.length / 2) { buf = new byte[have * 2]; view = ByteBuffer.wrap(buf); }
            System.arraycopy(b.carry, 0, buf, 0, have);
            view.clear().position(have);
            int n = b.ch.read(view);
            if (n < 0) throw new EOFException();
            bytesIn.addAndGet(n);
            int end = have + n, from = b.parse(buf, 0, end);
            b.carry = from == end ? Bot.NONE : Arrays.copyOfRange(buf, from, end);
        }
    }

    static final class Bot {
        static final byte[] NONE = new byte[0];
        SocketChannel ch; byte[] carry = NONE; int skip; // rest of a packet nobody needs, dropped as it arrives
        final String name; final int index; final Random rnd;
        ByteArrayOutputStream out = new ByteArrayOutputStream(512);
        final Map<Integer, double[]> seen = new ConcurrentHashMap<>(); // verify: last known position per entity
        boolean gotLogin;

        static int size(int v) { int n = 1; while ((v & ~0x7F) != 0) { n++; v >>>= 7; } return n; }
        int threshold = -1; volatile String state = "login"; volatile boolean closed;
        double x, y, z; volatile boolean spawned;
        double dirX, dirZ, cx, cz; int ticks;
        boolean home; // spread mode: reached its own home spot
        final Set<Integer> players = ConcurrentHashMap.newKeySet();

        Bot(String name, int index) { this.name = name; this.index = index; this.rnd = new Random(index * 31L + 7); }

        void connect() throws IOException {
            ch = SocketChannel.open();
            ch.setOption(StandardSocketOptions.TCP_NODELAY, true);
            ch.connect(new InetSocketAddress(host, port));
            ch.configureBlocking(false);
            Buf hs = new Buf(); hs.varInt(protocol).str(host).u16(port).varInt(2);
            send(id("handshake", "serverbound", "intention"), hs);
            Buf hello = new Buf(); hello.str(name);
            UUID u = UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
            hello.i64(u.getMostSignificantBits()).i64(u.getLeastSignificantBits());
            send(id("login", "serverbound", "hello"), hello);
            flush();
        }

        void fail(Throwable t) {
            if (!closed) { if (!spawned) failed.incrementAndGet(); close("io " + t.getClass().getSimpleName() + ": " + t.getMessage()); }
        }

        /** Handles every complete packet in b[from, end) and returns where the first incomplete one starts. */
        int parse(byte[] b, int from, int end) throws IOException {
            while (!closed) {
                if (skip > 0) { int n = Math.min(skip, end - from); from += n; skip -= n; if (skip > 0) return end; }
                int p = from, len = 0, s = 0, c;
                do { if (p == end) return from; c = b[p++]; len |= (c & 0x7F) << s; s += 7; } while (c < 0);
                int stop = p + len;
                if (threshold >= 0) {
                    int dataLen = 0; s = 0;
                    do { if (p == end) return from; c = b[p++]; dataLen |= (c & 0x7F) << s; s += 7; } while (c < 0);
                    if (dataLen != 0) {
                        // All packets the bots need are below the threshold, except login (verify mode wants the entity id).
                        if (!VERIFY || gotLogin || !inPlay) { skip = stop - p; from = p; continue; }
                        if (stop > end) return from;
                        Inflater inf = new Inflater(); inf.setInput(b, p, stop - p); byte[] d = new byte[dataLen];
                        try { int o = 0; while (o < dataLen) o += inf.inflate(d, o, dataLen - o); } catch (DataFormatException e) { throw new IOException(e); } finally { inf.end(); }
                        DataInputStream in = new DataInputStream(new ByteArrayInputStream(d));
                        if (readVarInt(in) == LOGIN) { gotLogin = true; byEntity.put(in.readInt(), this); }
                        from = stop; continue;
                    }
                }
                int pid = 0; s = 0;
                do { if (p == end) return from; c = b[p++]; pid |= (c & 0x7F) << s; s += 7; } while (c < 0);
                if (inPlay && !wanted[pid]) { skip = stop - p; from = p; continue; }
                if (stop > end) return from;
                handle(pid, new DataInputStream(new ByteArrayInputStream(b, p, stop - p)));
                from = stop;
            }
            return end;
        }
        boolean inPlay;

        void handle(int pid, DataInputStream p) throws IOException {
            switch (state) {
                case "login" -> {
                    if (pid == id("login", "clientbound", "login_compression")) threshold = readVarInt(p);
                    else if (pid == id("login", "clientbound", "login_finished")) {
                        send(id("login", "serverbound", "login_acknowledged"), new Buf()); flush(); inPlay = false; state = "configuration";
                    } else if (pid == id("login", "clientbound", "login_disconnect")) close("login kick: " + readStr(p));
                }
                case "configuration" -> {
                    if (pid == id("configuration", "clientbound", "select_known_packs")) {
                        send(id("configuration", "serverbound", "select_known_packs"), new Buf().raw(p.readAllBytes())); flush();
                    } else if (pid == id("configuration", "clientbound", "keep_alive")) {
                        send(id("configuration", "serverbound", "keep_alive"), new Buf().i64(p.readLong())); flush();
                    } else if (pid == id("configuration", "clientbound", "ping")) {
                        send(id("configuration", "serverbound", "pong"), new Buf().i32(p.readInt())); flush();
                    } else if (pid == id("configuration", "clientbound", "finish_configuration")) {
                        send(id("configuration", "serverbound", "finish_configuration"), new Buf()); flush(); state = "play"; inPlay = true;
                    } else if (pid == id("configuration", "clientbound", "disconnect")) close("config kick");
                }
                case "play" -> {
                    if (pid == KEEP_ALIVE) {
                        send(id("play", "serverbound", "keep_alive"), new Buf().i64(p.readLong())); flush();
                    } else if (pid == PING) {
                        send(id("play", "serverbound", "pong"), new Buf().i32(p.readInt())); flush();
                    } else if (pid == SET_HEALTH) {
                        if (p.readFloat() <= 0) {
                            send(id("play", "serverbound", "client_command"), new Buf().varInt(0));
                            flush();
                            System.out.println("[bots] requested respawn for " + name);
                        }
                    } else if (pid == PLAYER_POS) {
                        synchronized (Bot.this) { // a step taken meanwhile would undo the correction
                        int tp = readVarInt(p);
                        double nx = p.readDouble(), ny = p.readDouble(), nz = p.readDouble();
                        p.readDouble(); p.readDouble(); p.readDouble(); p.readFloat(); p.readFloat();
                        int rel = p.readInt();
                        x = (rel & 1) != 0 ? x + nx : nx; y = (rel & 2) != 0 ? y + ny : ny; z = (rel & 4) != 0 ? z + nz : nz;
                        fixX = x; fixZ = z; fixAt = System.nanoTime();
                        send(id("play", "serverbound", "accept_teleportation"), new Buf().varInt(tp));
                        }
                        if (!spawned) {
                            spawned = true; online.incrementAndGet();
                            cx = x; cz = z;
                            double ang = rnd.nextDouble() * Math.PI * 2; dirX = Math.cos(ang); dirZ = Math.sin(ang);
                            send(id("play", "serverbound", "player_loaded"), new Buf());
                        }
                        flush();
                    } else if (pid == BATCH_DONE) {
                        send(id("play", "serverbound", "chunk_batch_received"), new Buf().f32(20f)); flush();
                    } else if (pid == ADD) {
                        int eid = readVarInt(p); p.readLong(); p.readLong();
                        int type = readVarInt(p);
                        if (type == playerType()) {
                            players.add(eid);
                            if (VERIFY) seen.put(eid, new double[]{p.readDouble(), p.readDouble(), p.readDouble()});
                        }
                    } else if (pid == REMOVE) {
                        int n = readVarInt(p); for (int i = 0; i < n; i++) { int e = readVarInt(p); players.remove(e); seen.remove(e); }
                    } else if (pid == MOVE_POS || pid == MOVE_POS_ROT) {
                        double[] e = seen.get(readVarInt(p));
                        // Same as the client's VecDeltaCodec.
                        if (e != null) for (int i = 0; i < 3; i++) { short d = p.readShort(); if (d != 0) e[i] = (Math.round(e[i] * 4096.0) + d) / 4096.0; }
                    } else if (pid == POS_SYNC || pid == TELEPORT) {
                        double[] e = seen.get(readVarInt(p));
                        if (e != null) for (int i = 0; i < 3; i++) e[i] = p.readDouble();
                    } else if (pid == LOGIN) {
                        gotLogin = true; byEntity.put(p.readInt(), this);
                    } else if (pid == KICK) {
                        close("kicked");
                    } else if (pid == RECONF) {
                        send(id("play", "serverbound", "configuration_acknowledged"), new Buf()); flush(); inPlay = false; state = "configuration";
                    }
                }
            }
        }

        static final double SPREAD = Double.parseDouble(System.getProperty("spread", "150"));
        static int playerTypeId = -1;
        static int playerType() { return playerTypeId; }

        double fixX, fixZ; long fixAt, stepAt; // verify: the server's last position correction, the last own step

        synchronized void tick() throws IOException {
            if (!spawned || closed) return;
            stepAt = System.nanoTime();
            ticks++;
            switch (mode) {
                case "walk" -> {
                    double targetY = cy();
                    if (y < targetY) y = Math.min(targetY, y + 0.9);
                    else { x += dirX * 0.5; z += dirZ * 0.5; }
                    if (ticks % 200 == 0) { double ang = Math.atan2(dirZ, dirX) + (rnd.nextDouble() - 0.5); dirX = Math.cos(ang); dirZ = Math.sin(ang); }
                    send(id("play", "serverbound", "move_player_pos"), new Buf().f64(x).f64(y).f64(z).u8(0));
                }
                case "crowd" -> {
                    x += dirX * 0.2; z += dirZ * 0.2;
                    if ((x - cx) * (x - cx) + (z - cz) * (z - cz) > 400 || rnd.nextInt(40) == 0) {
                        double ang = Math.atan2(cz - z, cx - x) + (rnd.nextDouble() - 0.5) * 2; dirX = Math.cos(ang); dirZ = Math.sin(ang);
                    }
                    float yaw = (float) Math.toDegrees(Math.atan2(-dirX, dirZ));
                    send(id("play", "serverbound", "move_player_pos_rot"), new Buf().f64(x).f64(y).f64(z).f32(yaw).f32(0).u8(1));
                    if (ticks % 10 == index % 10 && !players.isEmpty()) {
                        int target = players.iterator().next();
                        send(id("play", "serverbound", "swing"), new Buf().varInt(0));
                        send(id("play", "serverbound", "interact"), new Buf().varInt(target).varInt(1).bool(false));
                    }
                }
                case "factions", "spread", "mixed" -> {
                    // spread: first walk (10 b/s) to a random home within SPREAD blocks of spawn, then act like factions there.
                    if (mode.equals("spread") && !home) {
                        if (ticks == 1) {
                            double a = rnd.nextDouble() * Math.PI * 2, d = Math.sqrt(rnd.nextDouble()) * SPREAD;
                            cx = x + Math.cos(a) * d; cz = z + Math.sin(a) * d;
                        }
                        double dx = cx - x, dz = cz - z, len = Math.sqrt(dx * dx + dz * dz);
                        if (len <= 0.5) { x = cx; z = cz; home = true; }
                        else { x += dx / len * 0.5; z += dz / len * 0.5; }
                        send(id("play", "serverbound", "move_player_pos"), new Buf().f64(x).f64(y).f64(z).u8(1));
                        return;
                    }
                    // Both mixes reserve every tenth slot for PvP. Mixed AFK bots send only status updates.
                    boolean mixed = mode.equals("mixed");
                    int role = index % 10;
                    if (mixed ? index % 20 < 7 : role < 6) {
                        if (!mixed && ticks % 100 == index % 100) {
                            float yaw = rnd.nextFloat() * 360f - 180f;
                            send(id("play", "serverbound", "move_player_rot"), new Buf().f32(yaw).f32(0).u8(1));
                        } else if (ticks % 20 == index % 20) {
                            send(id("play", "serverbound", "move_player_status_only"), new Buf().u8(1));
                        }
                    } else {
                        x += dirX * 0.2; z += dirZ * 0.2;
                        if ((x - cx) * (x - cx) + (z - cz) * (z - cz) > 400 || rnd.nextInt(40) == 0) {
                            double ang = Math.atan2(cz - z, cx - x) + (rnd.nextDouble() - 0.5) * 2; dirX = Math.cos(ang); dirZ = Math.sin(ang);
                        }
                        float yaw = (float) Math.toDegrees(Math.atan2(-dirX, dirZ));
                        send(id("play", "serverbound", "move_player_pos_rot"), new Buf().f64(x).f64(y).f64(z).f32(yaw).f32(0).u8(1));
                        if (role == 9 && ticks % 10 == index % 10 && !players.isEmpty()) {
                            int target = players.iterator().next();
                            send(id("play", "serverbound", "swing"), new Buf().varInt(0));
                            send(id("play", "serverbound", "interact"), new Buf().varInt(target).varInt(1).bool(false));
                        }
                    }
                }
                default -> { if (ticks % 20 == 0) send(id("play", "serverbound", "move_player_pos"), new Buf().f64(x).f64(y).f64(z).u8(1)); }
            }
            flush();
        }

        double cy() { return 180; }

        synchronized void send(int packetId, Buf body) throws IOException {
            if (closed) return;
            Buf pkt = new Buf().varInt(packetId).raw(body.bytes());
            byte[] d = pkt.bytes();
            Buf frame = new Buf();
            if (threshold >= 0) {
                if (d.length >= threshold) {
                    Deflater def = new Deflater(); def.setInput(d); def.finish();
                    ByteArrayOutputStream bo = new ByteArrayOutputStream(); byte[] tmp = new byte[8192];
                    while (!def.finished()) bo.write(tmp, 0, def.deflate(tmp)); def.end();
                    Buf inner = new Buf().varInt(d.length).raw(bo.toByteArray());
                    frame.varInt(inner.size()).raw(inner.bytes());
                } else {
                    Buf inner = new Buf().varInt(0).raw(d);
                    frame.varInt(inner.size()).raw(inner.bytes());
                }
            } else frame.varInt(d.length).raw(d);
            out.write(frame.bytes());
        }

        synchronized void flush() throws IOException {
            if (closed || out.size() == 0) return;
            ByteBuffer b = ByteBuffer.wrap(out.toByteArray()); out.reset();
            while (b.hasRemaining()) if (ch.write(b) == 0) Thread.onSpinWait();
        }

        void close(String reason) {
            if (closed) return;
            closed = true;
            if (spawned) online.decrementAndGet();
            if (reason != null) { kicked.incrementAndGet(); kickReasons.computeIfAbsent(reason.length() > 80 ? reason.substring(0, 80) : reason, k -> new AtomicInteger()).incrementAndGet(); }
            try { if (ch != null) ch.close(); } catch (IOException ignored) {}
        }
    }

    static int readVarInt(DataInput in) throws IOException {
        int v = 0, s = 0, b;
        do { b = in.readUnsignedByte(); v |= (b & 0x7F) << s; s += 7; if (s > 35) throw new IOException("varint too big"); } while ((b & 0x80) != 0);
        return v;
    }
    static String readStr(DataInputStream in) throws IOException { byte[] b = new byte[readVarInt(in)]; in.readFully(b); return new String(b, StandardCharsets.UTF_8); }

    static final class Buf {
        final ByteArrayOutputStream bo = new ByteArrayOutputStream(64); final DataOutputStream o = new DataOutputStream(bo);
        Buf varInt(int v) { try { while ((v & ~0x7F) != 0) { o.writeByte((v & 0x7F) | 0x80); v >>>= 7; } o.writeByte(v); } catch (IOException e) { throw new UncheckedIOException(e); } return this; }
        Buf str(String s) { byte[] b = s.getBytes(StandardCharsets.UTF_8); varInt(b.length); return raw(b); }
        Buf u16(int v) { try { o.writeShort(v); } catch (IOException e) { throw new UncheckedIOException(e); } return this; }
        Buf u8(int v) { try { o.writeByte(v); } catch (IOException e) { throw new UncheckedIOException(e); } return this; }
        Buf bool(boolean v) { return u8(v ? 1 : 0); }
        Buf i32(int v) { try { o.writeInt(v); } catch (IOException e) { throw new UncheckedIOException(e); } return this; }
        Buf i64(long v) { try { o.writeLong(v); } catch (IOException e) { throw new UncheckedIOException(e); } return this; }
        Buf f32(float v) { try { o.writeFloat(v); } catch (IOException e) { throw new UncheckedIOException(e); } return this; }
        Buf f64(double v) { try { o.writeDouble(v); } catch (IOException e) { throw new UncheckedIOException(e); } return this; }
        Buf raw(byte[] b) { try { o.write(b); } catch (IOException e) { throw new UncheckedIOException(e); } return this; }
        byte[] bytes() { return bo.toByteArray(); }
        int size() { return bo.size(); }
    }
}
