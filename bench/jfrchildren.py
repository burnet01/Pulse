# Show the immediate callees (children) of a frame, weighted by inclusive samples.
import json, subprocess, sys, collections
jfr, targets = sys.argv[1], sys.argv[2:]
out = subprocess.run([r"C:\Program Files\Java\jdk-25.0.2\bin\jfr.exe", "print", "--json", "--stack-depth", "128", "--events", "jdk.ExecutionSample", jfr], capture_output=True, text=True, encoding="utf8").stdout
ev = [e for e in json.loads(out)["recording"]["events"] if (e["values"].get("sampledThread") or {}).get("javaName") == "Server thread"]
total = len(ev)
for t in targets:
    c = collections.Counter(); inc = 0
    for e in ev:
        fr = [f["method"]["type"]["name"].split("/")[-1] + "." + f["method"]["name"] + ":" + str(f.get("lineNumber")) for f in e["values"]["stackTrace"]["frames"]]
        for i in range(len(fr) - 1, -1, -1):
            if fr[i].split(":")[0] == t:
                inc += 1; c[fr[i-1] if i > 0 else "<self>"] += 1; break
    print(f"== {t} ({inc*100/total:.2f}%) children:")
    for f, k in c.most_common(14): print(f"   {k*100/total:6.2f}%  {f}")
