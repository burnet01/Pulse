# For a target frame, show which immediate callers account for its inclusive samples on a thread.
import json, subprocess, sys, collections
jfr, target = sys.argv[1], sys.argv[2:]
out = subprocess.run([r"C:\Program Files\Java\jdk-25.0.2\bin\jfr.exe", "print", "--json", "--stack-depth", "96", "--events", "jdk.ExecutionSample", jfr], capture_output=True, text=True, encoding="utf8").stdout
ev = [e for e in json.loads(out)["recording"]["events"] if (e["values"].get("sampledThread") or {}).get("javaName") == "Server thread"]
total = len(ev)
for t in target:
    c = collections.Counter()
    for e in ev:
        fr = [f["method"]["type"]["name"].split("/")[-1] + "." + f["method"]["name"] + ":" + str(f.get("lineNumber")) for f in e["values"]["stackTrace"]["frames"]]
        for i, f in enumerate(fr):
            if f.split(":")[0] == t and i + 1 < len(fr): c[fr[i + 1]] += 1; break
    print(f"== callers of {t} ({sum(c.values())*100/total:.2f}%)")
    for f, k in c.most_common(12): print(f"   {k*100/total:6.2f}%  {f}")
