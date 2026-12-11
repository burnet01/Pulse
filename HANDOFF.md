# Pulse performance work: handoff

## Latest handoff

Goal paused at the owner's request. The target is 2.0 MSPT or less in both 100-bot workloads, with 1.0 MSPT preferred. All numbers here use AC power, simulation distance 6, and the three full 30-second windows.

| Run | Factions MSPT | Crowd MSPT |
|---|---:|---:|
| p27 at handoff | 5.36 | 6.19 |
| Best run of the retained build | 4.24 | 5.06 |
| Replay of the same retained jar | 5.76 | 5.86 |
| p27 replay | 4.41 | See the benchmark results log |

The best tested jar is `bench/run/pulse-activation-clean.jar`. It includes the packet classification table, patch 27 (redundant tracker set operations), and patch 28 (completed activation checks). The same-jar replay was slower overall, so the best numbers have not been reproduced. A paired comparison with fresh runs is needed before attributing small changes to code. The 20-bot spread walk on p27 measured 7.81 MSPT.

New patches 29 and 30 were regenerated and committed locally at the owner's request. They stagger ordinary goal acquisition for resting ground mobs and defer formatting world profiler labels. Neither patch has been compiled into a server jar or benchmarked. The goal acquisition toggle is `performance.entities.stagger-idle-mob-goals`, on by default. Running goals, target acquisition, navigation, and physics retain their usual cadence.

Async tracker, spawn cutoff, and fluid scan experiments were dropped from the feature series. Their jars, JFRs, and patch files remain under `bench/run`. The async scan ran on its worker, but the end-to-end result was mixed (4.29 factions and 5.01 crowd). The spawn cutoff measured 4.67 and 5.34. The fluid trial measured 5.89 and 6.58 while the retained jar also slowed in replay.

Use a clean server build after rebuilding feature patches if incremental compilation is suspect. One incremental build omitted the existing `ServerLevel.pulse$spawnCheckKey` field and failed at runtime. The clean build command is `./gradlew :pulse-server:clean createMojmapPaperclipJar --no-build-cache`. Keep follow-up source drafts out of the generated Minecraft worktree while rebuilding. Paperweight restored a nested stash during patch regeneration in this session.

Pulse is a paperweight fork of Purpur 1.21.11. The goal is the lowest possible MSPT at ~100 players. The target is ~1 ms; 60 players at ~1 ms is acceptable.
State as of 2026-12-11: 26 Minecraft feature patches, all committed on `main` (48967be).

## Current numbers

All at 100 bots, simulation distance 6, from the same world snapshot, laptop on AC power.

| Workload | Start | Now |
|---|---|---|
| factions (60% idle, 30% walk, 10% PvP) | 11.86 ms | 5.37 ms |
| crowd (all moving and attacking every tick) | 9.82 ms | 6.19 ms |
| join (100 players at 50/s) | avg 9.23, p99 46, max 82 | avg 5.87, p99 27, max 53 |

Where the remaining tick time goes (factions profile, server thread):
- entity ticking ~29%, mostly mobs near players (AI and movement)
- entity tracker and movement packets ~12% (`ChunkMap.newTrackerTick`, `ServerEntity.sendChanges`)
- player tick and network ~25%
- chunk ticking and spawning ~11% (`NaturalSpawner.spawnForChunk` ~4.5%, random ticks ~4%)
- packet send path ~6% (`ServerCommonPacketListenerImpl.send` → `PulseBuffer.add` → `Connection.send`)

## Rules (from the owner)

- Stay on the `main` branch. Never create branches. Don't push without asking.
- One paperweight feature patch per optimization. Every behaviour change gets a toggle in `ConfigManager` (pulse.yml), on by default ("aggressive by default"), documented in the config template.
- Don't optimize features owners can disable themselves (advancements were rejected). Suggest the config instead.
- Benchmarks: ~2–3 minutes each, always profiled (JFR), MSPT reported every 30 s, simulation distance 6. The laptop must be on AC power (check `Win32_Battery` BatteryStatus=2); on battery, numbers are invalid.
- Never sit idle waiting on a benchmark. The bench server runs a copied jar, so keep coding while it runs. Don't build with Gradle while a benchmark runs (CPU contention skews results).
- Don't commit `build-data/pulse.at` (it's a line-ending-only change).

## Repository layout

- Minecraft sources with their own git repo: `pulse-server/src/minecraft/java`. The base commit is `13be705` ("pulse File Patches"). Each commit after it becomes `pulse-server/minecraft-patches/features/NNNN-*.patch`.
- Paper server sources: `upstream/paper/paper-server`, base `414c6dcb5`, patches in `pulse-server/paper-patches/features`.
- Pulse's own code (outer repo): `pulse-server/src/main/java/dev/pulsemc/pulse/`. That's `ConfigManager.java` and `network/PulseBuffer.java`.
- Benchmarks: `bench/`. It holds `run-bench.sh`, `run-join.sh`, the bot client `PulseBots.java`, the `jfrq.py` profile analyzer, and the jars/profiles in `bench/run/`.

## Patch workflow

1. Edit files in `pulse-server/src/minecraft/java`. Mark changes with `// Pulse - <Patch name>` or `// Pulse start/end - <Patch name>`.
2. New optimization: `git commit -m "<Patch name>"` with a body explaining the why, the measured cost, and the config key.
   Fix to an existing patch: `git commit --fixup=<hash>`, then `GIT_SEQUENCE_EDITOR=: git rebase -q -i --autosquash 13be705`.
