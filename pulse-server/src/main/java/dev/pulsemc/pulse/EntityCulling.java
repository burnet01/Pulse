package dev.pulsemc.pulse;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;

/**
 * Raytrace entity culling (opt-in): an entity is not sent to a player while every line of sight from the player's
 * eyes to the entity is blocked by full opaque blocks. Saves bandwidth and blinds entity-ESP / wallhacks. Checked
 * on every full tracker pass, so an entity appears within a few ticks of becoming visible.
 */
public final class EntityCulling {

    private EntityCulling() {}

    /** True if the entity is provably hidden from the viewer by opaque blocks. */
    public static boolean isCulled(final ServerPlayer viewer, final Entity entity) {
        if (!ConfigManager.entityCulling || entity == viewer || viewer.isSpectator()) {
            return false;
        }
        if (ConfigManager.entityCullingPlayersOnly && !(entity instanceof Player)) {
            return false;
        }
        if (entity.isPassenger() || entity.isVehicle() || viewer.isPassenger() || entity.isCurrentlyGlowing()) {
            return false;
        }
        final AABB box = entity.getBoundingBox();
        if (box.getXsize() > 4.0 || box.getYsize() > 4.0) {
            return false; // big entities (dragons, ghasts): not worth the false-hide risk
        }
        final double ex = viewer.getX();
        final double ey = viewer.getEyeY();
        final double ez = viewer.getZ();
        final double cx = (box.minX + box.maxX) * 0.5;
        final double cy = (box.minY + box.maxY) * 0.5;
        final double cz = (box.minZ + box.maxZ) * 0.5;
        final double dx = cx - ex;
        final double dy = cy - ey;
        final double dz = cz - ez;
        final double min = ConfigManager.entityCullingMinDistance;
        if (dx * dx + dy * dy + dz * dz <= min * min) {
            return false;
        }
        if (!(viewer.level() instanceof ServerLevel level) || entity.level() != level) {
            return false;
        }
        // Results are cached per entity (an entity is handled by one tracker thread at a time): visible for a while,
        // hidden only briefly so entities appear quickly when they come into view.
        final int now = net.minecraft.server.MinecraftServer.currentTick;
        it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap cache = entity.pulse$cullCache;
        if (cache == null) {
            cache = entity.pulse$cullCache = new it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap();
        } else if (cache.size() > 512) {
            cache.clear();
        }
        final int cached = cache.get(viewer.getId());
        if (cached != 0 && now < Math.abs(cached)) {
            return cached < 0;
        }
        final boolean culled = computeCulled(level, ex, ey, ez, box, cx, cy, cz);
        cache.put(viewer.getId(), culled ? -(now + ConfigManager.entityCullingHiddenTicks) : now + ConfigManager.entityCullingVisibleTicks);
        return culled;
    }

    private static boolean computeCulled(final ServerLevel level, final double ex, final double ey, final double ez, final AABB box,
                                         final double cx, final double cy, final double cz) {
        // Visible if any ray reaches the entity: top, centre, bottom, then the four (slightly enlarged) side corners.
        final double top = box.maxY - 0.05;
        final double bottom = box.minY + 0.05;
        if (clear(level, ex, ey, ez, cx, top, cz) || clear(level, ex, ey, ez, cx, cy, cz) || clear(level, ex, ey, ez, cx, bottom, cz)) {
            return false;
        }
        final double minX = box.minX - 0.4;
        final double maxX = box.maxX + 0.4;
        final double minZ = box.minZ - 0.4;
        final double maxZ = box.maxZ + 0.4;
        return !clear(level, ex, ey, ez, minX, cy, minZ) && !clear(level, ex, ey, ez, maxX, cy, minZ)
            && !clear(level, ex, ey, ez, minX, cy, maxZ) && !clear(level, ex, ey, ez, maxX, cy, maxZ);
    }

    // Voxel walk (Amanatides-Woo) from a to b; false at the first full opaque block. Unloaded chunks count as open.
    private static boolean clear(final ServerLevel level, final double ax, final double ay, final double az,
                                 final double bx, final double by, final double bz) {
        int x = floor(ax);
        int y = floor(ay);
        int z = floor(az);
        final int endX = floor(bx);
        final int endY = floor(by);
        final int endZ = floor(bz);
        final double dx = bx - ax;
        final double dy = by - ay;
        final double dz = bz - az;
        final int stepX = dx > 0 ? 1 : (dx < 0 ? -1 : 0);
        final int stepY = dy > 0 ? 1 : (dy < 0 ? -1 : 0);
        final int stepZ = dz > 0 ? 1 : (dz < 0 ? -1 : 0);
        final double deltaX = stepX == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dx);
        final double deltaY = stepY == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dy);
        final double deltaZ = stepZ == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dz);
        double maxX = stepX == 0 ? Double.MAX_VALUE : deltaX * (stepX > 0 ? (x + 1 - ax) : (ax - x));
        double maxY = stepY == 0 ? Double.MAX_VALUE : deltaY * (stepY > 0 ? (y + 1 - ay) : (ay - y));
        double maxZ = stepZ == 0 ? Double.MAX_VALUE : deltaZ * (stepZ > 0 ? (z + 1 - az) : (az - z));
        final int minY = level.getMinY();
        final int maxBuild = level.getMaxY();
        LevelChunk chunk = null;
        int chunkX = Integer.MIN_VALUE;
        int chunkZ = Integer.MIN_VALUE;
        final net.minecraft.core.BlockPos.MutableBlockPos pos = new net.minecraft.core.BlockPos.MutableBlockPos();
        int guard = 512;
        while (guard-- > 0) {
            if (Math.min(Math.min(maxX, maxY), maxZ) > 1.0) {
                return true; // the next block boundary is past the end point
            }
            if (maxX < maxY) {
                if (maxX < maxZ) {
                    x += stepX;
                    maxX += deltaX;
                } else {
                    z += stepZ;
                    maxZ += deltaZ;
                }
            } else if (maxY < maxZ) {
                y += stepY;
                maxY += deltaY;
            } else {
                z += stepZ;
                maxZ += deltaZ;
            }
            if (x == endX && y == endY && z == endZ) {
                return true; // reached the target's own block
            }
            if (y < minY || y > maxBuild) {
                continue;
            }
            final int cx = x >> 4;
            final int cz = z >> 4;
            if (cx != chunkX || cz != chunkZ) {
                chunkX = cx;
                chunkZ = cz;
                chunk = level.getChunkIfLoaded(cx, cz);
            }
            if (chunk == null) {
                continue;
            }
            if (chunk.getBlockState(pos.set(x, y, z)).isSolidRender()) {
                return false;
            }
        }
        return true;
    }

    private static int floor(final double value) {
        final int i = (int) value;
        return value < i ? i - 1 : i;
    }
}
