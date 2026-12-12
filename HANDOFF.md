# Pulse performance work: handoff

## Current target (2026-12-12)

**How to work (owner's rules for this goal):**
- Every test takes 2-3 minutes in total, always profiled.
- Take the newest profile and fix the biggest cost on the tick thread. Leave the bread crumbs.
- Keep patching while a test runs. Never sit idle, and don't ask for permission for test work on dallas-node.

**60 players at about 0.32 average MSPT and a p99 of about 0.65, minimum recorded.** Use `mixed` for 21 AFK, 33 walking and 6 fighting near spawn.
AFK bots send a status packet once a second and keep their view fixed. The active split keeps
the factions benchmark's 10% PvP share. Use AC power, simulation distance 6 and JFR.

### Host campaign p98 to p114 (2026-12-12)

Same setup as p94 to p97 below. From p104 on, HostBench splits a run: 60 s without a profiler (`<label>`), then 60 s with
JFR (`<label>-jfr`). Only the first half counts. Starting and stopping JFR freezes the server for 50 to 90 ms.

| Build | Cold avg | Warm avg | Warm p50 | Warm p99 | What it added |
|---|---|---|---|---|---|
| p93 | 1.18 | 1.06 | 0.91 to 1.11 | 1.9 to 2.3 | start of the campaign |
| p103 | 0.52 | 0.35 | 0.25 | 1.5 to 1.7 | 0120 to 0123 rest ticks, rest player ticks, longer rests, group network handoffs |
| p104 | 0.46 | 0.34 | 0.25 to 0.26 | 1.5 to 1.8 | 0124 skip load stages, rest entity checks |
| p107 | 0.47 | 0.35 | 0.28 to 0.30 | 0.83 to 0.95 | 0125 spread heavy turns, 0126 async level.dat writes |
| p109 | 0.62 | 0.43, 0.39 | 0.31 to 0.40 | 0.94 to 0.95, 1.1 to 1.6 | 0127 queue spawned mobs, 0128 spread chunk saves (the machine was busier: min 0.18) |
| **p110** | 0.52 | **0.33** | 0.28 to 0.29 | **0.81 to 0.91** | 0129 split joins |
| p111 | 0.49 | 0.36, **0.33** | 0.30 to 0.34 | **0.76 to 0.87** | 0130 one lightning roll per tick, 0131 viewer scan in halves |
| p113 | 0.55 | 0.37, 0.36 | 0.34 to 0.36 | 0.74 to 0.95 | 0131 viewer scan in quarters, chunk loader on tick%4==3 |
| **p114** | 0.68 | 0.43, **0.33** | 0.31 to 0.38 | **0.71 to 0.88** | 0132 recount mobs for new arrivals, 0133 frozen mobs burn in daylight (bug fixes) |

**Target (average 0.32, p99 0.65): average about reached (0.33), p99 not.** Best warm p99 is 0.71 in a single 30 s window (p114c).
Part of what is left is not the server: the bench's own commands and reports (about 1 ms, "scheduler") and spark ("end", 1.4 ms).
p113 (quarters) lowered p95 a little against p111 (halves), but p99 is within the noise.

Minimum tick: 0.08 to 0.12 ms. Runs differ by about 20% because the node is shared; on a busy machine even the minimum rises.

**2,000 bots at one spot** (p108, `hostbench run c2000 2000 60 crowd`): 19.4 ms average, p50 17.5, p95 32.3, p99 53.2, max 229,
20 TPS, no kicks, 0 wrong positions of 3,992,324 pairs, 5,676 pairs untracked (not looked into). It needs `max-players` above 2000.

**How the ticks are laid out while ticks rest** (`Turns.canRest()`, up to 128 players): tracker on even ticks (a quarter
of the entities looks at its viewers in each pass), chunk loader and spawning on tick%4==3, queued mobs, chunk saves and activation checks on tick%4==1, full player ticks on ticks
1, 5, ... 29 of 40, mob recount on tick 33 of 40. New periodic work should take a free slot instead of everybody's tick.

**Finding rare slow ticks.** JFR cannot show them: a tick of 1 ms holds one sample. A build with timers around every section
of the tick that prints the 30 slowest ticks and the mean per tick%40 did. What it found: all full player ticks in one tick
(0125), level.dat written on the main thread (44 ms every few minutes, 0126), a spawned mob costing 0.5 ms plus its first tick
(0127), and up to 24 chunk saves per tick five minutes after players joined (0128, found with JFR).

Known side effects of the new defaults, on top of those below: an entity can show up at the edge of the tracking range up to 16
ticks late; chunks load in steps of 4 ticks; a chunk gets its random ticks for 40 ticks at once; a player standing still notices
a changed block under them within 2 s; a naturally spawned mob joins a few ticks after it was picked, and not at all if the place
got blocked meanwhile; a chunk's first autosave after a mass join can come a few minutes later than configured.

**Joins** (`hostbench joins <label> <times> <stay s>`: one bot joins again and again): the longest tick around a join went from
3.2 ms (p109) to 2.8 ms (p110), median of 25. What is left is mostly code that has not run for seconds: about 1,000 nearby player
list entries per player (`NearbyPlayers.addPlayer`, a third of it), the console line and the tracker.

**Thunderstorms** switched off all batching of spawning, about 190 us in every tick (p110n). 0130 rolls once per tick for all chunks.
Not yet run with `weather thunder` on purpose, and lightning rates were only reasoned about, not counted.

**Mob caps were exceeded** (found at p113: 220 monsters against a cap of 35, 40 squids against 5, 169 of the monsters phantoms):
the counts per player are reused for 40 ticks, so a player who just joined or teleported had none (0132), and frozen mobs never
caught fire in the sun (0133, `ai-mode: frozen` only). After both, mobs fell from 457 to 282 and stayed there over repeated runs.
Runs before p114 had more mobs than they should; that hardly changes the averages, because resting mobs cost next to nothing.
Not checked yet: `paper playermobcaps` on p114 while bots are online.

**"Untracked" pairs:** all that were logged are 48 to 54 blocks apart. The bots never send their view
distance, so the server assumes 2, sends 3 chunks and tracks up to 48 blocks for them, although spigot.yml says 64: correct behavior,
not a bug. The 5,676 pairs of the 2,000 bot run probably have the same cause, but their distances were not logged.

**Before production:** a 24 to 48 h run with mob AI on and real players, gameplay compared with Purpur (farms, redstone, villagers,
portals, carts, menus, fresh terrain), killing the server during a save, the real plugin list (login plugins with split joins).

**Not tested:** gameplay beyond the bots (menus, carts, teleports, farms) apart from the owner's play testing on dallas-node.

### Host campaign p94 to p97 (2026-12-12)

All runs: dallas-node (5950X, stock startup command), `hostbench run <label> 60 120 mixed`, simulation distance 6, frozen AI,
parallel player ticks off, Lag Shield off. "Cold" is the first run after a boot, "warm" the second one on the same JVM.
Average MSPT; every run had 20 TPS, no kicks and no wrong positions.

| Build | Cold | Warm | What it added |
|---|---|---|---|
| p93 | 1.18 | 1.06 | baseline |
| p94 | 0.91 | 0.74 | 0114 light player ticks, 0115 batched chunk ticks, 0116 resting minecarts |
| p95 | 0.74 | 0.66 | light ticks in the air, full tick every 10 (idle 20), 0117 sleeping entities |
| p96 | 0.70 | 0.56 | light ticks while hurt, hovering mobs sleep, 0118 tracker and connection looks on turn |
| p97 | 0.62 | 0.50 | 0119 group turns (p50 0.38 to 0.43, p95 1.0 to 1.4: ticks are less equal) |

**Main lesson: rare work is cold work.** At 60 players the thread sleeps for 49 of 50 ms, and the CPU caches forget the
code and data of anything that did not just run. Counters showed 5 full player ticks per server tick at about 15 us each,
and one minecart tick every second tick at 40 us. Staggering work over ticks makes this worse. 0119 "Group turns"
(`dev.pulsemc.pulse.Turns`) therefore puts everybody's turn in the same tick, in groups that grow with the crowd.

Tools: `bench/jfrbuckets.py a.jfr <mspt> [b.jfr <mspt>]` splits the tick into parts in us, `bench/jfrtree.py a.jfr[,b.jfr] Method depth min%`
prints call trees. Counters beat guesses: the sampled share alone does not say whether something is slow or runs often.

Known side effects of the new defaults: items that a plugin changes by editing an ItemStack in place (not through the
inventory) reach the client up to 10 ticks late (20 when standing still); entities show up at the edge of the tracking range
up to 5 ticks late; a cart whose rail is removed notices within 4 ticks; chunks without spawns are tried less often.

### Build p93 (2026-12-12)

**The 0.2 MSPT target is still open.** Patch 0113, `Join completed tick slices`,
is in outer commit `d116c86`, Minecraft commit `4650df9`. The rebuilt Paperclip jar
matches `bench/run/pulse-p93.jar` by SHA-256. Patch reverse-check passed.

- `performance.join-tick-slices` defaults to true. Tracker scans and opt-in parallel
  player ticks wait for all work slices to finish. A late helper cannot claim a completed
  slice. A semaphore bounds outstanding helpers even if workers stall across ticks.
- Keep `performance.players.parallel-ticks.enabled` opt-in. It was on throughout this
  comparison. Frozen AI, movement listener, in-place framing, simulation distance 6, AC.
- The p92 profile recorded four tracker Future.get parks totaling 155.382 ms. Host CPU
  averaged 40.4% on p92 versus 18.5% on p93. Compare modes within p93.

The temporary test plugin switched 0113 off/on/on/off in 30-tick blocks for ten cycles.
Results in ms from `bench/run/p93-ab60-timings.txt` and `bench/run/prof/p93-ab60.jfr`.
JFR used the profile preset with `jdk.ThreadPark#threshold=50 us`. Wait columns total
recorded main-thread parks across each set of 600 ticks.

| 0113 | Mean | Median | p95 | Max | Tracker waits | Player waits |
|---|---|---|---|---|---|---|
| Off | 2.128 | 1.951 | 3.159 | 10.997 | 3.893 | 2.483 |
| On | 2.049 | 1.899 | 2.843 | 9.658 | 0.319 | 1.777 |

Eight of ten cycles favored 0113. Mean paired change -0.079 ms, standard error 0.093 ms.
The mean gain is uncertain. Mixed run windows were 2.159 and 2.017 MSPT at 20 TPS,
no kicks, 3,540 pairs verified, zero wrong or missing. Standalone scheduler checks passed
20,000 concurrent batches, 1,000 batches with delayed helpers, rejection, interruption,
failure propagation and waiting for already claimed work. The test plugin was restored.
For a normal default-settings check use `VERIFY=true bash bench/run-bench.sh pulse-p93.jar p93-default60 60 mixed 60 50 "bench platform"`
in Git Bash. This does not reproduce the temporary A/B instrumentation.

**Next pass:** prioritize whole tick paths. Player bodies and tracking together accounted
for 45.8% of in-tick samples in the seven-run analysis below. In p93, minecart behavior
took 10.9% of all main-thread execution samples. The snapshot and final world each had
ten chest minecarts with zero velocity in the spawn area, deep underground. Investigate
the repeated track projection, move and block effects in OldMinecartBehavior. Verify
rails, slopes, fluids, collisions, inventory behavior and plugin events before changing
the resting path. Keep each test around 2-3 minutes, profile while testing, and leave
outer commits and pushes to the owner.

### Earlier mixed60 runs

Local baseline with patch 0105 (stop checking spawn distances at the first eligible player
within 24 blocks, `performance.entities.short-circuit-spawn-distance`, default true):
`bench/run-bench.sh pulse-p86.jar p86-mixed60 60 mixed 90 50 "bench platform"`.
Frozen AI, MoveListenerSample installed, in-place framing on, Lag Shield off.
2.324 / 2.130 / 2.194 MSPT (2.22 average), 20 TPS, no kicks. Excludes the 10-tick tail.
`bench/run/prof/p86-mixed60.jfr` has 352 server thread samples. ChunkMap.tick under
ServerChunkCache.tick took 20%, entity ticking 17%, connections 16%, chunk ticking 10%.
No matched p85 run yet, so this measures the build as a whole.

Keep each benchmark to about 2-3 minutes including startup and shutdown. Use 60 s of
measurement when startup is slow. Set VERIFY=true to check final player positions.

| Build | 30 s averages (MSPT) | Mean | Tracker share of main thread JFR samples | Positions |
|---|---|---|---|---|
| p87, 0106 slot scans from 32 viewers | 2.085 / 1.876 / 1.905 | 1.96 | 14.0% | 0 wrong, 120 untracked, one PvP death |
| p88, 0107 viewer group bounds | 2.051 / 1.789 / 1.565 | 1.80 | 8.8% | 0 wrong, 0 untracked out of 3,540 |

Both at 20 TPS, no kicks. Single runs with changing warmup costs. From p88 the mixed
client requests respawn on zero health. No respawn was requested during p88.

The following runs use two complete 30 s windows. The comparable first 60 s of the
original p88 run averaged 1.92 MSPT. Ignore the short shutdown tail in results.txt.

| Build | 30 s averages (MSPT) | Mean | Tracker share of main thread JFR samples | Positions |
|---|---|---|---|---|
| p89, 0108 pairing attributes and 0109 stationary block contacts | 2.255 / 2.099 | 2.18 | 14.6% | 0 wrong, 4 untracked |
| p90, 0110 short movement contacts | 2.998 / 2.330 | 2.66 | 13.0% | 0 wrong, 0 untracked |

Both at 20 TPS with no kicks. The p90 block visitor matched the original sequence of
positions, step indices and early exits in 50,000 randomized comparisons. These runs
do not demonstrate an MSPT gain for patches 0108-0110.

p88-repeat60 averaged 2.00 (2.050 / 1.956), 20 TPS, 0 wrong or untracked after one respawn.
The p91 local tests alternated four settings every 25 ticks in mirrored groups, then
reversed the order on the second run. All 3,540 pairs correct both runs, 20 TPS.
Each cell is the mean of 300 ticks per run. The timers are in bench/run/p91-ab*-timings.txt.

| 0108-0110 | 0111 inline scan | First | Reverse |
|---|---|---|---|
| off | off | 1.971 | 1.930 |
| off | on | 1.823 | 1.979 |
| on | off | 1.698 | 1.973 |
| on | on | 1.774 | 1.964 |

No repeatable gain for 0111. Default off from p92. The temporary benchmark plugin was
restored after the tests. The ordinary plugin does not alternate settings.

### p92 mixed60 (60 seconds, AC, simulation distance 6)

Patch 0112 reuses the loaded chunk for idle contacts. ParallelPlayers now accepts
32+ players with adaptive batches under the existing opt-in parallel-ticks setting.
The temporary plugin alternated serial / parallel / parallel / serial every 30 ticks
for ten cycles. It was restored afterward. See p92-ab60-timings.txt under bench/run.

| Mode | Ticks | Mean | Median | p95 | Max |
|---|---|---|---|---|---|
| Serial | 600 | 2.759 | 2.188 | 3.945 | 94.154 |
| Parallel | 600 | 2.397 | 2.115 | 3.827 | 16.909 |

90-91% of player bodies qualified while enabled. Six of ten cycles favored parallel.
One slow serial group dominates the difference. Keep parallel ticks opt-in. 20 TPS,
no kicks, 0 wrong out of 3,538 tracked pairs. bot17 and bot19 did not track each other
at 52.77 blocks. Cause unverified.

Across p87 through p91 (7 runs, 1,178 Server thread execution samples inside
MinecraftServer.tickServer), mutually exclusive groups were player bodies 25.9%,
tracker 19.9%, other entities 14.3%, chunk ticks 12.1%, minecarts 9.1%, other
connections 4.9%, items 3.8%. These percentages exclude between-tick processing.

## Previous handoff (1000-player campaign, 2026-12-11)

The previous goal was **1000 players at 20 TPS, at about 10 to 15 MSPT**.
- Every optimization is a feature patch with a config toggle.
- Optimizations that keep vanilla behavior are on by default. Anything with a thread-safety or behavior risk is opt-in.

### 1000 players in one spot: target reached (p76)

| Run | Workload | Average | 30 s windows | Wrong positions |
|---|---|---|---|---|
| p70 | 1000 crowd | 27.5 | 28.0 / 27.0 | 0 |
| p73 | 1000 crowd, interval 4 | 20.3 | 20.6 / 20.0 | 0 |
| p74 | 1000 crowd, interval 4 | 15.8 | 15.0 / 16.5, then **crashed** | 0 |
| p75 | 1000 crowd, interval 4 | 14.1, repeat 14.8 | 14.5 / 13.7, 15.2 / 14.4 | 0 |
| p75 | 1000 crowd, interval 1 (default) | 13.6 | 13.8 / 13.3 | 0 |
| **p76** | 1000 crowd, interval 1 (default) | **13.0** | 13.4 / 12.5 | 0 of 996,714 pairs |
| p75 | 500 crowd, interval 4 | 8.4 | 8.5 / 8.3 | 0 |
| **p76** | 1000 spread over three worlds, AI on | **14.15** | 14.2 / 14.1 | not checked |

All at 20 TPS with no kicks. Bench settings that differ from the defaults:
- Crowd runs: frozen mob AI, Lag Shield off, `in-place-packet-framing: true`, `max-batch-size: 512`, simulation distance 6.
- The spread run uses normal AI and also turns on parallel worlds and player ticks, melee goal probes and narrow viewers.

Read these before quoting the numbers:
- **No plugins listen to events in the bench.** Patches 0093 and 0095 to 0097 only help while nothing listens to `PlayerMoveEvent`, `GenericGameEvent`, `PlayerInteractEvent` or `PlayerNaturallySpawnCreaturesEvent`. Most real servers have a `PlayerMoveEvent` listener. This has not been measured with one.
- `crowd-player-interval: 4` no longer helps. Leave it at 1.
- About 2,300 of 999,000 pairs are untracked in each 1000 crowd run. One killed bot explains about 2,000; the rest is unexplained.
- p74 crashed because the tick thread could read a shared batch that no network thread had prepared. `SharedFrames.View.batch()` now prepares it. Builds with the 0090 to 0092 patches but without that change can crash.

| Patch | What it does | Config |
|---|---|---|
| 0081 Shared broadcast frames | encodes a broadcast once, network threads copy each viewer's part | `performance.network.shared-broadcast-frames` |
| 0082 to 0084 | skips an unused nearby list, visibility checks nobody needs, and uses bit masks for tracked pairs | |
| 0085 Share player chunk tickets | one ticket per chunk instead of one per player | `performance.chunk-loading.share-player-tickets` |
| 0086 Check changed viewer lists on workers | | `performance.tracker.parallel-list-check` |
| 0087 Find crowd sound listeners by slot | | |
| 0088 Skip entity pushing | no pushing between mobs and players; cramming still works | `performance.entities.skip-pushing` |
| 0089 Batched movement statistics | | `batch-time-statistics` |
| 0090 Find tracker changes by slot | the largest single win, p73 to p74 | `performance.tracker.slot-scan` |
| 0091 Skip idle chunk loader ticks | | `performance.chunk-loading.skip-idle-players` |
| 0092, 0094 | cheap checks for debug subscribers, server activity and unchanged menu slots | |
| 0093 Skip move event rollback | players were moved back and forward again for every `PlayerMoveEvent` | `performance.entities.skip-move-rollback` |
| 0095 to 0097 | skips game events, swing raytraces and spawn events nobody listens to | |

### KOTH crowd pass

The p65 build held 20 TPS with **500 bots in one uncapped crowd at 17.93 MSPT**. Both full windows held all 500 connections. The worst full-window p95 was 35.84 MSPT. Test settings were G1, AC power, simulation distance 6, Lag Shield off, and frozen mob AI. This is a separate workload from the 19.69 MSPT spread test.

The p66 run with pickup indexing and in-place framing averaged **18.67 MSPT**, with 20 TPS and no kicks. The worst full-window p95 was 33.40 MSPT. This run did not demonstrate a lower average. Direct buffer allocation was present in a smaller share of sampled Netty stacks (17% versus 24%), while total Netty samples increased.

- Patch 0078 adds opt-in `performance.network.in-place-packet-framing`. The encoder reserves header space so small packets can reuse the same buffer through compression and length framing. The fallback still handles large, shared, and read-only buffers. A Netty EmbeddedChannel check passed 192 byte-for-byte cases.
- Patch 0079 adds `performance.players.index-touch-candidates`, enabled by default. Pickup scans omit exact vanilla server-player entries, whose touch handler is empty. Other entities keep their scan order.
- Patch 0080 keeps recent outbox capacity across short final batches under the existing `performance.network.reserve-reused-outbox-capacity` toggle.
- The fresh 500-bot JFR put roughly 5% of main-thread samples in outbox array growth and roughly 2% in the pickup entity lookup. Netty direct buffer allocation appeared on roughly 24% of sampled Netty stacks.

### Current optimization pass

The last valid uncapped crowd result is **12.74 MSPT at 500 players**. The uncapped 1,000-player attempts reached 1,000 online, but the server lost players during measurement. Those profiles can identify hot paths. Treat their MSPT as diagnostic only.

- Patch 0066 reuses packet outbox lists after Netty finishes draining them. The toggle is `performance.network.reuse-outbox-batches`, enabled by default.
- The fast entity broadcast path now includes swing and other animation packets. In the uncapped 1,000-player profile, swing handling accounted for 20% of sampled server-thread stacks and outbox array growth accounted for 11%.
- Patch 0067 reuses Hub mode's distance selection array and adds `hub.refresh-interval-ticks`. The default is 20. Hub area membership is still checked every 20 ticks. The 60-tick trial applies only to the benchmark hub.
- Patch 0068 aggregates logical packet metrics once per broadcast. Its toggle is `performance.network.aggregate-broadcast-metrics`, enabled by default.
- Patch 0069 queues nearby sounds through the existing fast broadcast path while honoring packet filters and visibility. Its toggle is `performance.network.fast-local-sound-broadcast`, enabled by default.
- Patch 0070 adds optional crowd movement throttling. `performance.tracker.crowd-player-interval: 1` disables it. The defaults for `crowd-player-viewers` and `crowd-player-distance` are 128 and 8 blocks. The fast path resynchronizes viewers after skipped updates.
- Patch 0071 skips repeated spatial-index checks within the same section and retains the thread ownership check. Its toggle is `performance.entities.skip-same-section-move-checks`, enabled by default.
- Patch 0072 adds `parallel-world-ticking.player-ticks`, off by default. It runs established player tick bodies on their world workers when at least two worlds contain players. Packet processing, connection housekeeping, and disconnects stay on the main thread. The opt-in changes the threading of plugin callbacks raised by a player tick.
- Patch 0073 avoids horizontal nearby-player map updates on vertical-only section changes. Patch 0074 uses the smaller nearby-player list when it can establish the exact nearest distance for natural spawning. The toggles are `performance.entities.skip-vertical-player-area-updates` and `performance.entities.local-spawn-player-distance`.
- Patch 0075 reserves capacity before reusing a packet outbox list. Its toggle is `performance.network.reserve-reused-outbox-capacity`. Patch 0076 adds `performance.tracker.narrow-nearby-viewers`, off by default, to scan a smaller player list for short-range entities. It uses the original viewer scan when a tracking event listener is registered.
- Patch 0077 adds `performance.mobs.async-pathfinding.melee-goal-probes`, off by default. It uses the existing off-thread finder for melee goal probes, keeps active navigation separate, and drops outdated results. With pathfinding event listeners registered or a target already in melee range, it keeps the synchronous path.
- The steady-state harness waits for all bots to spawn before starting their movement and combat. It rejects a measured sample with an unexpected count. Disable Lag Shield on fixed-distance comparisons because it can lower simulation distance during a crowded join.
- Packaging needed a larger Gradle heap on this laptop. The p58 through p60 jars built with `./gradlew "-Dorg.gradle.jvmargs=-Xmx2g -XX:MaxMetaspaceSize=512m" createMojmapPaperclipJar`.

### Where we are

Runs use the laptop on AC power and simulation distance 6. Results are in `bench/results.txt`; JFR profiles are in `bench/run/prof/<label>.jfr`.

| Players | Bench | Avg MSPT | p95 / p99 | Run label |
|---|---|---:|---|---|
| 100 | crowd | 3.37 | | best (11.86 at the start) |
| 300 | factions, AI frozen | 6.55 | | ac-p47-fac300 |
| 300 | factions, AI on | 7.01 | 10.4 / 14.8 | p55-ai-pathtrue-fac300 |
| 300 | spread over 150 blocks | 7.77 | | ac-p47-spr300 |
| 500 | crowd (all in one spot), G1 | **12.74** | 32.5 / 37.1 | p56-g1-crowd500 |
| 1000 | spread across three parallel worlds, AI on | **31.43** | 43.35 / 70.93 | p59-3w-spread1000 |
| 1000 | spread across three parallel worlds, AI on | 32.88 | 45.17 / 62.02 | p60-3w-spread1000 |
| 1000 | spread across three parallel worlds, AI on | 31.77 | 49.68 / 82.67 | p61-3w-spread1000 |
| 1000 | spread, parallel worlds and player ticks, AI on | **21.36** | 29.14 / 44.81 | p62-3w-parallel-player-spread1000 |
| 1000 | spread, parallel worlds and player ticks, AI on | 22.96 | 28.68 / 54.39 | p63-3w-parallel-player-spread1000 |
| 1000 | spread, parallel player ticks and narrower viewer lists, AI on | **21.05** | 27.67 / 47.62 | p64-3w-narrow-spread1000 |
| 1000 | spread, parallel player ticks, narrower viewers and async melee probes, AI on | **19.69** | 27.31 / 48.46 | p65-3w-melee-probes-spread1000 |
| 1000 | capped crowd, cap 96, refresh 60 ticks | 51.30 | 123.37 / 232.95 | p59-hub96-crowd1000, first full window only |

The p59 spread run held 19.97 and 20.00 TPS across two full 30-second windows. The p60 and p61 repeats stayed at 19.97?20.00 TPS. All three kept 1,000 bots online without kicks. Parallel player ticking then cut average MSPT by 33% from p61 to p62, with 19.97 and 20.00 TPS and no kicks. JFR confirmed player tick bodies ran on the three world ticker threads. Tail percentiles in the table exclude the short cutoff samples. The spread profile put 67% of main-thread samples under the player tick inside `Connection.tick`. The p63 run held 20.00 TPS. Its JFR recorded fewer natural-spawning samples, while end-to-end MSPT was higher than p62. The p64 run held 20.00 TPS without kicks. Compared with p63, its JFR recorded fewer tracker update and packet outbox growth samples. Its average was within 0.31 MSPT of p62. The p65 run held 20.00 TPS for both full windows with all 1,000 bots online and no kicks. Compared with p64, synchronous melee path searches went from 147 sampled world-tick stacks to zero, and off-thread path samples went from 30 to 151. The p65 run ended with 5,063 loaded chunks versus 5,429 in p64, so the measured MSPT difference cannot all be assigned to the path change. The capped crowd run lost connections after its first full window and did not yield a valid 60-second result. The chart is in `bench/run/pulse-mspt.svg`.

### Results from the last session

| Test | Result | Default |
|---|---|---|
| Parallel world ticking, 300 spread out (bots in one world) | 7.87 vs 7.77 ms; no thread errors | opt-in |
| Async pathfinding, 300 factions, AI on | 7.01 vs 6.90 ms average (noise); p99 14.8 vs 25.3 ms | on |
| Entity culling, 300 factions, AI on, baseline 7.01 | 8.57 ms with the result cache; 15.70 ms before the cache | opt-in |
| Parallel sensors, 300 factions, AI on, few brain mobs | 7.36 vs 7.01 ms (noise) | opt-in |
| ZGC vs G1, 500 crowd | ZGC 18.83 ms vs **G1 12.74 ms**: keep G1 | n/a |
| Parallel world ticking, 300 bots over 3 worlds | **10.60 → 6.80 ms** | opt-in |
| Parallel sensors, 400 villagers | 12.66 → 17.24 ms (slower, keep off) | opt-in |

### Patches added in this campaign (`pulse-server/minecraft-patches/features`)

| Patch | What it does | Config |
|---|---|---|
| 0043 Fast entity broadcast | classifies the packet once and queues it for each eligible connection | `network` toggles |
| 0044 SOTW | /sotw with bossbar and opt-out (BeerSpigot-style) | `sotw.bossbar` |
| 0045 TNT merging | identical primed TNT merges and explodes N times | `performance.entities.merge-tnt` |
| 0046 Staggered pickup scans | | `performance.players.pickup-interval` |
| 0047 Skip same-chunk map updates | | |
| 0048 Spawn limit early exit | | |
| 0049 Footstep toggles | | `performance.players/mobs.footstep-sounds` |
| 0050 Far viewer throttle | far viewers get every 3rd movement packet | `performance.tracker.far-player-*` |
| 0051 Leaf decay toggle | | `performance.chunks.leaf-decay` |
| 0052 Global spawner values | | `spawners.*` |
| 0053 Allocation-free outbox entries | | |
| 0054 Defer tracker list changes | | `performance.tracker.change-interval` |
| 0055 Sleep idle block entities | furnaces, brewing stands and campfires | `performance.block-entities.sleep-idle` |
| 0056 Hub mode | nearest-N players in hub areas; API `dev.pulsemc.pulse.api.hub.PulseHub` | `hub.*` (cap off by default) |
| 0057 Async player data writes | | `performance.players.async-data-saves` |
| 0058 Lag Shield | lowers simulation, then view distance, during spikes, and restores them after | `lag-shield.*` |
| 0059 Preload player data | runs on the async login thread | |
| 0060 Compact block entity tickers | | |
| 0061 Parallel world ticking | one thread per world | `parallel-world-ticking.*` (opt-in) |
| 0062 Async pathfinding | A* on workers for moveTo and recompute | `performance.mobs.async-pathfinding.*` |
| 0063 Skip zero movement + attribute lookups | from VMP and Gale | `performance.entities.skip-zero-movement` |
| 0064 Raytrace entity culling | anti-ESP and bandwidth | `entity-culling.*` (opt-in) |
| 0065 Parallel sensor phase | | `performance.mobs.parallel-sensors.*` (opt-in) |

Also in this campaign:
- The paper patch `0002-Cheap-canSee`.
- Outer code in `pulse-server/src/main/java/dev/pulsemc/pulse/`: Sotw, MemoryReleaser, LagShield, ParallelWorlds, AsyncPaths, EntityCulling, ParallelSensors, plus ConfigManager and StartupOptimizer additions.

### Thread-safety design of the opt-in parallel features

**Parallel world ticking**
- Workers are moonrise `TickThread` instances.
- Cross-world `teleport()` calls made during the phase are queued by `ParallelWorlds.mustDefer`/`defer` and run on main afterwards.
- Only the player's own world thread may use the packet buffer and outbox (`ownsConnection` / `ownsOutbox`). Any other thread sends directly.
- Changes made so shared state is safe across worlds:
  - Hopper and redstone static flags are thread-local in parallel mode.
  - Scoreboard methods are synchronized.
  - `MapIndex.getNextMapId` and `DimensionDataStorage` are synchronized.
  - The tracker slot allocator is locked.
  - `ActivationRange.maxBB` was made a local variable.
  - Mid-tick tasks and the parallel tracker scan are skipped during the phase.

**Async pathfinding**
- Only `moveTo` and `recomputePath` go async. Direct `createPath` callers (brain behaviors, plugins) stay synchronous.
- One search runs per mob at a time.
- The region snapshot is built on main.
- Each navigation creates its own PathFinder and NodeEvaluator; the evaluator flags are copied from the main one.
- The path-type cache is bypassed on worker threads.
- The marker `PathNavigation.PULSE_PENDING` keeps `isDone()` false while a search is in flight.

**Parallel sensors**
- The world thread waits while sensors run, so the world doesn't change underneath them.
- Each sensor writes only its own mob's brain.
- Targeting conditions are thread-local, and `AttributeMap` creates missing instances under a lock.
- Only sensors in the `ParallelSensors.SAFE` whitelist run early. POI, block-search and plugin sensors run normally.

**Culling**
- Called from tracker `updatePlayer`, which may run on the parallel tracker scan threads.
- Results are cached per entity in `Entity.pulse$cullCache` (viewer id → visible/hidden until a given tick).
- Chunk reads use `getChunkIfLoaded`, which uses a lock-free map.

### Workflow

**Building**
- The Minecraft source git repo is `pulse-server/src/minecraft/java` (base commit `13be705`).
- Fixups: `git commit -qa --fixup=<hash>`, then `GIT_SEQUENCE_EDITOR=: git rebase -q -i --autosquash 13be705`.
- Regenerate patches with `./gradlew rebuildMinecraftFeaturePatches`.
- Build with `./gradlew createMojmapPaperclipJar -q`, then copy the jar to `bench/run/pulse-pNN.jar`.

**Benchmarks**
- `bench/run-bench.sh <jar> <label> <bots> <factions|crowd|walk|spread> [measure] [rate] [setup cmd]`
- Configs are restored from `bench/run/preopt/`. Append test settings to `run/pulse.yml`; the crowd tests use `performance.mobs.ai-mode: frozen`.
- Bench plugin commands: `bench platform N`, `bench factions N`, `bench villagers N` (a pen with workstations) and `bench worlds` (round-robins joining bots over the overworld, nether and end pads).
- Rebuild the plugin with javac, using the classpath `run/libraries` plus `run/versions`, then package it with `jdk-25.0.2/bin/jar` into `run/plugins/PulseBench.jar`.
- `PULSE_GC=zgc` switches the start script to ZGC. G1 is better here.
- Analyze profiles with `python bench/jfrq.py <jfr> top N | children <m> | paths <m>`.

**Rules**
- No Gradle builds while a bench runs.
- Keep runs to about 2 to 3 minutes.
- Noise is about ±0.5 ms at 100 players and ±1 ms at 300.

### Remaining hotspots

1. In the 1,000-player spread profile, world workers spent about 12% of their samples in tracker updates and about 11% in natural spawning. Compare p62 through p64 at the same population with JFR when isolating either cost.
2. In p62, synchronous melee goal paths accounted for about 5% of sampled world-tick stacks. The p65 opt-in moved the sampled path work to the existing pathfinder workers. Its p95 was 27.31 MSPT and max was 235.14 MSPT across the two full windows.
3. The uncapped 1,000-player crowd still exceeds capacity on this laptop. A Hub cap of 96 reached 51.30 MSPT for one full 30-second window before disconnects. The spread result had no visibility cap.
4. The server process is pinned to logical CPUs 0?7 and bots to 8?15. A short p62 warmup sample used about 84% of the server's assigned CPU time.

### Last runs

All runs: 300 bots on the factions bench, AI on, jar `bench/run/pulse-p57.jar`, 60 s measured. No server errors in any run.

| Run | Setup | Avg MSPT | p95 / p99 |
|---|---|---:|---|
| p57-3w-pwtOff | `bench worlds` (bots split over the overworld, nether and end) | 10.60 | 14.5 / 17.3 |
| **p57-3w-pwtOn** | same, `parallel-world-ticking.enabled: true` | **6.80** | 10.6 / 16.0 |
| p57-vill-sensOff | `bench villagers 400` | 12.66 | 17.6 / 24.2 |
| p57-vill-sensOn | same, `parallel-sensors.enabled: true` | 17.24 | 29.7 / 36.8 |

**Parallel world ticking** cut MSPT by 36% with three busy worlds. It is a strong candidate to recommend for HCF and factions servers, after they test their plugins on it.

**Parallel sensors** are *slower* on this laptop.
- The server thread spends more time parked waiting for the workers (1,119 vs 1,408 server-thread samples).
- The work per mob is too small for the hand-off cost on these cores.
- Possible causes are contention with the tracker and network threads, or lock and cache traffic in shared maps.
- Keep it off. Before investing more: profile the worker threads, and try running it only when there are 500+ due mobs, using bigger batches, or using the tracker's existing pool.

---

## Earlier handoff (100-player phase)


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

## Host runs on the stock startup command (p78-p80, 2026-12-11)

Host: Ryzen 5 5600G, shared with other tenants (machine 60%+ busy during runs), Pulse as plain `server.jar` with the
panel's own flags, bots on the same machine (cpus 4,5,10,11), 1000 bots at one spot, 20 TPS, 0 wrong positions.

| Build | Change | Crowd mspt | Join window (avg, TPS) | Everyone quits |
|---|---|---|---|---|
| p76 (old launcher, own flags) | - | 28.5-35.8 | - | one tick of 2.0-2.7 s |
| p78 | 0099 Spread mass disconnects | 24.8 (30.1 with a PlayerMoveEvent listener) | 54.6 ms, 14.9 TPS | 11-13 s, longest tick 65-96 ms |
| p80 | 0100 Spread mass joins, batched usercache saves, advancements off by default | 22.5 (1001 players) | 35.6 ms, 20.0 TPS | longest tick 51 ms |

- One run each, and other tenants add noise: differences of a few ms in crowd mspt are not proven. Join/quit gains are.
- p80 with 60 idle players (61 online): 2.0-2.4 ms median, about a minute after boot. Empty server: 0.09 ms.
- `advancements.enabled` now defaults to false. A pulse.yml that already says true keeps it on.
- Left in the p80 crowd profile: movement packets ~27%, player ticks ~23%, tracker ~13%, spawning ~10%. GC 338 ms per minute.
- `parallel-world-ticking` splits by world, so it does not help a crowd in a single world.
- Not tested yet: p79/p80 on the laptop, and p80 with the move listener.

## 0101 Parallel player ticks (p82, 2026-12-12)

`performance.players.parallel-ticks.enabled` (opt-in, default false), `.threads` (0 = a third of the CPU threads, max 4).
Ticks players of the *same* world on several threads. 0072 (`parallel-world-ticking.player-ticks`) only splits by world.

- `ServerPlayer.pulse$canTickQuietly()` decides per player and tick. Only players who stand or walk on plain blocks run on
  workers; hurt, airborne, swimming, digging, riding, potion effects, open containers, maps, tick enchantments etc. stay on main.
- What turns up during such a tick and reaches further (damage, pickups, pose, equipment, slot changes) goes through
  `ParallelPlayers.defer` and runs on main right after, in player order. Workers never fire events.
- Workers are not TickThreads on purpose, so Paper's own checks throw on a mistake. The feature then logs it and turns
  itself off until restart. This caught one race (`Entity.getInBlockState`), fixed in the patch.
- Inactive below 64 players or with advancements on.

1000 bots, one spot, 60 s, 20 TPS, no kicks, 0 wrong positions:

| Where | Off | On | Ticks run in parallel |
|---|---|---|---|
| Host (5600G, stock flags), off/on/off/on | 23.6, 22.3 | **17.0, 16.4** | 74-89% |
| Laptop, one run each | 15.6 | 13.7 | 59-63% (bots float over uneven ground there) |

- "Wrong positions" of exactly 0.2 (host p76, laptop p81) were the bots, not the server: CraftBukkit can drop the first
  move after a correction (same code in the Paper base). Real clients resend their position every second; the bots now do too.
- Left on the host with it on: movement packets ~34%, tracker ~13%, natural spawning ~11%, player chunk loader ~5%.
- Not tested: real clients, plugins, fights with many hurt players, several busy worlds.

## New host and patches 0102 to 0104 (p82-p85, 2026-12-12)

The test host is now a Ryzen 9 5950X (16c/32t). Numbers from the old 5600G are not comparable. Stock startup flags.

1000-bot crowd in one spot, 20 TPS, no kicks, 0 wrong positions:

| Player tick threads (p82, no CPU limit) | 1 | 2 | 3 | 4 | 6 | 8 |
|---|---|---|---|---|---|---|
| mspt | 13.8 | 12.3 | 11.0 | 10.4 | 10.0 | 9.8 |

- p83 in the same test: 12.9 (1), 9.9 (4), 9.6 (8), 9.4 (16). Automatic thread count is now half the CPU threads, at most 8.
- Limited to 4 / 8 / 12 CPU threads, p82's best was 13.4 / 12.5 / 11.3. The owner wants no more CPU-limit or thread tuning.
- **Separate runs differ by 1-2 ms** (p83 profiled: 12.4 on, 17.3 off; p82 the same way: 11.9 and 15.3). Use `hostbench toggle` for small gains.
- Movement packets are handled *between* ticks: about 7 ms of main thread time per tick at 1000 players that mspt does not show.

Other scenes (p83, one run each, mob AI frozen):

| Scene | mspt | Biggest main thread costs |
|---|---|---|
| 1000 spread over natural terrain, parallel ticks on | 15.8 | player ticks 27%, tracker 20%, spawning + random ticks 15%, entities 15% |
| 300 explorers flying into new terrain (`walk`) | 18.0 then 27.5, still rising | spawning 20%, random ticks 13%, player ticks 12%, player chunk loader 10%, scheduled block ticks 10% |

Patches:
- 0102 Cheaper movement packets: `justTeleported` was never cleared after a teleport, so every later move was rolled back and redone.
  Also skips a repeated position reset and supporting-block lookup. mspt gain not proven (within the noise).
- 0103 Group players by chunk for spawning: "is a player near this chunk" compares occupied chunks, not every player. **Not measured.**
  Switch for measuring: `hostbench toggle p85g 1000 20 ca.spottedleaf.moonrise.common.misc.NearbyPlayers#pulse$group`
- 0104 Cheaper spawning and random ticks for spread out players: no scan of all players for spawn attempts far from anyone; random tick
  range is checked every 8 ticks per chunk.
- **p85, 300 explorers: 18.9 average (15.0 then 22.8), p83: 22.8 (18.0 then 27.5).** One run each, 20 TPS, no kicks. Not a clean
  comparison: the p85 run flew over terrain the p83 run had already generated, so scheduled block ticks fell from about 8% to 0.4%.
  That may be about half of the gain. In the profiles the nearest-player check went from 8.3% to 5.4% of the main thread and the
  random tick range check from 7.4% to 1.9%. For a fair rerun, use fresh terrain for both builds.
- Still rising with the number of loaded chunks (4151, then 8074). Spawn attempts are now the largest item (20%).

Host bench commands: `hostbench run <label> <bots> <seconds> [crowd|spread|walk]`, `suite ... parallel`, `threads`, `toggle`.
Extra real players do not invalidate a run, and only bot player files are wiped.

Next:
1. Explorers: spawn attempts (`NaturalSpawner.spawnCategoryForChunk`, 16%), random ticks (`ServerLevel.tickChunk`, 8%), scheduled
   block ticks in new terrain (`LevelTicks.runCollectedTicks`, 8%, probably fluids; not checked) and
   `RegionizedPlayerChunkLoader.updateQueues` (9%).
2. Movement packets on several threads (largest item in the crowd, risky, should be opt-in).
3. The spread bots float over uneven ground but claim to be on it, so only 45% of their ticks qualify for parallel ticks. That is not
   representative. The Go bots in PrimeTiers/MC-Bot (`go-mcbots`, supports 1.21.11, `swarm` package) have real physics.
4. Mob AI on; 60 players against mc-complex.