3. Build, from the repo root: `./gradlew rebuildMinecraftFeaturePatches createMojmapPaperclipJar`.
   The jar is written to `pulse-server/build/libs/pulse-paperclip-1.21.11-R0.1-SNAPSHOT-mojmap.jar`. Copy it to `bench/run/pulse-<label>.jar`.
4. Paper-side changes use `./gradlew rebuildPaperServerFeaturePatches`.

Pitfalls seen so far:
- Type-use `@Nullable` on a qualified type must be written `java.util.function.@Nullable Predicate<...>`.
- Never rebase the Minecraft repo while a Gradle build is running.
- Scripted string edits: make sure the anchor text is unique, or the edit applies partially.

## Benchmark workflow

- `bench/run-bench.sh <jar> <label> <bots> <mode> [measure=90] [rate=50] [setup]`
  - Modes: `factions`, `crowd`, `walk`.
  - Always pass setup `"bench platform"`.
  - Example: `./run-bench.sh pulse-p28.jar ac-p28-fac100 100 factions 90 50 "bench platform"`
- `bench/run-join.sh <jar> <label> 100 50` measures the join window.
- Every run restores `bench/run/world-snapshot`, pins the server to CPUs 0–7 and the bots to 8–15, and writes `bench/run/prof/<label>.jfr`.
- Ignore the last 30-second sample of each run: it is distorted by shutdown (TPS 9–10). Compare the first three samples or the avg_mspt line.
- Profiling (fast, cached):
  - `python bench/jfrq.py bench/run/prof/<label>.jfr top 30`
  - `... children ClassName.method [more methods]`
  - `... paths ClassName.method 6`
  - Don't use the old JSON-based scripts; they take minutes.
- Baseline jars and profiles already exist: `ac-base-fac100.jfr`, `ac-p27-fac100.jfr`, `ac-p27-crowd100.jfr`, `join-base100.jfr`.

## Task list, in priority order

1. **Async entity tracker** (expected up to ~12%).
   - Move per-entity tracker updates (`ChunkMap.newTrackerTick`, `TrackedEntity.moonrise$tick`/`updatePlayer`, `ServerEntity.sendChanges`) to worker threads, Pufferfish/Petal style:
     - compute in parallel across entities;
     - keep Bukkit events (`PlayerTrackEntityEvent`), `addPairing`/`removePlayer` side effects and anything touching shared state on the main thread, or queue them back to it.
   - Toggle: `performance.tracker.async`.
   - Existing patch 11 "Throttle stable entity tracker updates" touches the same code; build on it.
2. **Async mob spawning** (~5%).
   - Pufferfish-style: compute `NaturalSpawner.createState` / spawn position selection off-thread, then apply the spawns on the main thread.
   - Existing patches 7, 14 and 15 already stagger spawning and reuse spawn state.
   - Toggle: `performance.spawning.async`.
3. **Lighter near-player mob ticking.**
   - For mobs with no target and not in water or lava, run movement and AI every 2nd tick within activation range.
   - DAB already handles distance-based throttling (`performance.dab.*`). Look at `Mob.serverAiStep`, `LivingEntity.aiStep`/`travel`, `pushEntities`.
   - Verify that farms and mob pushing still behave.
4. **Packet send path** (~6%).
   - `PulseBuffer.add` does 4 class-set lookups and a volatile config read per packet.
   - Precompute a per-class classification, reset it when the config reloads.
   - Avoid `Bukkit.isPrimaryThread()` per packet when already on the main thread.
5. **Smaller items:**
   - `AbstractContainerMenu.broadcastChanges` diffs 46 slots per player per tick (~2%). A dirty flag is only safe if ItemStack mutations are covered.
   - `CriteriaTriggers.LOCATION`/`TICK` cost (~1.7%). Advancements are an owner-configurable feature, so suggest a config change rather than patching it.
   - Random ticks (`ServerLevel.optimiseRandomTick`, ~4%).
6. **Re-measure the spread walk test on the latest jar:** `walk` mode, 20 bots. The last measurement was 8.48 ms on an older build.

After each patch:
- build;
- run factions 100 and crowd 100 (and the join test if login code changed);
- compare against `ac-p27-*`;
- profile with `jfrq.py` to confirm the targeted frames shrank.

## Patch list

1. Cache ServerLevel world border
2. Skip inactive profiler lookups
3. Cheap lagging check
4. Fast biome lookup for loaded chunks
5. Skip PreCreatureSpawnEvent without listeners
6. Dynamic activation of brain
7. Staggered natural spawn attempts
8. Skip idle grounded travel (mobs and standing players)
9. Deadline-based ticket expiry
10. Optimize waypoint manager (locator bar off by default: `performance.waypoints.locator-bar`)
11. Throttle stable entity tracker updates (also skips the redundant `canSee` for already-tracked pairs)
12. Cheap spawn position checks
13. Early grass spread gate
14. Reuse natural spawn state
15. Stagger spawning chunk collection
16. Local nearest player lookups
17. Local nearest player for targeting
18. Entity-centric activation
19. Shared chunk packets
20. Main thread network outbox
21. Async player data prefetch
22. Local broadcasts
23. Batched time statistics
24. Idle player fast path (block effects, push, fluid, wall and pose checks every 4th tick for idle players)
25. Cheap frost checks
26. Ambient mobs sleep out of range (bats and in-water fish/squid lose Paper's airborne/moving activation immunity)

Paper patch "Aggressive performance defaults" changes these defaults:
- explosions optimized
- grass/spawner tick rates 4
- no pathfinding update on block update
- armor stands don't tick
- Alternate Current redstone
- no moving into unloaded chunks
