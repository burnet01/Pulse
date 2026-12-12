# Where the tick goes: splits the server thread's in-tick samples into top-level parts, as a share and in microseconds.
#   jfrbuckets.py file.jfr avg_mspt [second.jfr avg_mspt]
import collections, sys
import jfrq
B = [('player bodies', ['tickPlayerBody']), ('connections, rest', ['tickConnection']),
     ('mob spawning', ['NaturalSpawner', 'pawningChunk', 'CustomSpawner']), ('random ticks', ['iterateTickingChunksFaster']),
     ('chunk ticks, rest', ['ServerChunkCache.tickChunks']), ('tracker', ['newTrackerTick']), ('player chunk loader', ['RegionizedPlayerChunkLoader.tick']),
     ('ticket expiry', ['purgeStaleTickets']), ('minecarts', ['AbstractMinecart.tick']), ('ServerPlayer.tick', ['ServerPlayer.tick:']),
     ('entities, rest', ['EntityTickList.forEach']), ('worlds, rest', ['ServerLevel.tick'])]
out = []
for i in range(1, len(sys.argv), 2):
    st = [s for s in jfrq.load(sys.argv[i]) if any('MinecraftServer.tickServer' in f for f in s)]
    c = collections.Counter()
    for s in st:
        c[next((n for n, keys in B if any(k in f for f in s for k in keys)), 'server, rest')] += 1
    out.append((c, len(st), float(sys.argv[i + 1]) * 1000))
for n in [b[0] for b in B] + ['server, rest']:
    print(f'{n:20s}' + ''.join(f'{100 * c[n] / t:7.1f}% {us * c[n] / t:6.0f} us' for c, t, us in out))
print(f'{"total":20s}' + ''.join(f'{t:6d} s {us:6.0f} us' for c, t, us in out))
