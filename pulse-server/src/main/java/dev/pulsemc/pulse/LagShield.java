package dev.pulsemc.pulse;

import java.util.HashMap;
import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.World;

/**
 * Lag Shield: during a sustained lag spike, lowers simulation distance (then view distance) one step at a time, and
 * restores them step by step once the server has been calm for a while. Fewer ticking and sent chunks is the
 * fastest relief a server can give itself without touching gameplay rules.
 */
public final class LagShield {

    private record Original(int simulation, int view) {}

    private static final Map<String, Original> ORIGINAL = new HashMap<>();
    private static long lastChange;
    private static long calmSince = -1L;

    private LagShield() {}

    /** Called once per second from the server tick. */
    public static void tick() {
        if (!ConfigManager.lagShieldEnabled) {
            if (!ORIGINAL.isEmpty()) {
                restoreAll();
            }
            return;
        }
        final double mspt = Bukkit.getAverageTickTime();
        final long now = System.currentTimeMillis();
        if (mspt >= ConfigManager.lagShieldLowerAbove) {
            calmSince = -1L;
            if (now - lastChange >= ConfigManager.lagShieldStepSeconds * 1000L && lowerOneStep()) {
                lastChange = now;
                System.out.println("[Pulse] Lag Shield: average tick " + String.format("%.1f", mspt) + " ms, lowered distances " + describe());
            }
            return;
        }
        if (ORIGINAL.isEmpty() || mspt > ConfigManager.lagShieldRestoreBelow) {
            calmSince = -1L;
            return;
        }
        if (calmSince < 0L) {
            calmSince = now;
        }
        if (now - calmSince >= ConfigManager.lagShieldRestoreAfterSeconds * 1000L
            && now - lastChange >= ConfigManager.lagShieldStepSeconds * 1000L && raiseOneStep()) {
            lastChange = now;
            System.out.println("[Pulse] Lag Shield: server recovered, restored distances " + describe());
        }
    }

    private static boolean lowerOneStep() {
        boolean changed = false;
        for (final World world : Bukkit.getWorlds()) {
            final int sim = world.getSimulationDistance();
            final int view = world.getViewDistance();
            ORIGINAL.putIfAbsent(world.getName(), new Original(sim, view));
            if (sim > ConfigManager.lagShieldMinSimulation) {
                world.setSimulationDistance(sim - 1);
                changed = true;
            } else if (view > ConfigManager.lagShieldMinView) {
                world.setViewDistance(view - 1);
                changed = true;
            }
        }
        return changed;
    }

    private static boolean raiseOneStep() {
        boolean changed = false;
        for (final World world : Bukkit.getWorlds()) {
            final Original original = ORIGINAL.get(world.getName());
            if (original == null) {
                continue;
            }
            final int sim = world.getSimulationDistance();
            final int view = world.getViewDistance();
            if (view < original.view()) {
                world.setViewDistance(view + 1);
                changed = true;
            } else if (sim < original.simulation()) {
                world.setSimulationDistance(sim + 1);
                changed = true;
            } else {
                ORIGINAL.remove(world.getName());
            }
        }
        return changed;
    }

    private static void restoreAll() {
        for (final World world : Bukkit.getWorlds()) {
            final Original original = ORIGINAL.get(world.getName());
            if (original != null) {
                world.setViewDistance(original.view());
                world.setSimulationDistance(original.simulation());
            }
        }
        ORIGINAL.clear();
    }

    private static String describe() {
        final StringBuilder builder = new StringBuilder();
        for (final World world : Bukkit.getWorlds()) {
            if (builder.length() > 0) {
                builder.append(", ");
            }
            builder.append(world.getName()).append(" sim=").append(world.getSimulationDistance()).append(" view=").append(world.getViewDistance());
        }
        return builder.toString();
    }
}
