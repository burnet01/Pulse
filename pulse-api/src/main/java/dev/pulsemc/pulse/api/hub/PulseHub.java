package dev.pulsemc.pulse.api.hub;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.bukkit.World;
import org.bukkit.util.BoundingBox;
import org.jetbrains.annotations.NotNull;

/**
 * Hub mode: inside hub areas, each player only sees their nearest {@link #getMaxVisiblePlayers()} other players.
 * <p>
 * In a crowded spawn every player normally tracks every other player, so server work and packets grow with the
 * square of the player count. With a cap, they grow with players x cap instead. Players outside hub areas, and
 * players inside looking at players outside, are not affected.
 * <p>
 * Areas set in pulse.yml (hub.areas) are registered here on load; plugins can add their own at any time.
 */
public final class PulseHub {

    /** A hub area: a box (only X and Z are used) in one world, by world name. */
    public record Area(@NotNull String world, double minX, double minZ, double maxX, double maxZ) {
        public boolean contains(final String world, final double x, final double z) {
            return this.world.equals(world) && x >= this.minX && x <= this.maxX && z >= this.minZ && z <= this.maxZ;
        }
    }

    private static final List<Area> AREAS = new CopyOnWriteArrayList<>();
    private static final List<Area> CONFIG_AREAS = new CopyOnWriteArrayList<>();
    private static volatile int maxVisiblePlayers = 150;
    private static volatile boolean enabled = true;

    private PulseHub() {}

    /** Adds a hub area covering the X/Z extent of the box in the given world. */
    public static void addArea(@NotNull final World world, @NotNull final BoundingBox box) {
        AREAS.add(new Area(world.getName(), box.getMinX(), box.getMinZ(), box.getMaxX(), box.getMaxZ()));
    }

    /** Makes the whole world a hub. */
    public static void addWorld(@NotNull final World world) {
        AREAS.add(new Area(world.getName(), Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY));
    }

    /** Removes every plugin-added area in the given world (config areas stay). */
    public static void removeAreas(@NotNull final World world) {
        AREAS.removeIf(area -> area.world().equals(world.getName()));
    }

    /** Removes every plugin-added area (config areas stay). */
    public static void clearAreas() {
        AREAS.clear();
    }

    /** How many other players a player in a hub area can see (the nearest ones). 0 or less = no cap. */
    public static int getMaxVisiblePlayers() {
        return maxVisiblePlayers;
    }

    public static void setMaxVisiblePlayers(final int max) {
        maxVisiblePlayers = max;
    }

    public static boolean isEnabled() {
        return enabled;
    }

    public static void setEnabled(final boolean value) {
        enabled = value;
    }

    /** Whether hub mode is on and there is any hub area. */
    public static boolean isInUse() {
        return enabled && maxVisiblePlayers > 0 && !(CONFIG_AREAS.isEmpty() && AREAS.isEmpty());
    }

    /** Whether the position is inside any hub area. */
    public static boolean isInHub(@NotNull final String world, final double x, final double z) {
        if (!enabled || maxVisiblePlayers <= 0) {
            return false;
        }
        for (final Area area : CONFIG_AREAS) {
            if (area.contains(world, x, z)) {
                return true;
            }
        }
        for (final Area area : AREAS) {
            if (area.contains(world, x, z)) {
                return true;
            }
        }
        return false;
    }

    /** Server use: replaces the areas loaded from pulse.yml. */
    public static void setConfigAreas(@NotNull final List<Area> areas) {
        CONFIG_AREAS.clear();
        CONFIG_AREAS.addAll(areas);
    }
}
