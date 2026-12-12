package dev.pulsemc.pulse;

/**
 * When it is whose turn, for work that each entity, player or chunk only does every few ticks.
 * <p>
 * Spreading such work evenly (a few entities in every tick) keeps ticks equal, but on a server that is mostly idle it
 * is the expensive way: by the next tick the CPU has forgotten the code and the data, so every single turn pays for
 * loading them again. A full player tick took 15 us that way and a minecart tick 40 us, both many times their warm cost.
 * So everybody takes their turn in the same tick, up to a group size at which the work itself outweighs that. Larger
 * crowds are split into several groups, each with its own tick.
 */
public final class Turns {
    private static final int PLAYERS = 128, ENTITIES = 512, CHUNKS = 1024;

    private static int playerGroups = 1, entityGroups = 1;
    private static int countedTick, counted;

    private Turns() {}

    /** Tick offset of a player. */
    public static int player(final int id) {
        return ConfigManager.groupTurns ? id % playerGroups : id;
    }

    // Pulse - Spread heavy turns. The rare but heavy turns (every 40 ticks or more) would make one tick many times as long
    // as the others if everybody took them together. While ticks rest, ticks 1, 5, 9, ... of every 40 have the least to do:
    // the tracker runs on even ticks, the chunk loader on 0, 4, 8, ... and spawning on 3, 7, 11, ...

    /** Offset that puts a player's full tick (multiples of 40) on its turn: eight groups on quiet ticks, or all 40 ticks in crowds. */
    public static int fullTick(final int turn) {
        return canRest() ? 39 - 4 * (turn & 7) : turn % 40;
    }

    /** The same for something an entity does once per interval: spread over its quiet ticks. */
    public static int rareTurn(final int id, final int interval) {
        return ConfigManager.groupTurns ? interval - 1 - 4 * (id % Math.max(1, interval / 4)) : id;
    }

    /** The clock for spawning turns (multiples of 4 and 20). */
    public static long spawnClock(final long gameTime) {
        return canRest() ? net.minecraft.server.MinecraftServer.currentTick + 1L : gameTime;
    }

    /** The clock for recounting mobs: on tick 33 of every 40, which is nobody else's. */
    public static long spawnStateClock(final long gameTime) {
        return canRest() ? net.minecraft.server.MinecraftServer.currentTick + 7L : gameTime;
    }

    /** In how many groups all chunks get their random ticks within the interval: small ones, as each chunk stands for many ticks at once. */
    public static int randomTickGroups(final int chunks, final int interval) {
        return ConfigManager.groupTurns ? Math.min(interval, 1 + chunks / 64) : interval;
    }

    /** Tick offset of any other entity. */
    public static int entity(final int id) {
        return ConfigManager.groupTurns ? id % entityGroups : id;
    }

    /** Called by each world's tracker with the number of its entities. */
    public static synchronized void count(final int tick, final int entities) {
        if (tick != countedTick) {
            countedTick = tick;
            playerGroups = 1 + net.minecraft.server.MinecraftServer.getServer().getPlayerCount() / PLAYERS;
            entityGroups = 1 + counted / ENTITIES;
            counted = 0;
        }
        counted += entities;
    }

    /** Whether everybody takes their turn in the same tick, so that the ticks in between have next to nothing to do. */
    public static boolean canRest() {
        return ConfigManager.restTicks && ConfigManager.groupTurns && playerGroups == 1;
    }

    /** Whether {@link #canRest()} holds and all entities are in the same group. */
    public static boolean entitiesTogether() {
        return entityGroups == 1 && canRest();
    }

    /** In how many groups a list of chunks is worked through within the interval. */
    public static int chunkGroups(final int chunks, final int interval) {
        return ConfigManager.groupTurns ? Math.min(interval, 1 + chunks / CHUNKS) : interval;
    }

    /** The group whose turn it is in this step (0 to interval - 1) of the interval, or -1. Groups are spread over it evenly. */
    public static int chunkGroup(final int step, final int groups, final int interval) {
        final int group = step * groups / interval;
        return (group * interval + groups - 1) / groups == step ? group : -1;
    }
}
