#!/usr/bin/env bash
# Usage: run-join.sh <jar> <label> <bots> [joinPerSec=50]
# Login benchmark: warms the JIT with a throwaway wave of 20 bots, then profiles (JFR) and samples MSPT while
# <bots> fresh players join at <joinPerSec> onto spawn and idle. Reports the tick spikes of the join window.
set -u
cd "$(dirname "$0")"
JAR=$1 LABEL=$2 BOTS=$3 RATE=${4:-50}
WINDOW=$(( BOTS / RATE + 20 ))
if [ -d run/world-snapshot ]; then
  rm -rf run/world run/world_nether run/world_the_end
  cp -r run/world-snapshot/. run/
fi
rm -f run/world/playerdata/*.dat run/world/playerdata/*.dat_old 2>/dev/null
powershell -NoProfile -Command "& '$(cygpath -w "$PWD/start-server.ps1")' -Jar $JAR" > /dev/null
SPID=$(cat run/server.pid | tr -cd '0-9')
alive() { tasklist //FI "PID eq $SPID" | grep -q java; }
for i in $(seq 1 180); do grep -q 'Done (' run/server-out.log 2>/dev/null && break; alive || break; sleep 1; done
if ! grep -q 'Done (' run/server-out.log; then echo "SERVER FAILED TO START:"; grep -m3 -E "ERROR|Exception" run/server-out.log; exit 1; fi
bots() { # count rate mode seconds prefix
  powershell -NoProfile -Command "\$p = Start-Process -FilePath java -ArgumentList 'PulseBots.java','127.0.0.1','25565','774','run/reports/generated/reports/packets.json','$1','$2','$3','$4','$5' -NoNewWindow -PassThru -RedirectStandardOutput run/bots-$5.log -RedirectStandardError run/bots-$5-err.log; Start-Sleep -Milliseconds 300; foreach (\$c in Get-CimInstance Win32_Process -Filter \"ParentProcessId=\$(\$p.Id)\") { (Get-Process -Id \$c.ProcessId).ProcessorAffinity = [IntPtr]0xFF00 }; \$p.ProcessorAffinity = [IntPtr]0xFF00; \$p.WaitForExit()"
}
# JIT warm-up wave (not measured).
python rcon.py "bench label $LABEL-jitwarm" > /dev/null
bots 20 10 crowd 40 warm
sleep 5
python rcon.py "bench label $LABEL" > /dev/null
"/c/Program Files/Java/jdk-25.0.2/bin/jcmd" $SPID JFR.start name=j settings=profile duration=${WINDOW}s filename="$(cygpath -w "$PWD/run/prof/$LABEL.jfr")" > /dev/null
bots $BOTS $RATE idle $(( WINDOW + 5 )) join &
BOTPID=$!
sleep $WINDOW
python rcon.py "bench label $LABEL-after" > /dev/null
wait $BOTPID
python rcon.py stop > /dev/null
for i in $(seq 1 90); do alive || break; sleep 1; done
tail -1 run/bots-join.log
echo "join window samples (avg_ms,p50,p95,p99,max,tps):"
grep "\[bench\]" run/server-out.log | grep ",$LABEL," | awk -F, '{printf "  %s ms avg | p50 %s p95 %s p99 %s max %s | tps %s | players %s\n", $7,$8,$9,$10,$11,$12,$3}' | tee -a results.txt
