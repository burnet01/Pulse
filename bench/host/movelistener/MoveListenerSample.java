package dev.pulsemc.bench;

import java.util.*;
import org.bukkit.Location;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Stands in for the plugins most servers have on PlayerMoveEvent: a region plugin that looks up the region when a player
 * enters another block (and can cancel the move), and a movement check that tracks each player's speed on every move.
 * Off until "/movelistener on", so one server can be measured with and without it.
 */
public final class MoveListenerSample extends JavaPlugin implements Listener {
    private record Region(int minX, int minZ, int maxX, int maxZ, boolean entry) {}

    private final Map<Long, List<Region>> regions = new HashMap<>(); // by chunk
    private final Map<UUID, double[]> speeds = new HashMap<>();
    private long calls, blockChanges;

    @Override public void onEnable() {
        // 8x8 block plots around spawn, every one open, so nothing is cancelled and the movement stays the same.
        for (int x = -128; x < 128; x += 8) for (int z = -128; z < 128; z += 8)
            regions.computeIfAbsent(key(x >> 4, z >> 4), k -> new ArrayList<>()).add(new Region(x, z, x + 7, z + 7, true));
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        HandlerList.unregisterAll((Listener) this);
        if (args.length > 0 && args[0].equals("on")) getServer().getPluginManager().registerEvents(this, this);
        sender.sendMessage("PlayerMoveEvent listeners: " + PlayerMoveEvent.getHandlerList().getRegisteredListeners().length
            + " (events seen so far: " + calls + ", into another block: " + blockChanges + ")");
        return true;
    }

    private static long key(int x, int z) { return (long) x << 32 | z & 0xFFFFFFFFL; }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onRegionMove(PlayerMoveEvent event) {
        calls++;
        Location from = event.getFrom(), to = event.getTo();
        if (from.getBlockX() == to.getBlockX() && from.getBlockY() == to.getBlockY() && from.getBlockZ() == to.getBlockZ()) return;
        blockChanges++;
        for (Region r : regions.getOrDefault(key(to.getBlockX() >> 4, to.getBlockZ() >> 4), List.of())) {
            if (to.getBlockX() >= r.minX && to.getBlockX() <= r.maxX && to.getBlockZ() >= r.minZ && to.getBlockZ() <= r.maxZ
                && !r.entry && !event.getPlayer().hasPermission("region.bypass")) event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpeedCheck(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        double dx = event.getTo().getX() - event.getFrom().getX(), dz = event.getTo().getZ() - event.getFrom().getZ();
        double[] speed = speeds.computeIfAbsent(player.getUniqueId(), k -> new double[1]);
        speed[0] = speed[0] * 0.9 + Math.sqrt(dx * dx + dz * dz) * 0.1;
        if (speed[0] > 5 && !player.isFlying() && !player.isInsideVehicle()) getLogger().warning(player.getName() + " moves fast");
    }

    @EventHandler public void onQuit(PlayerQuitEvent event) { speeds.remove(event.getPlayer().getUniqueId()); }
}
