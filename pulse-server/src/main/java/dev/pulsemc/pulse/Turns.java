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
