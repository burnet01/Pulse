# Aggregate JFR execution samples for one thread: top self frames and top inclusive frames.
import json, subprocess, sys, collections
jfr, thread = sys.argv[1], (sys.argv[2] if len(sys.argv) > 2 else "Server thread")
n = int(sys.argv[3]) if len(sys.argv) > 3 else 40
out = subprocess.run([r"C:\Program Files\Java\jdk-25.0.2\bin\jfr.exe", "print", "--json", "--stack-depth", "96", "--events", "jdk.ExecutionSample", jfr], capture_output=True, text=True, encoding="utf8").stdout
ev = json.loads(out)["recording"]["events"]
selfc, incl, total = collections.Counter(), collections.Counter(), 0
for e in ev:
    v = e["values"]
    if (v.get("sampledThread") or {}).get("javaName") != thread: continue
    frames = [f["method"]["type"]["name"].split(".")[-1] + "." + f["method"]["name"] for f in v["stackTrace"]["frames"]]
    if not frames: continue
    total += 1; selfc[frames[0]] += 1
    for f in set(frames): incl[f] += 1
print(f"samples on '{thread}': {total}")
print("== self =="); [print(f"{c*100/total:6.2f}%  {f}") for f, c in selfc.most_common(n)]
print("== inclusive =="); [print(f"{c*100/total:6.2f}%  {f}") for f, c in incl.most_common(n * 2)]
