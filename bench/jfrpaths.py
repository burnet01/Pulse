# Usage: jfrpaths.py file.jfr Method.name [depth=8] -- most common caller chains above a method (server thread)
import json, subprocess, sys, collections
jfr, target = sys.argv[1], sys.argv[2]
depth = int(sys.argv[3]) if len(sys.argv) > 3 else 8
out = subprocess.run([r"C:\Program Files\Java\jdk-25.0.2\bin\jfr.exe", "print", "--json", "--stack-depth", "96", "--events", "jdk.ExecutionSample", jfr], capture_output=True, text=True, encoding="utf8").stdout
ev = json.loads(out)["recording"]["events"]
total = 0; c = collections.Counter()
for e in ev:
    v = e["values"]
    if v["sampledThread"]["javaName"] != "Server thread": continue
    total += 1
    fr = v["stackTrace"]["frames"]
    names = [f["method"]["type"]["name"].split("/")[-1].split("$")[-1] + "." + f["method"]["name"] + ":" + str(f["lineNumber"]) for f in fr]
    for i, n in enumerate(names):
        if n.split(":")[0].endswith(target):
            c[" <- ".join(names[i:i + depth])] += 1
            break
for k, n in c.most_common(6):
    print(f"{100*n/total:6.2f}%  {k}")
