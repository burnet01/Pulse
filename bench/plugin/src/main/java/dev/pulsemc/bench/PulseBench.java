package dev.pulsemc.bench;

import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import org.bukkit.*;
import org.bukkit.block.*;
import org.bukkit.block.data.Directional;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Benchmark harness: tick-time sampling + reproducible load scenarios. */
public final class PulseBench extends JavaPlugin implements Listener {
    private final double[] window = new double[20 * 60 * 10];
    private int count;
    private long windowStart = System.currentTimeMillis();
    private PrintWriter csv;
    private final List<Location> cannons = new ArrayList<>();
    private String label = "run";
    private org.bukkit.scheduler.BukkitTask reportTask;

    private final List<Location> worldPads = new ArrayList<>();
    private int joinCounter;

    @EventHandler public void onJoin(org.bukkit.event.player.PlayerJoinEvent event) {
        if (worldPads.isEmpty()) return;
        Location pad = worldPads.get(joinCounter++ % worldPads.size());
        if (pad != null) Bukkit.getScheduler().runTaskLater(this, () -> event.getPlayer().teleport(pad), 20);
    }

    @Override public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        try {
            Path p = getDataFolder().toPath(); Files.createDirectories(p);
            boolean fresh = !Files.exists(p.resolve("results.csv"));
            csv = new PrintWriter(new FileWriter(p.resolve("results.csv").toFile(), true), true);
            if (fresh) csv.println("time,label,players,entities,chunks,ticks,avg_ms,p50,p95,p99,max,tps,min");
        } catch (IOException e) { throw new RuntimeException(e); }
        // Report MSPT every 30s (restarted on each label so samples align with the measured window)
        reportTask = Bukkit.getScheduler().runTaskTimer(this, this::report, 600, 600);
        // Cannon simulation: every 40 ticks, each cannon spot gets a volley of primed TNT into water.
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (Location l : cannons) for (int i = 0; i < 12; i++) l.getWorld().spawn(l, TNTPrimed.class, t -> t.setFuseTicks(20));
        }, 40, 40);
    }

    @EventHandler public void onTick(ServerTickEndEvent e) {
        if (count < window.length) window[count++] = e.getTickDuration();
    }

    private void report() {
        if (count == 0) return;
        double[] s = Arrays.copyOf(window, count); Arrays.sort(s);
        double sum = 0; for (double d : s) sum += d;
        long secs = Math.max(1, (System.currentTimeMillis() - windowStart) / 1000);
        int entities = 0, chunks = 0;
        for (World w : Bukkit.getWorlds()) { entities += w.getEntityCount(); chunks += w.getChunkCount(); }
        String line = String.format(Locale.ROOT, "%d,%s,%d,%d,%d,%d,%.3f,%.3f,%.3f,%.3f,%.3f,%.2f,%.3f",
                System.currentTimeMillis() / 1000, label, Bukkit.getOnlinePlayers().size(), entities, chunks, count,
                sum / count, pct(s, .5), pct(s, .95), pct(s, .99), s[s.length - 1], Math.min(20.0, count / (double) secs), s[0]);
        csv.println(line);
        getLogger().info("[bench] " + line);
        try { // share of player ticks that ran on several threads
            double share = (double) Class.forName("dev.pulsemc.pulse.ParallelPlayers").getMethod("takeQuietShare").invoke(null);
            if (share > 0) getLogger().info(String.format(java.util.Locale.ROOT, "[bench] %.1f%% of player ticks ran in parallel", share * 100));
        } catch (ReflectiveOperationException ignored) {} // older Pulse build
        count = 0; windowStart = System.currentTimeMillis();
    }

    private static double pct(double[] s, double p) { return s[Math.min(s.length - 1, (int) (s.length * p))]; }

    @Override public boolean onCommand(CommandSender sender, Command cmd, String l, String[] args) {
        if (args.length == 0) return false;
        World w = Bukkit.getWorlds().get(0);
        switch (args[0]) {
            case "label" -> {
                report(); // flush the previous label's partial window
                label = args[1]; count = 0; windowStart = System.currentTimeMillis();
                reportTask.cancel();
                reportTask = Bukkit.getScheduler().runTaskTimer(this, this::report, 600, 600);
                sender.sendMessage("label=" + label);
            }
            case "factions" -> {
                int bases = Integer.parseInt(args[1]);
                Location spawn = w.getSpawnLocation();
                int side = (int) Math.ceil(Math.sqrt(bases));
                for (int i = 0; i < bases; i++) {
                    int bx = spawn.getBlockX() + (i % side - side / 2) * 48, bz = spawn.getBlockZ() + (i / side - side / 2) * 48;
                    buildBase(w, bx, bz);
                }
                sender.sendMessage("built " + bases + " bases");
            }
            case "platform" -> {
                // Flat 64x64 stone pad at spawn with 6 blocks of air above, so crowd bots can walk without terrain collisions.
                Location sp = w.getSpawnLocation();
                int y = sp.getBlockY() - 1, r = args.length > 1 ? Integer.parseInt(args[1]) : 32;
                for (int x = -r; x < r; x++) for (int z = -r; z < r; z++) {
                    w.getBlockAt(sp.getBlockX() + x, y, sp.getBlockZ() + z).setType(Material.STONE, false);
                    for (int dy = 1; dy <= 6; dy++) w.getBlockAt(sp.getBlockX() + x, y + dy, sp.getBlockZ() + z).setType(Material.AIR, false);
                }
                w.setSpawnLocation(sp.getBlockX(), y + 1, sp.getBlockZ());
                sender.sendMessage("platform at y=" + (y + 1));
            }
            case "clear" -> { cannons.clear(); sender.sendMessage("cannons cleared"); }
            case "villagers" -> {
                // N villagers with beds and workstations in a 40x40 pen at spawn, so brain AI and sensors run near players.
                int n = Integer.parseInt(args[1]);
                Location sp = w.getSpawnLocation();
                int y = w.getHighestBlockYAt(sp.getBlockX() + 40, sp.getBlockZ()) + 1;
                int cx = sp.getBlockX() + 40, cz = sp.getBlockZ();
                for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) w.getChunkAt((cx >> 4) + dx, (cz >> 4) + dz).setForceLoaded(true);
                for (int x = -20; x <= 20; x++) for (int z = -20; z <= 20; z++) {
                    w.getBlockAt(cx + x, y - 1, cz + z).setType(Material.STONE, false);
                    for (int dy = 0; dy <= 4; dy++) w.getBlockAt(cx + x, y + dy, cz + z).setType(Material.AIR, false);
                    if (Math.abs(x) == 20 || Math.abs(z) == 20) w.getBlockAt(cx + x, y, cz + z).setType(Material.OAK_FENCE, false);
                }
                Material[] jobs = {Material.COMPOSTER, Material.LECTERN, Material.BARREL, Material.SMOKER, Material.BLAST_FURNACE, Material.CARTOGRAPHY_TABLE};
                for (int i = 0; i < 24; i++) w.getBlockAt(cx - 18 + (i % 12) * 3, y, cz - 18 + (i / 12) * 36).setType(jobs[i % jobs.length]);
                for (int i = 0; i < n; i++) {
                    Location vl = new Location(w, cx - 18 + (i * 7) % 36 + 0.5, y, cz - 16 + (i * 13) % 32 + 0.5);
                    w.spawn(vl, Villager.class, v -> { v.setPersistent(true); v.setRemoveWhenFarAway(false); });
                }
                sender.sendMessage("spawned " + n + " villagers at " + cx + "," + y + "," + cz);
            }
            case "worlds" -> {
                // Spread joining players over overworld / nether / end (round robin) onto flat pads.
                worldPads.clear();
                worldPads.add(null);
                for (World other : Bukkit.getWorlds()) {
                    if (other.getEnvironment() == World.Environment.NORMAL) continue;
                    int y = other.getEnvironment() == World.Environment.NETHER ? 100 : 80;
                    int bx = 0, bz = other.getEnvironment() == World.Environment.THE_END ? 400 : 0;
                    for (int x = -32; x < 32; x++) for (int z = -32; z < 32; z++) {
                        other.getBlockAt(bx + x, y - 1, bz + z).setType(Material.STONE, false);
                        for (int dy = 0; dy <= 6; dy++) other.getBlockAt(bx + x, y + dy, bz + z).setType(Material.AIR, false);
                    }
                    worldPads.add(new Location(other, bx + 0.5, y, bz + 0.5));
                }
                sender.sendMessage("world pads: " + worldPads.size());
            }
            default -> { return false; }
        }
        return true;
    }

    /** One factions-style base: spawners, a perpetual hopper ring, an observer clock driving pistons, and a TNT water pool. */
    private void buildBase(World w, int bx, int bz) {
        int y = w.getHighestBlockYAt(bx, bz) + 1;
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) w.getChunkAt((bx >> 4) + dx, (bz >> 4) + dz).setForceLoaded(true);
        // platform
        for (int x = -12; x <= 12; x++) for (int z = -12; z <= 12; z++) w.getBlockAt(bx + x, y - 1, bz + z).setType(Material.STONE, false);

        // 8 spawners on a row (zombies, skeletons, blazes, iron golems are typical)
        EntityType[] types = {EntityType.ZOMBIE, EntityType.SKELETON, EntityType.BLAZE, EntityType.PIG, EntityType.COW, EntityType.SPIDER, EntityType.CREEPER, EntityType.IRON_GOLEM};
        for (int i = 0; i < 8; i++) {
            Block b = w.getBlockAt(bx - 10 + i * 2, y, bz - 10);
            b.setType(Material.SPAWNER, false);
            CreatureSpawner cs = (CreatureSpawner) b.getState();
            cs.setSpawnedType(types[i]); cs.setRequiredPlayerRange(256); cs.setMaxNearbyEntities(16); cs.setSpawnCount(4);
            cs.setMinSpawnDelay(100); cs.setMaxSpawnDelay(200);
            cs.update(true, false);
        }

        // perpetual hopper ring (4x4 perimeter = 12 hoppers) with items cycling forever
        int hx = bx + 2, hz = bz + 2;
        int[][] ring = {{0,0},{1,0},{2,0},{3,0},{3,1},{3,2},{3,3},{2,3},{1,3},{0,3},{0,2},{0,1}};
        BlockFace[] face = {BlockFace.EAST,BlockFace.EAST,BlockFace.EAST,BlockFace.SOUTH,BlockFace.SOUTH,BlockFace.SOUTH,BlockFace.WEST,BlockFace.WEST,BlockFace.WEST,BlockFace.NORTH,BlockFace.NORTH,BlockFace.NORTH};
        for (int i = 0; i < ring.length; i++) {
            Block b = w.getBlockAt(hx + ring[i][0], y, hz + ring[i][1]);
            b.setType(Material.HOPPER, false);
            org.bukkit.block.data.type.Hopper d = (org.bukkit.block.data.type.Hopper) b.getBlockData();
            d.setFacing(face[i]); b.setBlockData(d, false);
            ((Hopper) b.getState()).getInventory().addItem(new ItemStack(Material.COBBLESTONE, 5), new ItemStack(Material.DIAMOND, 5));
        }
        // a hopper line of 20 pulling from a chest that we keep full (item churn)
        for (int i = 0; i < 20; i++) {
            Block b = w.getBlockAt(bx - 10 + i, y, bz + 8);
            b.setType(Material.HOPPER, false);
            org.bukkit.block.data.type.Hopper d = (org.bukkit.block.data.type.Hopper) b.getBlockData();
            d.setFacing(BlockFace.EAST); b.setBlockData(d, false);
        }
        Block chest = w.getBlockAt(bx + 10, y, bz + 8); chest.setType(Material.CHEST, false);
        Block src = w.getBlockAt(bx - 10, y + 1, bz + 8); src.setType(Material.CHEST, false);
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            if (src.getState() instanceof Chest c) c.getInventory().addItem(new ItemStack(Material.SUGAR_CANE, 16));
            if (chest.getState() instanceof Chest c) c.getInventory().clear();
        }, 20, 20);

        // observer clock driving a redstone line + 8 pistons (sugar cane farm style)
        int ox = bx - 10, oz = bz + 4;
        Block o1 = w.getBlockAt(ox, y, oz), o2 = w.getBlockAt(ox + 1, y, oz);
        o1.setType(Material.OBSERVER, false); o2.setType(Material.OBSERVER, false);
        Directional d1 = (Directional) o1.getBlockData(); d1.setFacing(BlockFace.EAST); o1.setBlockData(d1, false);
        Directional d2 = (Directional) o2.getBlockData(); d2.setFacing(BlockFace.WEST); o2.setBlockData(d2, false);
        for (int i = 2; i < 18; i++) w.getBlockAt(ox + i, y, oz).setType(Material.REDSTONE_WIRE, false);
        for (int i = 2; i < 18; i += 2) {
            Block p = w.getBlockAt(ox + i, y, oz + 1); p.setType(Material.PISTON, false);
            Directional pd = (Directional) p.getBlockData(); pd.setFacing(BlockFace.SOUTH); p.setBlockData(pd, false);
            w.getBlockAt(ox + i, y, oz + 3).setType(Material.SUGAR_CANE, false);
        }
        o1.setType(Material.OBSERVER, true); // kick the clock

        // water pool for TNT
        for (int x = 6; x <= 10; x++) for (int z = -10; z <= -6; z++) {
            w.getBlockAt(bx + x, y - 1, bz + z).setType(Material.OBSIDIAN, false);
            w.getBlockAt(bx + x, y, bz + z).setType(Material.WATER, false);
        }
        cannons.add(new Location(w, bx + 8.5, y, bz - 7.5));
    }

    @Override public void onDisable() { if (csv != null) csv.close(); }
}
