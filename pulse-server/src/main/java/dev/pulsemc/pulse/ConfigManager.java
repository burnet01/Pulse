package dev.pulsemc.pulse;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

public class ConfigManager {
    private static final File FILE = new File("pulse.yml");
    private static final MiniMessage mm = MiniMessage.miniMessage();

    public static final List<Component> lastLoadReport = new ArrayList<>();

    public static boolean enabled = true;

    // Batching
    public static BatchingMode batchingMode = BatchingMode.SMART_EXECUTION;
    public static int flushInterval = 25;
    public static int maxBatchSize = 4096;
    public static int maxBatchBytes = 1460;
    public static int safetyMargin = 64;
    public static List<String> instantPackets = new ArrayList<>();

    // Optimization
    public static boolean optOffsets = true;
    public static boolean optExplosions = true;
    public static int optExplosionThreshold = 512;

    // Performance - Dynamic activation of brain (aggressive by default)
    public static boolean dabEnabled = true;
    public static int dabStartDistance = 12;
    public static double dabStartDistanceSquared = 144;
    public static int dabMaxTickFreq = 20;
    public static int dabActivationDistMod = 8;
    public static java.util.Set<net.minecraft.world.entity.EntityType<?>> dabBlacklist = java.util.Collections.emptySet();

    // Performance - Mob AI mode (0 = vanilla, 1 = no-ai, 2 = frozen)
    public static int mobAiMode = 0;
    public static int randomTickRange = 4;
    public static int spawnChunkRange = 4;
    public static java.util.Set<net.minecraft.world.entity.EntityType<?>> mobAiExempt = java.util.Collections.emptySet();

    // Performance - Entities
    public static boolean skipIdleTravel = true;
    public static boolean restingMinecarts = true;
    public static boolean sleepingEntities = true;
    public static boolean skipSameSectionMoveChecks = true;
    public static boolean skipVerticalPlayerAreaUpdates = true;
    public static boolean shortCircuitSpawnDistance = true;
    public static boolean directStationaryContacts = true;
    public static boolean shortMovementContacts = true;
    public static boolean localSpawnPlayerDistance = true;
    public static boolean staggerIdleMobGoals = true;

    // Performance - Waypoints (locator bar)
    public static int waypointUpdateInterval = 10;
    public static boolean locatorBar = false;

    // Performance - Chunk sending
    public static boolean sharedChunkPackets = true;

    // Performance - Network
    public static boolean networkOutbox = true;
    public static int hubRefreshInterval = 20;
    public static boolean reuseOutboxBatches = true;
    public static boolean reserveReusedOutboxCapacity = true;
    public static boolean inPlacePacketFraming = false;
    public static boolean fastBroadcast = true;
    public static boolean sharedFrames = true;
    public static boolean aggregateBroadcastMetrics = true;
    public static boolean fastLocalSoundBroadcast = true;

    // Performance - Login
    public static boolean asyncPlayerDataPrefetch = true;

    // Performance - Players
    public static boolean batchTimeStats = true;
    public static int idlePlayerInterval = 4;
    public static boolean localIdleContacts = true;
    public static int lightTicksMoving = 40;
    public static int lightTicksIdle = 40;
    public static boolean cheapEntityChecks = true;
    public static boolean tntMerge = true;
    public static boolean skipZeroMovement = true;
    public static int pickupInterval = 2;
    public static boolean playerTouchIndex = true;
    public static boolean skipEntityPushing = true;
    public static boolean skipMoveRollback = true;
    public static boolean playerFootsteps = true;
    public static boolean leafDecay = true;
    public static boolean sleepIdleBlockEntities = true;
    public static boolean asyncPlayerSaves = true;
    public static volatile boolean parallelWorldTicking = false;
    public static boolean parallelWorldPlayerTicks = false;
    public static boolean asyncPathfinding = true;
    public static boolean asyncMeleePathProbes = false;
    public static boolean parallelSensors = false;
    public static int parallelSensorThreads = 0;
    public static boolean entityCulling = false;
    public static boolean entityCullingPlayersOnly = false;
    public static double entityCullingMinDistance = 4.0;
    public static int entityCullingVisibleTicks = 40;
    public static int entityCullingHiddenTicks = 5;
    public static int asyncPathThreads = 0;
    public static int parallelWorldThreads = 0;
    public static boolean lagShieldEnabled = true;
    public static double lagShieldLowerAbove = 45.0;
    public static double lagShieldRestoreBelow = 30.0;
    public static int lagShieldMinSimulation = 4;
    public static int lagShieldMinView = 5;
    public static int lagShieldStepSeconds = 15;
    public static int lagShieldRestoreAfterSeconds = 60;
    public static int memoryReleaseIdleMinutes = 5;
    // min-delay, max-delay, spawn-count, max-nearby-entities, required-player-range, spawn-range; -1 = keep the spawner's own
    public static int[] spawnerValues = {-1, -1, -1, -1, -1, -1};
    public static int spawnerGeneration;
    public static int farTrackDistance = 32;
    public static int trackerChangeInterval = 8;
    public static int farTrackInterval = 3;
    public static int crowdTrackInterval = 1;
    public static int crowdTrackViewers = 128;
    public static int crowdTrackDistance = 8;
    public static boolean mobFootsteps = true;
    public static int despawnCheckInterval = 4;
    public static boolean ambientSleep = true;

