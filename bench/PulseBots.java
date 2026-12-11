import java.io.*;
import java.net.*;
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
 */
public class PulseBots {
    static String host; static int port, protocol;
    static Map<String, Integer> ids = new HashMap<>();
    static String mode;
    static final AtomicInteger online = new AtomicInteger(), failed = new AtomicInteger(), kicked = new AtomicInteger();
    static final AtomicLong bytesIn = new AtomicLong();
    static final List<Bot> bots = new CopyOnWriteArrayList<>();
    static final Map<String, AtomicInteger> kickReasons = new ConcurrentHashMap<>();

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
        Path reg = Path.of(a[3]).resolveSibling("registries.json");
        if (Files.exists(reg)) {
            String r = Files.readString(reg);
            int et = r.indexOf("\"minecraft:entity_type\"");
            Matcher m = Pattern.compile("\"minecraft:player\"\\s*:\\s*\\{\\s*\"protocol_id\"\\s*:\\s*(\\d+)").matcher(r);
            if (et >= 0 && m.find(et)) Bot.playerTypeId = Integer.parseInt(m.group(1));
        }
        int count = Integer.parseInt(a[4]); double perSec = Double.parseDouble(a[5]); mode = a[6];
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

        long start = System.nanoTime();
        for (int i = 0; i < count; i++) {
            Bot b = new Bot(prefix + i, i);
            bots.add(b);
            Thread.ofVirtual().start(b::run);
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
        for (Bot b : bots) b.close(null);
        System.out.println("[bots] done. kick reasons: " + kickReasons);
        System.exit(0);
    }

    static final class Bot {
        final String name; final int index; final Random rnd;
        Socket sock; DataInputStream in; OutputStream out;
        int threshold = -1; volatile String state = "login"; volatile boolean closed;
        double x, y, z; volatile boolean spawned;
        double dirX, dirZ, cx, cz; int ticks;
        boolean home; // spread mode: reached its own home spot
        final Set<Integer> players = ConcurrentHashMap.newKeySet();

        Bot(String name, int index) { this.name = name; this.index = index; this.rnd = new Random(index * 31L + 7); }

        void run() {
            try {
                sock = new Socket();
                sock.setTcpNoDelay(true);
                sock.connect(new InetSocketAddress(host, port), 10000);
                in = new DataInputStream(new BufferedInputStream(sock.getInputStream(), 1 << 16));
                out = new BufferedOutputStream(sock.getOutputStream(), 4096);
                Buf hs = new Buf(); hs.varInt(protocol).str(host).u16(port).varInt(2);
                send(id("handshake", "serverbound", "intention"), hs);
                Buf hello = new Buf(); hello.str(name);
                UUID u = UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
                hello.i64(u.getMostSignificantBits()).i64(u.getLeastSignificantBits());
                send(id("login", "serverbound", "hello"), hello);
                flush();
                while (!closed) readPacket();
            } catch (Throwable t) {
                if (!closed) { if (!spawned) failed.incrementAndGet(); close("io " + t.getClass().getSimpleName() + ": " + t.getMessage()); }
            }
        }

        void readPacket() throws IOException {
            int len = readVarInt(in);
            bytesIn.addAndGet(len);
            byte[] data;
            if (threshold >= 0) {
                int[] n = new int[1];
                int dataLen = peekVarInt(n);
                int rest = len - n[0];
                if (dataLen == 0) { data = new byte[rest]; in.readFully(data); }
                else {
                    // Only inflate if the packet might be one we care about: we can't know the id without inflating,
                    // but all packets we need are tiny (< threshold) and thus never compressed, except add_entity bundles.
                    in.skipNBytes(rest);
                    return;
                }
            } else { data = new byte[len]; in.readFully(data); }
            handle(new DataInputStream(new ByteArrayInputStream(data)));
        }

        int peekVarInt(int[] bytes) throws IOException {
            int v = 0, s = 0, b, n = 0;
            do { b = in.readUnsignedByte(); n++; v |= (b & 0x7F) << s; s += 7; } while ((b & 0x80) != 0);
            bytes[0] = n; return v;
        }

