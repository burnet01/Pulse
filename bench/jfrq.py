# Fast JFR queries for the server thread. Parses a recording once (cached next to it as .stacks.pkl), then answers
# any number of queries from the cache.
#   jfrq.py file.jfr top [n]                 self + inclusive hot methods
#   jfrq.py file.jfr children M [M...]       what each method spends its time in (by call line)
#   jfrq.py file.jfr paths M [depth] [M...]  most common caller chains above each method
# Method names match on suffix, e.g. "HashMap.putVal" or "ChunkMap$TrackedEntity.updatePlayer".
import collections, os, pickle, subprocess, sys

# Set PULSE_THREAD="Netty" (prefix) to look at other threads than the server thread.
THREAD = os.environ.get("PULSE_THREAD", "Server thread")
# PULSE_EVENT=jdk.CPUTimeSample reads the Linux CPU time samples instead (host runs record them every 1 ms).
EVENT = os.environ.get("PULSE_EVENT", "jdk.ExecutionSample")
# PULSE_IN=MinecraftServer.tickServer keeps only samples below that method: the part that mspt measures.
INSIDE = os.environ.get("PULSE_IN")
JFR = r"C:\Program Files\Java\jdk-25.0.2\bin\jfr.exe"


def load(path):
    cache = path + ("" if EVENT == "jdk.ExecutionSample" else "." + EVENT) + (".stacks.pkl" if THREAD == "Server thread" else "." + "".join(c for c in THREAD if c.isalnum()) + ".pkl")
    if os.path.exists(cache) and os.path.getmtime(cache) >= os.path.getmtime(path):
        with open(cache, "rb") as f:
            return pickle.load(f)
    # Stream jfr's text output instead of JSON: far less to parse.
    proc = subprocess.Popen([JFR, "print", "--stack-depth", "96", "--events", EVENT, path],
                            stdout=subprocess.PIPE, text=True, encoding="utf8", errors="replace")
    stacks, frames, thread, in_stack = [], [], None, False
    for line in proc.stdout:
        s = line.strip()
        if s.startswith(EVENT + " {"):
            frames, thread, in_stack = [], None, False
        elif s.startswith(("sampledThread", "eventThread")):
            thread = s.split('"')[1] if '"' in s else s
        elif s.startswith("stackTrace = ["):
            in_stack = True
        elif in_stack:
            if s == "]" or s.startswith("]"):
                in_stack = False
                if thread and thread.startswith(THREAD) and frames:
                    stacks.append(tuple(frames))
            elif s and s != "...":
                # e.g. net.minecraft.server.level.ChunkMap$TrackedEntity.updatePlayer(ServerPlayer) line: 1426
                name, _, rest = s.partition("(")
                ln = rest.rsplit("line:", 1)[-1].strip() if "line:" in rest else "-1"
                cls, _, meth = name.rpartition(".")
                frames.append(cls.rsplit(".", 1)[-1] + "." + meth + ":" + ln)
    proc.wait()
    with open(cache, "wb") as f:
        pickle.dump(stacks, f)
    return stacks


def m(frame):
    return frame.rsplit(":", 1)[0]


def matches(frame, target):
    return m(frame).endswith(target)


def top(stacks, n=40):
    total = len(stacks)
    self_c, incl = collections.Counter(), collections.Counter()
    for st in stacks:
        self_c[m(st[0])] += 1
        for name in set(m(f) for f in st):
            incl[name] += 1
    print(f"samples on 'Server thread': {total}\n== self ==")
    for k, c in self_c.most_common(n):
        print(f"{100 * c / total:6.2f}%  {k}")
    print("== inclusive ==")
    for k, c in incl.most_common(n):
        print(f"{100 * c / total:6.2f}%  {k}")


def children(stacks, target):
    total = len(stacks)
    c, hit = collections.Counter(), 0
    for st in stacks:
        for i, f in enumerate(st):
            if matches(f, target):
                hit += 1
                c[st[i - 1] if i > 0 else "<self>"] += 1
                break
    print(f"== {target} ({100 * hit / total:.2f}%) children:")
    for k, n in c.most_common(15):
        print(f"   {100 * n / total:6.2f}%  {k}")


def paths(stacks, target, depth):
    total = len(stacks)
    c = collections.Counter()
    for st in stacks:
        for i, f in enumerate(st):
            if matches(f, target):
                c[" <- ".join(st[i:i + depth])] += 1
                break
    print(f"== {target}")
    for k, n in c.most_common(5):
        print(f"   {100 * n / total:6.2f}%  {k}")


if __name__ == "__main__":
    stacks = load(sys.argv[1])
    if INSIDE:
        stacks = [st for st in stacks if any(matches(f, INSIDE) for f in st)]
    cmd, args = sys.argv[2], sys.argv[3:]
    if cmd == "top":
        top(stacks, int(args[0]) if args else 40)
    elif cmd == "children":
        for t in args:
            children(stacks, t)
    elif cmd == "paths":
        depth = 7
        if args and args[-1].isdigit():
            depth = int(args.pop())
        for t in args:
            paths(stacks, t, depth)