    // Performance - Entity tracker
    public static int trackerUpdateInterval = 8;
    public static boolean narrowTrackerViewers = false;
    public static boolean skipUnusedNearbyList = true;
    public static boolean sharePlayerTickets = true;
    public static boolean skipIdleChunkLoaders = true;
    public static int quitBudgetMillis = 10;
    public static volatile boolean parallelPlayerTicks = false;
    public static int parallelPlayerThreads = 0;
    public static int joinBudgetMillis = 10;
    public static boolean batchUserCacheSaves = true;
    public static boolean parallelListCheck = true;
    public static boolean trackerSlotScan = true;
    public static boolean mediumGroupSlotScan = true;
    public static boolean inlineSmallTrackerScans = true;
    public static boolean joinTickSlices = true;
    public static boolean groupTurns = true;
    public static boolean groupNetworkHandoffs = true;
    public static boolean restTicks = true;
    public static boolean boundViewerGroups = true;
    public static boolean reusePairingAttributes = true;
    public static int trackerThreads = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 2));

    // Performance - Natural spawning
    public static int spawnStateInterval = 40;
    public static int spawnChunkInterval = 4;
    public static boolean spawnBackoff = true;
    public static boolean queueSpawns = true;
    public static boolean lightningRoll = true;
    public static boolean splitJoins = true;
    public static boolean spreadChunkSaves = true;
    public static int randomTickBatch = 40;

    // Compatibility
    public static boolean emulateEvents = true;
    public static List<String> ignoredPackets = new ArrayList<>();

    // Metrics
    public static boolean metricsEnabled = true;
    public static int metricsUpdateInterval = 1;
    public static boolean moduleNetwork = true;
    public static boolean moduleCPU = true;
    public static boolean moduleRAM = true;

    public enum BatchingMode { SMART_EXECUTION, STRICT_TICK, INTERVAL }

    /**
     * Loads config and generates error messages
     * @return true if config has errors or warnings
     */
    // Advancements on/off. Read before datapacks load (they load before the rest of this config), see
    // peekAdvancementsEnabled().
    public static boolean advancementsEnabled = false;
    public static boolean sotwBossbar = true;

    public static boolean peekAdvancementsEnabled() {
        try {
            if (FILE.exists()) {
                advancementsEnabled = YamlConfiguration.loadConfiguration(FILE).getBoolean("advancements.enabled", false);
            }
        } catch (Throwable ignored) {
        }
        return advancementsEnabled;
    }

    public static boolean load() {
        lastLoadReport.clear();
        try {
            if (!FILE.exists()) createDefaultConfig();

            YamlConfiguration config = YamlConfiguration.loadConfiguration(FILE);


            boolean pulseAdvancements = new Setting<>(config, "advancements.enabled", false)
                    .validateType(Boolean.class)
                    .get();
            if (pulseAdvancements != advancementsEnabled) {
                lastLoadReport.add(mm.deserialize("<yellow>advancements.enabled changes apply after a restart or /minecraft:reload"));
            }

            sotwBossbar = new Setting<>(config, "sotw.bossbar", true)
                    .validateType(Boolean.class)
                    .get();

            // Core
            enabled = new Setting<>(config, "core.enabled", true)
                    .validateType(Boolean.class)
                    .get();

            // Batching
            batchingMode = new Setting<>(config, "batching.mode", BatchingMode.SMART_EXECUTION)
                    .parser(val -> {
                        try {
                            return BatchingMode.valueOf(val.toString().toUpperCase());
                        } catch (Exception e) {
                            return BatchingMode.SMART_EXECUTION;
                        }
                    })
                    .get();

            flushInterval = new Setting<>(config, "batching.flush-interval", 25)
                    .validateType(Integer.class)
                    .validate(val -> val >= 1, "Flush interval must be at least 1ms!")
                    .get();

            maxBatchSize = new Setting<>(config, "batching.max-batch-size", 4096)
                    .validateType(Integer.class)
                    .validate(val -> val > 0, "Batch size must be > 0!")
                    .warn(val -> val <= 4096, "Values > 4096 may cause packet loss/disconnects!")
                    .get();

            maxBatchBytes = new Setting<>(config, "batching.max-batch-bytes", 32000)
                    .validateType(Integer.class)
                    .validate(val -> val >= 512, "MTU limit too low (<512)! Network may stall.")
                    .warn(val -> val <= 64000, "> 64000 bytes is dangerous due to packet fragmentation risks")
                    .get();

            safetyMargin = new Setting<>(config, "batching.safety-margin-bytes", 64)
                    .validateType(Integer.class)
                    .get();

            instantPackets = config.getStringList("batching.instant-packets");
            if (instantPackets.isEmpty()) instantPackets = List.of("ClientboundHurtAnimationPacket", "ClientboundDamageEventPacket", "ClientboundBlockEntityDataPacket");

            // Optimizations
            optExplosions = new Setting<>(config, "optimization.explosions.enabled", true)
                    .validateType(Boolean.class)
                    .get();
            optExplosionThreshold = new Setting<>(config, "optimization.explosions.block-change-threshold", 512)
                    .validateType(Integer.class)
                    .get();

            // Performance - Dynamic activation of brain
            dabEnabled = new Setting<>(config, "performance.dab.enabled", true)
                    .validateType(Boolean.class)
                    .get();
            dabStartDistance = new Setting<>(config, "performance.dab.start-distance", 12)
                    .validateType(Integer.class)
                    .validate(val -> val >= 0, "DAB start distance must be >= 0! Provided: %s")
                    .get();
            dabStartDistanceSquared = (double) dabStartDistance * dabStartDistance;
            dabMaxTickFreq = new Setting<>(config, "performance.dab.max-tick-freq", 20)
                    .validateType(Integer.class)
                    .validate(val -> val >= 1, "DAB max tick frequency must be >= 1! Provided: %s")
                    .get();
            dabActivationDistMod = new Setting<>(config, "performance.dab.activation-dist-mod", 8)
                    .validateType(Integer.class)
                    .validate(val -> val >= 0 && val < 31, "DAB activation-dist-mod must be 0-30! Provided: %s")
                    .get();
            java.util.Set<net.minecraft.world.entity.EntityType<?>> blacklist = new java.util.HashSet<>();
            for (String id : config.getStringList("performance.dab.blacklisted-entities")) {
                net.minecraft.world.entity.EntityType.byString(id.toLowerCase(java.util.Locale.ROOT)).ifPresentOrElse(blacklist::add,
                    () -> lastLoadReport.add(mm.deserialize("<yellow>Unknown entity type in performance.dab.blacklisted-entities: " + id)));
            }
            dabBlacklist = blacklist;

            randomTickRange = new Setting<>(config, "performance.chunks.random-tick-range", 4)
                    .validateType(Integer.class)
                    .validate(val -> val >= 0, "Random tick range must be >= 0! Provided: %s")
                    .get();

            spawnChunkRange = new Setting<>(config, "performance.spawning.chunk-range", 4)
                    .validateType(Integer.class)
                    .validate(val -> val >= 0, "Spawn chunk range must be >= 0! Provided: %s")
                    .get();

            // Performance - Mob AI mode
            String pulseAiMode = new Setting<>(config, "performance.mobs.ai-mode", "vanilla")
                    .validateType(String.class)
                    .validate(val -> val.equalsIgnoreCase("vanilla") || val.equalsIgnoreCase("no-ai") || val.equalsIgnoreCase("frozen"),
                        "Mob AI mode must be vanilla, no-ai or frozen! Provided: %s")
                    .get();
            mobAiMode = pulseAiMode.equalsIgnoreCase("frozen") ? 2 : pulseAiMode.equalsIgnoreCase("no-ai") ? 1 : 0;
            java.util.Set<net.minecraft.world.entity.EntityType<?>> aiExempt = new java.util.HashSet<>();
            for (String id : config.getStringList("performance.mobs.ai-exempt")) {
                net.minecraft.world.entity.EntityType.byString(id.toLowerCase(java.util.Locale.ROOT)).ifPresentOrElse(aiExempt::add,
                    () -> lastLoadReport.add(mm.deserialize("<yellow>Unknown entity type in performance.mobs.ai-exempt: " + id)));
            }
            mobAiExempt = aiExempt;

            // Performance - Entities
            sleepingEntities = new Setting<>(config, "performance.entities.sleeping-entities", true)
                    .validateType(Boolean.class)
                    .get();
            restingMinecarts = new Setting<>(config, "performance.entities.resting-minecarts", true)
                    .validateType(Boolean.class)
                    .get();
            skipIdleTravel = new Setting<>(config, "performance.entities.skip-idle-travel", true)
                    .validateType(Boolean.class)
                    .get();
            skipSameSectionMoveChecks = new Setting<>(config, "performance.entities.skip-same-section-move-checks", true)
                    .validateType(Boolean.class)
                    .get();
            skipVerticalPlayerAreaUpdates = new Setting<>(config, "performance.entities.skip-vertical-player-area-updates", true)
                    .validateType(Boolean.class)
                    .get();
            shortMovementContacts = new Setting<>(config, "performance.entities.short-movement-contacts", true)
                    .validateType(Boolean.class)
                    .get();
            directStationaryContacts = new Setting<>(config, "performance.entities.direct-stationary-contacts", true)
                    .validateType(Boolean.class)
                    .get();
            shortCircuitSpawnDistance = new Setting<>(config, "performance.entities.short-circuit-spawn-distance", true)
                    .validateType(Boolean.class)
                    .get();
            localSpawnPlayerDistance = new Setting<>(config, "performance.entities.local-spawn-player-distance", true)
                    .validateType(Boolean.class)
                    .get();
            staggerIdleMobGoals = new Setting<>(config, "performance.entities.stagger-idle-mob-goals", true)
                    .validateType(Boolean.class)
                    .get();

            // Performance - Waypoints (locator bar)
            locatorBar = new Setting<>(config, "performance.waypoints.locator-bar", false)
                    .validateType(Boolean.class)
                    .get();
            waypointUpdateInterval = new Setting<>(config, "performance.waypoints.update-interval", 10)
                    .validateType(Integer.class)
                    .validate(val -> val >= 1, "Waypoint update interval must be >= 1! Provided: %s")
                    .get();

            // Performance - Players
            batchTimeStats = new Setting<>(config, "performance.players.batch-time-statistics", true)
                    .validateType(Boolean.class)
                    .get();
            ambientSleep = new Setting<>(config, "performance.entities.ambient-sleep", true)
                    .validateType(Boolean.class)
                    .get();
            despawnCheckInterval = new Setting<>(config, "performance.entities.despawn-check-interval", 4)
                    .validateType(Integer.class)
                    .validate(val -> val >= 1, "Despawn check interval must be >= 1! Provided: %s")
                    .get();
            trackerChangeInterval = new Setting<>(config, "performance.tracker.change-interval", 8)
                    .validateType(Integer.class)
                    .validate(val -> val >= 1, "Tracker change interval must be >= 1! Provided: %s")
                    .get();
            farTrackDistance = new Setting<>(config, "performance.tracker.far-player-distance", 32)
                    .validateType(Integer.class)
                    .validate(val -> val >= 0, "Far player distance must be >= 0! Provided: %s")
                    .get();
            farTrackInterval = new Setting<>(config, "performance.tracker.far-player-interval", 3)
                    .validateType(Integer.class)
                    .validate(val -> val >= 1, "Far player interval must be >= 1! Provided: %s")
                    .get();
            crowdTrackInterval = new Setting<>(config, "performance.tracker.crowd-player-interval", 1)
                    .validateType(Integer.class)
                    .validate(val -> val >= 1, "Crowd player interval must be >= 1! Provided: %s")
                    .get();
            crowdTrackViewers = new Setting<>(config, "performance.tracker.crowd-player-viewers", 128)
                    .validateType(Integer.class)
                    .validate(val -> val >= 1, "Crowd player viewer threshold must be >= 1! Provided: %s")
                    .get();
            crowdTrackDistance = new Setting<>(config, "performance.tracker.crowd-player-distance", 8)
                    .validateType(Integer.class)
                    .validate(val -> val >= 0, "Crowd player distance must be >= 0! Provided: %s")
                    .get();
            final String[] spawnerKeys = {"min-delay", "max-delay", "spawn-count", "max-nearby-entities", "required-player-range", "spawn-range"};
            final int[] newSpawnerValues = new int[spawnerKeys.length];
            for (int i = 0; i < spawnerKeys.length; ++i) {
                newSpawnerValues[i] = new Setting<>(config, "spawners." + spawnerKeys[i], -1)
                        .validateType(Integer.class)
                        .validate(val -> val >= -1, "Spawner values must be >= -1! Provided: %s")
                        .get();
            }
            spawnerValues = newSpawnerValues;
            ++spawnerGeneration;
            // Hub mode
            hubRefreshInterval = new Setting<>(config, "hub.refresh-interval-ticks", 20)
                    .validateType(Integer.class)
                    .validate(val -> val >= 1, "Hub refresh interval must be >= 1! Provided: %s")
                    .get();
            dev.pulsemc.pulse.api.hub.PulseHub.setEnabled(new Setting<>(config, "hub.enabled", true)
                    .validateType(Boolean.class)
                    .get());
            dev.pulsemc.pulse.api.hub.PulseHub.setMaxVisiblePlayers(new Setting<>(config, "hub.max-visible-players", 150)
                    .validateType(Integer.class)
                    .get());
            final java.util.List<dev.pulsemc.pulse.api.hub.PulseHub.Area> hubAreas = new java.util.ArrayList<>();
            for (final String entry : config.getStringList("hub.areas")) {
                final String[] parts = entry.split(":", 2);
                final String world = parts[0].trim();
                if (world.isEmpty()) {
                    continue;
                }
                if (parts.length == 1) {
                    hubAreas.add(new dev.pulsemc.pulse.api.hub.PulseHub.Area(world, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY));
                    continue;
                }
                final String[] c = parts[1].split(",");
                if (c.length != 4) {
                    System.err.println("[Pulse] Invalid hub area '" + entry + "', expected world:x1,z1,x2,z2 or world");
                    continue;
                }
                try {
                    final double x1 = Double.parseDouble(c[0].trim()), z1 = Double.parseDouble(c[1].trim());
                    final double x2 = Double.parseDouble(c[2].trim()), z2 = Double.parseDouble(c[3].trim());
                    hubAreas.add(new dev.pulsemc.pulse.api.hub.PulseHub.Area(world, Math.min(x1, x2), Math.min(z1, z2), Math.max(x1, x2), Math.max(z1, z2)));
                } catch (final NumberFormatException exception) {
                    System.err.println("[Pulse] Invalid hub area '" + entry + "', expected world:x1,z1,x2,z2 or world");
                }
            }
            dev.pulsemc.pulse.api.hub.PulseHub.setConfigAreas(hubAreas);
            lagShieldEnabled = new Setting<>(config, "lag-shield.enabled", true).validateType(Boolean.class).get();
            lagShieldLowerAbove = ((Number) new Setting<Object>(config, "lag-shield.lower-above-mspt", 45.0).validateType(Number.class).get()).doubleValue();
            lagShieldRestoreBelow = ((Number) new Setting<Object>(config, "lag-shield.restore-below-mspt", 30.0).validateType(Number.class).get()).doubleValue();
            lagShieldMinSimulation = new Setting<>(config, "lag-shield.min-simulation-distance", 4).validateType(Integer.class)
                    .validate(val -> val >= 2, "Min simulation distance must be >= 2! Provided: %s").get();
            lagShieldMinView = new Setting<>(config, "lag-shield.min-view-distance", 5).validateType(Integer.class)
                    .validate(val -> val >= 2, "Min view distance must be >= 2! Provided: %s").get();
            lagShieldStepSeconds = new Setting<>(config, "lag-shield.step-seconds", 15).validateType(Integer.class)
                    .validate(val -> val >= 1, "Step seconds must be >= 1! Provided: %s").get();
            lagShieldRestoreAfterSeconds = new Setting<>(config, "lag-shield.restore-after-seconds", 60).validateType(Integer.class)
                    .validate(val -> val >= 0, "Restore seconds must be >= 0! Provided: %s").get();
            entityCulling = new Setting<>(config, "entity-culling.enabled", false).validateType(Boolean.class).get();
            entityCullingPlayersOnly = new Setting<>(config, "entity-culling.players-only", false).validateType(Boolean.class).get();
            entityCullingVisibleTicks = new Setting<>(config, "entity-culling.visible-recheck-ticks", 40).validateType(Integer.class)
                    .validate(val -> val >= 1, "Must be >= 1! Provided: %s").get();
            entityCullingHiddenTicks = new Setting<>(config, "entity-culling.hidden-recheck-ticks", 5).validateType(Integer.class)
                    .validate(val -> val >= 1, "Must be >= 1! Provided: %s").get();
            entityCullingMinDistance = ((Number) new Setting<Object>(config, "entity-culling.min-distance", 4.0).validateType(Number.class).get()).doubleValue();
            parallelSensors = new Setting<>(config, "performance.mobs.parallel-sensors.enabled", false).validateType(Boolean.class).get();
            parallelSensorThreads = new Setting<>(config, "performance.mobs.parallel-sensors.threads", 0).validateType(Integer.class)
                    .validate(val -> val >= 0, "Threads must be >= 0! Provided: %s").get();
            asyncPathfinding = new Setting<>(config, "performance.mobs.async-pathfinding.enabled", true).validateType(Boolean.class).get();
            asyncMeleePathProbes = new Setting<>(config, "performance.mobs.async-pathfinding.melee-goal-probes", false)
                    .validateType(Boolean.class)
                    .get();
            asyncPathThreads = new Setting<>(config, "performance.mobs.async-pathfinding.threads", 0).validateType(Integer.class)
                    .validate(val -> val >= 0, "Threads must be >= 0! Provided: %s").get();
            parallelWorldTicking = new Setting<>(config, "parallel-world-ticking.enabled", false).validateType(Boolean.class).get();
            parallelWorldPlayerTicks = new Setting<>(config, "parallel-world-ticking.player-ticks", false)
                    .validateType(Boolean.class)
                    .get();
            parallelWorldThreads = new Setting<>(config, "parallel-world-ticking.threads", 0).validateType(Integer.class)
                    .validate(val -> val >= 0, "Threads must be >= 0! Provided: %s").get();
            asyncPlayerSaves = new Setting<>(config, "performance.players.async-data-saves", true)
                    .validateType(Boolean.class)
                    .get();
            sleepIdleBlockEntities = new Setting<>(config, "performance.block-entities.sleep-idle", true)
                    .validateType(Boolean.class)
                    .get();
            memoryReleaseIdleMinutes = new Setting<>(config, "memory.release-after-idle-minutes", 5)
                    .validateType(Integer.class)
                    .validate(val -> val >= 0, "Idle minutes must be >= 0! Provided: %s")
                    .get();
            leafDecay = new Setting<>(config, "performance.chunks.leaf-decay", true)
                    .validateType(Boolean.class)
                    .get();
            playerFootsteps = new Setting<>(config, "performance.players.footstep-sounds", true)
                    .validateType(Boolean.class)
                    .get();
            mobFootsteps = new Setting<>(config, "performance.mobs.footstep-sounds", true)
                    .validateType(Boolean.class)
                    .get();
            pickupInterval = new Setting<>(config, "performance.players.pickup-interval", 2)
                    .validateType(Integer.class)
                    .validate(val -> val >= 1, "Pickup interval must be >= 1! Provided: %s")
                    .get();
            playerTouchIndex = new Setting<>(config, "performance.players.index-touch-candidates", true)
                    .validateType(Boolean.class)
                    .get();
            skipMoveRollback = new Setting<>(config, "performance.entities.skip-move-rollback", true)
                    .validateType(Boolean.class)
                    .get();
            skipEntityPushing = new Setting<>(config, "performance.entities.skip-pushing", true)
                    .validateType(Boolean.class)
                    .get();
            skipZeroMovement = new Setting<>(config, "performance.entities.skip-zero-movement", true).validateType(Boolean.class).get();
            tntMerge = new Setting<>(config, "performance.entities.merge-tnt", true)
                    .validateType(Boolean.class)
                    .get();
            cheapEntityChecks = new Setting<>(config, "performance.entities.cheap-checks", true)
                    .validateType(Boolean.class)
                    .get();
            localIdleContacts = new Setting<>(config, "performance.players.local-idle-contacts", true)
                    .validateType(Boolean.class)
                    .get();
            lightTicksMoving = new Setting<>(config, "performance.players.light-ticks.moving-interval", 40)
                    .validateType(Integer.class)
                    .validate(val -> val >= 1 && 40 % val == 0, "Moving light tick interval must be 1, 2, 4, 5, 8, 10, 20 or 40! Provided: %s")
                    .get();
            lightTicksIdle = new Setting<>(config, "performance.players.light-ticks.idle-interval", 40)
                    .validateType(Integer.class)
                    .validate(val -> val >= 1 && 40 % val == 0, "Idle light tick interval must be 1, 2, 4, 5, 8, 10, 20 or 40! Provided: %s")
                    .get();
            idlePlayerInterval = new Setting<>(config, "performance.players.idle-check-interval", 4)
                    .validateType(Integer.class)
                    .validate(val -> val >= 1, "Idle check interval must be >= 1! Provided: %s")
                    .get();

            // Performance - Login
            splitJoins = new Setting<>(config, "performance.login.split-joins", true)
                    .validateType(Boolean.class)
                    .get();
            asyncPlayerDataPrefetch = new Setting<>(config, "performance.login.async-player-data", true)
                    .validateType(Boolean.class)
                    .get();

            // Performance - Network
            networkOutbox = new Setting<>(config, "performance.network.main-thread-outbox", true)
                    .validateType(Boolean.class)
                    .get();
            reuseOutboxBatches = new Setting<>(config, "performance.network.reuse-outbox-batches", true)
                    .validateType(Boolean.class)
                    .get();
            reserveReusedOutboxCapacity = new Setting<>(config, "performance.network.reserve-reused-outbox-capacity", true)
                    .validateType(Boolean.class)
                    .get();
            inPlacePacketFraming = new Setting<>(config, "performance.network.in-place-packet-framing", false)
                    .validateType(Boolean.class)
                    .get();
            fastBroadcast = new Setting<>(config, "performance.network.fast-entity-broadcast", true)
                    .validateType(Boolean.class)
                    .get();
            sharedFrames = new Setting<>(config, "performance.network.shared-broadcast-frames", true)
                    .validateType(Boolean.class)
                    .get();
            aggregateBroadcastMetrics = new Setting<>(config, "performance.network.aggregate-broadcast-metrics", true)
                    .validateType(Boolean.class)
                    .get();
            fastLocalSoundBroadcast = new Setting<>(config, "performance.network.fast-local-sound-broadcast", true)
                    .validateType(Boolean.class)
                    .get();

            // Performance - Chunk sending
            sharedChunkPackets = new Setting<>(config, "performance.chunk-sending.shared-packets", true)
                    .validateType(Boolean.class)
                    .get();

            // Performance - Entity tracker
            trackerUpdateInterval = new Setting<>(config, "performance.tracker.update-interval", 8)
                    .validateType(Integer.class)
                    .validate(val -> val >= 1, "Tracker update interval must be >= 1! Provided: %s")
                    .get();
            skipUnusedNearbyList = new Setting<>(config, "performance.tracker.skip-unused-nearby-list", true)
                    .validateType(Boolean.class)
                    .get();
            reusePairingAttributes = new Setting<>(config, "performance.tracker.reuse-pairing-attributes", true)
                    .validateType(Boolean.class)
                    .get();
            boundViewerGroups = new Setting<>(config, "performance.tracker.bound-viewer-groups", true)
                    .validateType(Boolean.class)
                    .get();
            groupNetworkHandoffs = new Setting<>(config, "performance.network.group-handoffs", true)
                    .validateType(Boolean.class)
                    .get();
            groupTurns = new Setting<>(config, "performance.group-turns", true)
                    .validateType(Boolean.class)
                    .get();
            restTicks = new Setting<>(config, "performance.rest-ticks", true)
                    .validateType(Boolean.class)
                    .get();
            joinTickSlices = new Setting<>(config, "performance.join-tick-slices", true)
                    .validateType(Boolean.class)
                    .get();
            inlineSmallTrackerScans = new Setting<>(config, "performance.tracker.inline-small-scans", true)
                    .validateType(Boolean.class)
                    .get();
            mediumGroupSlotScan = new Setting<>(config, "performance.tracker.medium-group-slot-scan", true)
                    .validateType(Boolean.class)
                    .get();
            trackerSlotScan = new Setting<>(config, "performance.tracker.slot-scan", true)
                    .validateType(Boolean.class)
                    .get();
            parallelListCheck = new Setting<>(config, "performance.tracker.parallel-list-check", true)
                    .validateType(Boolean.class)
                    .get();
            parallelPlayerTicks = new Setting<>(config, "performance.players.parallel-ticks.enabled", false)
                    .validateType(Boolean.class)
                    .get();
            parallelPlayerThreads = new Setting<>(config, "performance.players.parallel-ticks.threads", 0)
                    .validateType(Integer.class)
                    .validate(val -> val >= 0, "Parallel player tick threads must be >= 0! Provided: %s")
                    .get();
            joinBudgetMillis = new Setting<>(config, "performance.players.join-budget-ms", 10)
                    .validateType(Integer.class)
                    .validate(val -> val >= 0, "Join budget must be >= 0! Provided: %s")
                    .get();
            batchUserCacheSaves = new Setting<>(config, "performance.players.batch-user-cache-saves", true)
                    .validateType(Boolean.class)
                    .get();
            quitBudgetMillis = new Setting<>(config, "performance.players.quit-budget-ms", 10)
                    .validateType(Integer.class)
                    .validate(val -> val >= 0, "Quit budget must be >= 0! Provided: %s")
                    .get();
            skipIdleChunkLoaders = new Setting<>(config, "performance.chunk-loading.skip-idle-players", true)
                    .validateType(Boolean.class)
                    .get();
            sharePlayerTickets = new Setting<>(config, "performance.chunk-loading.share-player-tickets", true)
                    .validateType(Boolean.class)
                    .get();
            narrowTrackerViewers = new Setting<>(config, "performance.tracker.narrow-nearby-viewers", false)
                    .validateType(Boolean.class)
                    .get();
            int pulseTrackerThreads = new Setting<>(config, "performance.tracker.threads", 0)
                    .validateType(Integer.class)
                    .validate(val -> val >= 0, "Tracker threads must be >= 0! Provided: %s")
                    .get();
            trackerThreads = pulseTrackerThreads > 0 ? pulseTrackerThreads : Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() / 2));

            // Performance - Natural spawning
            spawnStateInterval = new Setting<>(config, "performance.spawning.state-refresh-interval", 40)
                    .validateType(Integer.class)
                    .validate(val -> val >= 1, "Spawn state refresh interval must be >= 1! Provided: %s")
                    .get();
            spawnBackoff = new Setting<>(config, "performance.spawning.back-off", true)
                    .validateType(Boolean.class)
                    .get();
            queueSpawns = new Setting<>(config, "performance.spawning.queue-spawns", true)
                    .validateType(Boolean.class)
                    .get();
            spreadChunkSaves = new Setting<>(config, "performance.chunks.spread-saves", true)
                    .validateType(Boolean.class)
                    .get();
            lightningRoll = new Setting<>(config, "performance.chunks.single-lightning-roll", true)
                    .validateType(Boolean.class)
                    .get();
            randomTickBatch = new Setting<>(config, "performance.chunks.random-tick-batch", 40)
                    .validateType(Integer.class)
                    .validate(val -> val >= 1 && val <= 40, "Random tick batch must be 1 to 40! Provided: %s")
                    .get();
            spawnChunkInterval = new Setting<>(config, "performance.spawning.chunk-interval", 4)
                    .validateType(Integer.class)
                    .validate(val -> val >= 1, "Spawn chunk interval must be >= 1! Provided: %s")
                    .get();

            // Metrics
            metricsEnabled = new Setting<>(config, "metrics.enabled", true)
                    .validateType(Boolean.class)
                    .get();
            metricsUpdateInterval = new Setting<>(config, "metrics.update-interval", 1)
                    .validateType(Integer.class)
                    .validate(val -> val >= 1, "Interval must be at least 1 second! Provided: %s")
                    .get();

            moduleNetwork = config.getBoolean("metrics.modules.network", true);
            moduleCPU = config.getBoolean("metrics.modules.cpu-estimation", true);
            moduleRAM = config.getBoolean("metrics.modules.memory-impact", true);

            // Compatibility
            emulateEvents = new Setting<>(config, "compatibility.emulate-events", true)
                    .validateType(Boolean.class)
                    .get();
            ignoredPackets = config.getStringList("compatibility.ignored-packets");

            return !lastLoadReport.isEmpty();

        } catch (Exception e) {
            lastLoadReport.add(mm.deserialize("<red><bold>CRITICAL ERROR:</bold> Config file is broken! " + e.getMessage()));
            e.printStackTrace();
            return true;
        }
    }

    private static class Setting<T> {
        private final YamlConfiguration config;
        private final String path;
        private final T def;
        private T value;
        private boolean hasError = false;

        public Setting(YamlConfiguration config, String path, T def) {
            this.config = config;
            this.path = path;
            this.def = def;
            this.value = (T) config.get(path, def);
        }

        public Setting<T> validateType(Class<?> expected) {
            Object raw = config.get(path);
            if (raw != null && !expected.isAssignableFrom(raw.getClass())) {
                if (Number.class.isAssignableFrom(expected) && raw instanceof Number) {
                    return this;
                }

                reportError(raw, "Must be " + expected.getSimpleName() + "! Provided: " + raw.getClass().getSimpleName());
                this.value = def;
                this.hasError = true;
            }
            return this;
        }

        public Setting<T> validate(Predicate<T> condition, String errorMsg) {
            if (hasError) return this;
            if (!condition.test(value)) {
                reportError(value, String.format(errorMsg, value));
                this.value = def;
                this.hasError = true;
            }
            return this;
        }

        public Setting<T> warn(Predicate<T> condition, String warnMsg) {
            if (hasError) return this;
            if (!condition.test(value)) {
                reportWarning(value, warnMsg);
            }
            return this;
        }

        public Setting<T> parser(java.util.function.Function<Object, T> parser) {
            try {
                Object raw = config.get(path);
                if (raw != null) {
                    this.value = parser.apply(raw);
                }
            } catch (Exception e) {
                this.hasError = true;
            }
            return this;
        }

        public Setting<T> onError(String msg) {
            if (hasError) {
                reportError(config.get(path), msg);
                this.value = def;
            }
            return this;
        }

        public T get() {
            return value;
        }

        private void reportError(Object wrongValue, String msg) {
            lastLoadReport.add(mm.deserialize("  <grey>on <yellow>" + path + "<grey>:"));
            lastLoadReport.add(mm.deserialize("    Value: <red>" + wrongValue + "<red><italic><--[HERE]"));
            lastLoadReport.add(mm.deserialize("    <red>ERROR: <grey>" + msg + " <grey>(Reset to: <green>" + def + "<grey>)"));
            lastLoadReport.add(Component.text(" "));
        }

        private void reportWarning(Object riskyValue, String msg) {
            lastLoadReport.add(mm.deserialize("  <grey>on <yellow>" + path + "<grey>:"));
            lastLoadReport.add(mm.deserialize("    Value: <gold>" + riskyValue + "<red><italic><--[HERE]"));
            lastLoadReport.add(mm.deserialize("    <gold>WARNING: <grey>" + msg));
            lastLoadReport.add(Component.text(" "));
        }
    }

    private static void createDefaultConfig() throws java.io.IOException {
        String template = """
            # +-------------------------------------------------------------------+
            # |                       Pulse Software Config                       |
            # |                    High-Performance Networking                    |
            # +-------------------------------------------------------------------+
            
            # Core settings
            core:
              # Enable Pulse system.
              # If false, server behaves like vanilla Paper.
              enabled: true

            # Startup optimizer
            startup-optimizer:
              # On startup, tune server.properties, bukkit.yml and spigot.yml for performance (view/simulation distance,
              # activation and tracking ranges, item merging, spawn limits, hopper checks, async chunk writes, ...).
              # Only settings still at their vanilla default are changed, each only once (see pulse-optimized.txt),
              # so your own edits are never overwritten.
              enabled: true

            # SOTW (Start Of The World) / grace period: /sotw start <time>, /sotw extend <time>, /sotw stop
            # (permission pulse.sotw). While active, players cannot hurt each other; /sotw shows the time left and
            # /sotw enable lets a player give up their own protection (PvP only between players who both did).
            sotw:
              # Show a countdown bossbar while SOTW is active.
              bossbar: true

            # Raytrace entity culling (opt-in): entities fully hidden behind opaque blocks are not sent to a player.
            # Blinds entity ESP / wallhacks and saves bandwidth; costs some CPU for the line-of-sight checks, so it is
            # off by default. Entities show up within a few ticks of coming into view.
            entity-culling:
              enabled: false
              # Only hide players (the usual ESP target); cheaper on mob-heavy servers.
              players-only: false
              # Never hide entities closer than this many blocks.
              min-distance: 4.0
              # How long a line-of-sight result is reused. Visible results can be reused longer (a late hide is
              # harmless); hidden results are rechecked quickly so entities appear soon after coming into view.
              visible-recheck-ticks: 40
              hidden-recheck-ticks: 5

            # Parallel world ticking (opt-in, experimental): every world (overworld, nether, end, others) ticks on its
            # own thread at the same time, so a tick costs about as much as the busiest world instead of all worlds
            # added up. Cross-world moves (portals, teleports from inside world events) run right after the worlds
            # finish. Packets, the Bukkit scheduler, joins and saves stay on the main thread. Plugins that share data
            # between worlds without thread safety can misbehave: test your plugins before enabling on a live server.
            parallel-world-ticking:
              enabled: false
              # Tick established players on their world's worker. Plugin calls can run on different world threads.
              player-ticks: false
              # Max worlds ticking at once. 0 = one thread per world.
              threads: 0

            # Lag Shield: when the average tick time (last 5 seconds) reaches lower-above-mspt, simulation distance and
            # then view distance are lowered by 1 every step-seconds, down to the minimums. After the server has stayed
            # below restore-below-mspt for restore-after-seconds, they are raised back one step at a time.
            lag-shield:
              enabled: true
              lower-above-mspt: 45.0
              restore-below-mspt: 30.0
              min-simulation-distance: 4
              min-view-distance: 5
              step-seconds: 15
              restore-after-seconds: 60

            # Hub mode: inside hub areas, each player only sees their nearest max-visible-players other players
            # (recomputed every 20 ticks by default). A packed spawn normally costs players x players; with a cap it costs
            # players x cap. Players outside hub areas are not affected. Plugins can add areas with the PulseHub API.
            hub:
              enabled: true
              max-visible-players: 150
              # Increase this in busy hubs to reduce visibility changes as players move.
              refresh-interval-ticks: 20
              # Each entry is "world" (the whole world) or "world:x1,z1,x2,z2" (a box). Empty = no hub areas.
              # Example: ["world:-100,-100,100,100", "lobby"]
              areas: []

            # Return unused memory to the OS: when no players have been online for this many minutes, Pulse runs one
            # garbage collection so the JVM can shrink its heap. Only works when -Xms is lower than -Xmx (with
            # -Xms = -Xmx the JVM keeps everything it reserved). 0 = off.
            memory:
              release-after-idle-minutes: 5

            # Global spawner values, applied to every mob spawner. -1 = keep each spawner's own value (vanilla:
            # min-delay 200, max-delay 800 ticks, spawn-count 4, max-nearby-entities 6, required-player-range 16,
            # spawn-range 4). Spawners keep the values after they are applied; reloading re-applies changed ones.
            spawners:
              min-delay: -1
              max-delay: -1
              spawn-count: -1
              max-nearby-entities: -1
              required-player-range: -1
              spawn-range: -1

            # Advancements
            advancements:
              # false = the server has no advancements at all: none are loaded, no criteria are checked, nothing is
              # awarded, no toasts or advancement packets are sent, and player advancement files are neither read nor
              # written (existing progress is kept on disk, so turning this back on restores it).
              # Note: recipe-book unlocks come from advancements too, so recipes no longer auto-unlock (crafting
              # itself still works). Set to true to bring advancements back. Requires a restart.
              enabled: false
            
            # Packet batching (core Pulse feature)
            batching:
              # Mode of batching:
              # SMART_EXECUTION - (Recommended) flushes when necessary or on tick end.
              # STRICT_TICK     - flushes ONLY on tick end (max throughput, highest latency).
              # INTERVAL        - flushes every X milliseconds (defined below).
              mode: SMART_EXECUTION
            
              # Limit of packets in one batch.
              # TIPS:
              # - For 0-50 players:  64-128 is recommended.
              # - For 100+ players:  256-512 is recommended.
              # - If players experience latency/delay - LOWER this value.
              # - If server has high CPU usage from networking - INCREASE this value.
              max-batch-size: 128
            
              # MTU safety limit.
              # Buffer is flushed immediately if this size is exceeded.
              max-batch-bytes: 32000
            
              # Flush interval for INTERVAL mode (in milliseconds)
              flush-interval: 25
            
              # Packets that bypass batching (critical for PvP)
              instant-packets:
                - ClientboundHurtAnimationPacket
                - ClientboundDamageEventPacket
                - ClientboundBlockEntityDataPacket
            
              # Pulse will flush the buffer BEFORE adding a new packet if remaining space is less than this.
              # Prevents MTU overflow without expensive per-packet size calculation.
              safety-margin-bytes: 64
            
            # Protocol-level optimizations
            optimization:
            
              # Smart explosion handling
              explosions:
                enabled: true
                # Re-send whole chunk if block changes exceed this value
                # Much faster than sending hundreds of block change packets.
                block-change-threshold: 512
            
            
            # Server-thread performance. Behaviour-changing options are ON by default;
            # set enabled: false on any of them for vanilla behaviour.
            performance:
              # Wait for all tracker and parallel player work to finish, allowing unused helpers to wake later.
              join-tick-slices: true
              # Work that everyone only does every few ticks is done by all of them in the same tick (in groups, once there are
              # many), instead of by a few in every tick. Costs far less in total, as the CPU has to load its code and data
              # only once, but makes ticks less equal.
              group-turns: true
              # With fewer than 128 players online: look for changes to send to players every 2nd tick (players and most entities
              # send their movement every 2nd or 3rd tick anyway), move chunk loading along every 4th tick unless many chunks
              # are waiting, and skip the preparation of mob spawning on ticks without spawns and most of the tick of unloaded worlds. Velocity of players (knockback,
              # launch pads) is never held back. Players that only stand or walk advance their timers every 2nd tick; damage or
              # any change of state brings the tick back. Needs group-turns.
              rest-ticks: true
            
              # Dynamic activation of brain (Pufferfish-style).
              # Mobs far from every player run goal/brain AI every N ticks instead of every tick
              # (movement, navigation and controls still tick every tick).
              # N = clamp(distanceSquared >> activation-dist-mod, 1, max-tick-freq)
              dab:
                enabled: true
                # Mobs within this many blocks of a player always think every tick.
                start-distance: 12
                # Slowest AI rate: once every this many ticks.
                max-tick-freq: 20
                # Higher = AI slows down more gradually with distance.
                activation-dist-mod: 8
                # Entity ids that always think every tick, e.g. [minecraft:villager]
                blacklisted-entities: []
            
              chunks:
                # Random ticks (crop/tree/grass growth, leaf decay, ...) and snow/ice only happen in chunks within this
                # many chunks of a player, instead of the whole simulation distance. Entities, redstone/block ticks
                # and lightning still run everywhere in simulation distance. 0 = vanilla (whole simulation distance).
                random-tick-range: 4
                # Give a chunk the random ticks of this many ticks at once instead of a few every tick. Growth rates stay the
                # same on average. 1 = vanilla.
                random-tick-batch: 40
                # Autosave chunks one at a time every few ticks instead of up to 24 in one tick. Only with rest-ticks, and not
                # in large crowds. After many chunks loaded at once, their first save can come a few minutes later.
                spread-saves: true
                # In a thunderstorm, roll once per tick whether lightning strikes and then where, instead of once per chunk.
                # The odds stay the same.
                single-lightning-roll: true
                # Leaves left without logs decay over time. false = leaves never decay (common on factions servers).
                leaf-decay: true

              # Mob AI, for factions/HCF/SMP servers that run without mob AI.
              mobs:
                # Send mob footstep sounds to nearby players.
                footstep-sounds: true
                # Mob path searches (A*) run on background threads and the path is applied on the mob's next tick,
                # so a mob may start walking a tick or two later. Brain-based mobs (villagers, piglins) and plugin
                # path requests stay synchronous. threads: 0 = auto (cores / 3, max 4).
                async-pathfinding:
                  # Start melee goals after their initial path probe finishes. Off by default.
                  melee-goal-probes: false
                  enabled: true
                  threads: 0
                # Parallel sensor phase (opt-in, experimental): the read-only part of mob AI (nearest entities,
                # players, items, line-of-sight checks) runs on a thread pool before entities tick. Same results; only
                # vanilla sensors known to be read-only take part. threads: 0 = auto (cores / 2 - 1, max 4).
                parallel-sensors:
                  enabled: false
                  threads: 0
                # vanilla - mobs behave normally.
                # no-ai   - mobs have no goals, pathfinding, targeting or brains (like Bukkit setAware(false)), but
                #           still have physics: gravity, knockback, water, and they can still float.
                # frozen  - mobs at rest are not ticked at all (near-zero cost per mob). A mob that is hurt, dying,
                #           on fire, moving (knockback/falling), ridden or leashed ticks normally until it settles.
                #           Despawning still works.
                # Tamed pets, player-ridden mobs, the Ender Dragon and the Wither always keep vanilla AI.
                ai-mode: vanilla
                # Entity ids that keep vanilla AI in no-ai/frozen mode, e.g. [minecraft:villager, minecraft:iron_golem]
                ai-exempt: []

              entities:
                # Skip the physics step for mobs standing still on solid ground with no movement input.
                skip-idle-travel: true
                # Minecarts standing still on a rail are only fully ticked once a second, until something moves or hits them
                # or the rail changes (mineshafts are full of chest minecarts).
                resting-minecarts: true
                # Mobs frozen by ai-mode and minecarts at rest are left out of the entity tick and the tracker until
                # something moves, hurts or changes them.
                sleeping-entities: true
                # Skip redundant entity section lookups for movement inside one chunk section.
                skip-same-section-move-checks: true
                # Player chunk-area maps depend on horizontal movement and view distances.
                skip-vertical-player-area-updates: true
                # Check the smaller nearby-player list first when natural spawning needs the closest distance.
                local-spawn-player-distance: true
                # Stop searching once an eligible player rules out a natural spawn within 24 blocks.
                short-circuit-spawn-distance: true
                # Visit stationary block contacts in the same order without allocating a block iterator.
                direct-stationary-contacts: true
                # Visit contacts once when a movement keeps every hitbox corner in its original block.
                short-movement-contacts: true
                # Skip alternate checks for new ordinary goals on resting, targetless mobs.
                # Running goals, target acquisition, navigation and physics keep their usual cadence.
                stagger-idle-mob-goals: true
                # Skip per-tick bookkeeping that cannot change anything, such as powder snow slowdown checks for
                # entities that are not frozen.
                cheap-checks: true
                # Cannon optimization: TNT that ends up in exactly the same state (position, motion, fuse) is merged
                # into one entity that explodes once per merged TNT. Same blasts and timing; far fewer entities.
                merge-tnt: true
                # Entities that are not moving at all skip the whole collision pass (from VMP). Same result.
                skip-zero-movement: true
                # Don't push mobs and players apart when they touch (every one of them scanned for that every tick).
                # max-entity-cramming still works. Set to false for vanilla pushing.
                skip-pushing: true
                # Players are moved back to their old position and forward again around every PlayerMoveEvent. Skip that
                # while no plugin listens to the event. With listeners, plugins still see the old position, but the
                # player is not taken out of their chunk section and put back for it.
                skip-move-rollback: true
                # Mobs look for their nearest player to decide despawning once every this many ticks (staggered)
                # instead of every tick. The random far-away despawn chance is scaled to keep the same rate. 1 = vanilla.
                despawn-check-interval: 4
                # Paper keeps any airborne or moving entity active regardless of activation range, which meant every
                # bat and every swimming fish/squid ticked fully at any distance. When true they go inactive outside
                # their activation range like other mobs (water mobs only while in water).
                ambient-sleep: true
            
              # Locator bar (player waypoints). Every player is connected to every other player in the world,
              # so updating on every movement packet is O(players^2).
              waypoints:
                # The 1.21.6+ locator bar (HUD markers showing where other players are). Off by default: it costs
                # O(players^2) and most PvP/factions servers do not want players located anyway. When true, the
                # vanilla locator_bar gamerule applies as usual.
                locator-bar: false
                # Moving players refresh their locator-bar connections once every this many ticks. 1 = vanilla.
                update-interval: 10
            
              # Per-player ticking.
              players:
                # Add play time, time since death/rest and crouch time to statistics once a second instead of every
                # tick. These never fire Bukkit events; values are flushed before player data is saved.
                batch-time-statistics: true
                # Players look for items/xp/arrows to pick up every this many ticks (staggered) instead of every
                # tick. 1 = vanilla.
                pickup-interval: 2
                # Omit ordinary server players from pickup scans because their touch handler is empty.
                index-touch-candidates: true
                # Write player data files (.dat) on a background thread. The data is still captured on the main
                # thread; quick rejoins read the not-yet-written copy, and shutdown waits for all writes.
                async-data-saves: true
                # Time per tick for saving and removing players who disconnected. When very many leave at once (a proxy
                # going down), the rest follow in the next ticks, within about 20 seconds. 0 = all in the same tick.
                quit-budget-ms: 10
                # Parallel player ticks (opt-in, experimental): tick players of the same world on several threads. Only
                # players who just stand or walk are ticked there. Damage, effects, pickups, containers and everything
                # else that reaches beyond the player stays on the main thread, and so do all plugin events. Needs 32+
                # players online and advancements off.
                parallel-ticks:
                  enabled: false
                  # Upper limit including the main thread. 0 = half of the CPU threads, at most 8.
                  # Active workers and batch size scale with the online population.
                  threads: 0
                # Time per tick for letting new players into the world. When very many join at once, the rest wait on
                # their loading screen for at most about 15 seconds. 0 = no limit.
                join-budget-ms: 10
                # Write usercache.json at most every 5 seconds, on a background thread, instead of on every join.
                batch-user-cache-saves: true
                # Send player footstep sounds to nearby players. Each step goes to every player within 16 blocks;
                # in big crowds this is ~6% of tick time at 300 players. false = no footsteps (vibrations still work).
                footstep-sounds: true
                # Players that have stood still for a second, surrounded only by blocks with no touch effects (no
                # portals, fire, berry bushes, cobwebs, plates, magma, liquids...), run block-effect and entity-push
                # checks once every this many ticks instead of every tick. 1 = vanilla.
                idle-check-interval: 4
                # Reuse a single loaded chunk for idle hitbox and support checks on level ground.
                local-idle-contacts: true
                # A player with nothing going on (no damage, effects, open menu, item in use, special blocks, ...) gets a full
                # tick only every this many ticks, the ticks in between just advance timers. Anything that happens brings the
                # full tick back at once. Items that plugins change without going through the inventory can show up that many
                # ticks late. Allowed: 1 (= off), 2, 4, 5, 8, 10, 20, 40. Idle = standing still for a second.
                light-ticks:
                  moving-interval: 40
                  idle-interval: 40
            
              # Player login.
              login:
                # Read and upgrade player data on an IO thread during the configuration phase instead of twice on
                # the main thread when the player spawns.
                async-player-data: true
                # Create and load a joining player in one tick and place them in the world in one of the next four, instead
                # of both in one tick.
                split-joins: true
            
              # Networking.
              network:
                # Hand the packets of all players to the network threads together at the end of the connection tick,
                # instead of waking a network thread once per player.
                group-handoffs: true
                # Hand packets sent from the main thread to the network threads in one batch per flush instead of
                # one task per packet. Big win with many players close together.
                main-thread-outbox: true
                # Reuse drained packet lists to reduce array allocations during entity broadcasts.
                reuse-outbox-batches: true
                # Reserve space using recent batch sizes to avoid growth after a short tail flush.
                reserve-reused-outbox-capacity: true
                # Reserve space for frame headers and reuse exclusive buffers for small outgoing packets.
                # Packet pipeline plugins must honor ByteBuf reader indexes. Off by default.
                in-place-packet-framing: false
                # Entity movement/rotation/metadata updates sent to every viewer skip the generic per-packet checks
                # (classified once per broadcast) and go straight into each viewer's outbox. Same packets, same order.
                fast-entity-broadcast: true
                # Count fast sends once per broadcast rather than once per viewer.
                aggregate-broadcast-metrics: true
                # Classify nearby sound packets once before sending to all eligible listeners.
                fast-local-sound-broadcast: true
                # Encode entity movement, animation, hurt and nearby sound packets once per tick and share the bytes
                # between all viewers: each viewer gets one buffer per tick instead of one packet per entity. The
                # biggest win there is for crowds. Players whose connection has handlers from plugins such as ViaVersion
                # or PacketEvents, or that a packet plugin intercepts, automatically get normal packets.
                # Needs fast-entity-broadcast and main-thread-outbox.
                shared-broadcast-frames: true
            
              # Chunk sending.
              chunk-loading:
                # Let players in the same area share one chunk ticket per chunk instead of adding one each. Chunks load
                # and unload the same way. Read when a world loads.
                share-player-tickets: true
                # Skip the per-tick chunk loading work of players who already have every chunk around them.
                skip-idle-players: true
              chunk-sending:
                # Build each chunk's packet once and share it between all players it is sent to until the chunk
                # changes (blocks, block entities, biomes or light). Big win when many players join or gather in the
                # same area. Not used for players affected by anti-xray.
                shared-packets: true
            
              # Entity tracker (who can see which entity).
              block-entities:
                # Furnaces, brewing stands and campfires with nothing to do stop ticking until their contents change
                # (players, hoppers and plugins wake them instantly).
                sleep-idle: true
              tracker:
                # Re-check every nearby player for an entity at least this often, even if nothing moved.
                # Entity movement (>2 blocks) and players entering/leaving the area always trigger a full check.
                # 1 = vanilla (every tick).
                update-interval: 8
                # Don't maintain the 33 chunk radius nearby-player list, which nothing uses. Makes walking across chunk
                # borders cheaper and saves memory. Applies to players who join after a change.
                skip-unused-nearby-list: true
                # When players nearby cross chunk borders, check on the tracker threads whether that changes who sees
                # an entity, and only involve the main thread if it does. Big win with many players in one place.
                parallel-list-check: true
                # For large groups, find out who should see an entity with bit masks and only update the
                # viewers that changed. Not used for players in a hub area, or with entity culling or tracking-range-y.
                slot-scan: true
                # Also use slot-scan for groups of 32 to 63 nearby viewers.
                medium-group-slot-scan: true
                # Avoid worker scheduling for small slot scans (up to 32,768 potential entity/viewer pairs).
                inline-small-scans: true
                # Use group bounds to skip individual distance checks when every viewer is in or out of range.
                bound-viewer-groups: true
                # Reuse the list of attributes sent to new viewers while reading fresh values for each packet.
                reuse-pairing-attributes: true
                # Use the smaller viewer list for entities whose tracking range fits inside it.
                narrow-nearby-viewers: false
                # When players move between chunks nearby (but the entity itself barely moved), re-check who can see
                # the entity on a staggered tick at most this many ticks later instead of immediately. 1 = vanilla.
                change-interval: 8
                # Players farther than this many blocks from a viewer send that viewer only every Nth movement update
                # (with an exact position resync), cutting crowd packet volume roughly by N. Close range is untouched.
                far-player-distance: 32
                # 1 = vanilla (every update).
                far-player-interval: 3
                # Reduce movement updates for players with at least this many viewers.
                # Interval 1 disables crowd throttling. Viewers inside the distance keep normal close-range updates.
                crowd-player-viewers: 128
                crowd-player-distance: 8
                crowd-player-interval: 1
                # Threads that scan entity/player pairs for range changes in parallel. Adding/removing entities,
                # events and packets stay on the main thread. 0 = auto (half the CPUs, max 4), 1 = off.
                threads: 0

              # Natural mob spawning.
              spawning:
                # Each chunk attempts natural spawns once every this many ticks (staggered per chunk).
                # Mob caps are unchanged, so mob density converges to the same level, only refills slower.
                # 1 = vanilla (every chunk, every tick).
                chunk-interval: 4
                # Natural spawns are only attempted in chunks within this many chunks of a player (mobs still spawn at
                # least 24 blocks away). Mob caps are unchanged; mobs just spawn closer to players instead of attempts
                # being wasted at the edge of simulation distance. 0 = vanilla (spigot mob-spawn-range).
                chunk-range: 4
                # Recount all entities for mob caps once every this many ticks instead of every tick.
                # Spawns in between still count against the caps. 1 = vanilla.
                state-refresh-interval: 40
                # A chunk in which nothing spawned for 8 tries in a row is tried half as often, down to an eighth. It is back
                # at the normal rate as soon as something spawns there.
                back-off: true
            
                # Naturally spawned mobs join the world one per quiet tick (within a few ticks) instead of all in the tick
                # that picked them. Only with rest-ticks, and not in large crowds.
                queue-spawns: true
            
            # Compatibility & behavior
            compatibility:
            
              # Emulate Bukkit/Paper packet events.
              # Required for ProtocolLib, AntiCheat, Denizen.
              emulate-events: true
            
              # Packets that Pulse will never batch or modify
              ignored-packets: []
            
            
            metrics:
              # Enable internal Pulse metrics collection.
              # Used for "/pulse stats".
              enabled: true
            
              # Metrics update interval (in seconds).
              update-interval: 1
            
              # Metric modules to collect
              modules:
                # Network-level statistics:
                # logical vs physical packets, batching efficiency, saved calls.
                network: true
            
                # CPU usage estimation:
                # compares Pulse execution cost against vanilla packet sending.
                cpu-estimation: true
            
                # Memory & GC impact analysis:
                # tracks reduced allocations
                memory-impact: true
            
            """;
        Files.writeString(FILE.toPath(), template);
    }

}