        void handle(DataInputStream p) throws IOException {
            int pid = readVarInt(p);
            switch (state) {
                case "login" -> {
                    if (pid == id("login", "clientbound", "login_compression")) threshold = readVarInt(p);
                    else if (pid == id("login", "clientbound", "login_finished")) {
                        send(id("login", "serverbound", "login_acknowledged"), new Buf()); flush(); state = "configuration";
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
                        send(id("configuration", "serverbound", "finish_configuration"), new Buf()); flush(); state = "play";
                    } else if (pid == id("configuration", "clientbound", "disconnect")) close("config kick");
                }
                case "play" -> {
                    if (pid == id("play", "clientbound", "keep_alive")) {
                        send(id("play", "serverbound", "keep_alive"), new Buf().i64(p.readLong())); flush();
                    } else if (pid == id("play", "clientbound", "ping")) {
                        send(id("play", "serverbound", "pong"), new Buf().i32(p.readInt())); flush();
                    } else if (pid == id("play", "clientbound", "player_position")) {
                        int tp = readVarInt(p);
                        double nx = p.readDouble(), ny = p.readDouble(), nz = p.readDouble();
                        p.readDouble(); p.readDouble(); p.readDouble(); p.readFloat(); p.readFloat();
                        int rel = p.readInt();
                        x = (rel & 1) != 0 ? x + nx : nx; y = (rel & 2) != 0 ? y + ny : ny; z = (rel & 4) != 0 ? z + nz : nz;
                        send(id("play", "serverbound", "accept_teleportation"), new Buf().varInt(tp));
                        if (!spawned) {
                            spawned = true; online.incrementAndGet();
                            cx = x; cz = z;
                            double ang = rnd.nextDouble() * Math.PI * 2; dirX = Math.cos(ang); dirZ = Math.sin(ang);
                            send(id("play", "serverbound", "player_loaded"), new Buf());
                        }
                        flush();
                    } else if (pid == id("play", "clientbound", "chunk_batch_finished")) {
                        send(id("play", "serverbound", "chunk_batch_received"), new Buf().f32(20f)); flush();
                    } else if (pid == id("play", "clientbound", "add_entity")) {
                        int eid = readVarInt(p); p.readLong(); p.readLong();
                        int type = readVarInt(p);
                        if (type == playerType()) players.add(eid);
                    } else if (pid == id("play", "clientbound", "remove_entities")) {
                        int n = readVarInt(p); for (int i = 0; i < n; i++) players.remove(readVarInt(p));
                    } else if (pid == id("play", "clientbound", "disconnect")) {
                        close("kicked");
                    } else if (pid == id("play", "clientbound", "start_configuration")) {
                        send(id("play", "serverbound", "configuration_acknowledged"), new Buf()); flush(); state = "configuration";
                    }
                }
            }
        }

        static final double SPREAD = Double.parseDouble(System.getProperty("spread", "150"));
        static int playerTypeId = -1;
        static int playerType() { return playerTypeId; }

        void tick() throws IOException {
            if (!spawned || closed) return;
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
                case "factions", "spread" -> {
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
                    // Realistic mix: 60% mostly idle (status packet every second, look around now and then),
                    // 30% walking around spawn, 10% fighting (walk + attack). Roles are fixed per bot index.
                    int role = index % 10;
                    if (role < 6) {
                        if (ticks % 100 == index % 100) {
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

        synchronized void flush() throws IOException { if (!closed) out.flush(); }

        void close(String reason) {
            if (closed) return;
            closed = true;
            if (spawned) online.decrementAndGet();
            if (reason != null) { kicked.incrementAndGet(); kickReasons.computeIfAbsent(reason.length() > 80 ? reason.substring(0, 80) : reason, k -> new AtomicInteger()).incrementAndGet(); }
            try { if (sock != null) sock.close(); } catch (IOException ignored) {}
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
