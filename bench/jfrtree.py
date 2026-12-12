# Call trees of in-tick samples, as a share of the whole tick; several recordings are merged.
#   jfrtree.py a.jfr[,b.jfr] 'Method' depth min% ['Method' depth min% ...]
import collections, sys
import jfrq
st = [s for f in sys.argv[1].split(',') for s in jfrq.load(f) if any('MinecraftServer.tickServer' in x for x in s)]
n = len(st)
def walk(ss, d, ind, minp):
    if d == 0: return
    c = collections.defaultdict(list)
    for s in ss:
        if len(s) > 1: c[s[1]].append(s[1:])
    for k, v in sorted(c.items(), key=lambda x: -len(x[1])):
        if 100 * len(v) / n < minp: break
        print(f"{'  ' * ind}{100 * len(v) / n:5.2f}% {k}")
        walk(v, d - 1, ind + 1, minp)
for i in range(2, len(sys.argv), 3):
    root = sys.argv[i]
    sub = [s[:[j for j, f in enumerate(s) if f.rsplit(':', 1)[0].endswith(root)][-1] + 1][::-1] for s in st if any(f.rsplit(':', 1)[0].endswith(root) for f in s)]
    print('==', root, f'{100 * len(sub) / n:.2f}% of {n}')
    walk(sub, int(sys.argv[i + 1]), 1, float(sys.argv[i + 2]))
