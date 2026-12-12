#!/usr/bin/env bash
if [ "$1" = "--snapshot" ]; then
  cd "$(dirname "$0")" && rm -rf run/world-snapshot && mkdir -p run/world-snapshot && cp -r run/world run/world_nether run/world_the_end run/world-snapshot/ && rm -f run/world-snapshot/world/session.lock && echo "snapshot saved"; exit 0
fi
# Usage: run-bench.sh <jar> <label> <bots> <mode> [measureSeconds=90] [joinPerSec=50] [setupCommand]
# Always records a JFR profile of the measured window to run/prof/<label>.jfr; MSPT is sampled every 30s.
# Starts the server pinned to CPUs 0-7, runs bots pinned to CPUs 8-15, records PulseBench samples, stops the server.
set -u
cd "$(dirname "$0")"
JAR=$1 LABEL=$2 BOTS=$3 MODE=$4 MEASURE=${5:-90} RATE=${6:-50} SETUP=${7:-}
JOIN_TIMEOUT=$(( BOTS / RATE + 100 ))
SETTLE=10
[ "$MODE" = spread ] && SETTLE=30  # bots walk up to 150 blocks to their homes first
SECS=$(( SETTLE + MEASURE + 25 ))  # counted after all bots join
# Every run starts from the same world snapshot (terrain already generated along the bot paths, no saved
# player positions), so runs are comparable. Create it once with: ./run-bench.sh --snapshot
if [ -d run/world-snapshot ]; then
  rm -rf run/world run/world_nether run/world_the_end
  cp -r run/world-snapshot/. run/
else
  echo "WARNING: no run/world-snapshot; results depend on world state"
fi
rm -f run/world/playerdata/*.dat run/world/playerdata/*.dat_old 2>/dev/null
powershell -NoProfile -Command "& '$(cygpath -w "$PWD/start-server.ps1")' -Jar $JAR" > /dev/null
SPID=$(cat run/server.pid | tr -cd '0-9')
alive() { tasklist //FI "PID eq $SPID" | grep -q java; }
for i in $(seq 1 180); do grep -q 'Done (' run/server-out.log 2>/dev/null && break; alive || break; sleep 1; done
if ! grep -q 'Done (' run/server-out.log; then echo "SERVER FAILED TO START:"; grep -m3 -E "ERROR|Exception" run/server-out.log; exit 1; fi
sleep 3
# SETUP: one or more commands separated by ";"
if [ -n "$SETUP" ]; then while IFS= read -r c; do python rcon.py "$c"; done <<< "${SETUP//;/$'\n'}"; sleep 10; fi
python rcon.py "bench label $LABEL-warmup" > /dev/null
# Bots pinned to logical CPUs 8-15 (Zen5c cores) so they don't steal from the server.
: > run/bots-out.log
: > run/bots-err.log
powershell -NoProfile -Command "\$p = Start-Process -FilePath java -ArgumentList '-Dverify=${VERIFY:-false}','PulseBots.java','127.0.0.1','25565','774','run/reports/generated/reports/packets.json','$BOTS','$RATE','$MODE','$SECS','bot','$JOIN_TIMEOUT' -NoNewWindow -PassThru -RedirectStandardOutput run/bots-out.log -RedirectStandardError run/bots-err.log; Start-Sleep -Milliseconds 300; foreach (\$c in Get-CimInstance Win32_Process -Filter \"ParentProcessId=\$(\$p.Id)\") { (Get-Process -Id \$c.ProcessId).ProcessorAffinity = [IntPtr]0xFF00 }; \$p.ProcessorAffinity = [IntPtr]0xFF00; \$p.WaitForExit()" &
BOTPID=$!
# Measure only after every bot has spawned and the workload has settled.
JOIN_DEADLINE=$(( SECONDS + JOIN_TIMEOUT + 30 ))
while ! grep -q "^\[bots\] online=$BOTS " run/bots-out.log; do
  if ! kill -0 "$BOTPID" 2>/dev/null || [ "$SECONDS" -ge "$JOIN_DEADLINE" ]; then
    echo "BENCHMARK INVALID: failed to reach $BOTS online bots"
    tail -n 4 run/bots-out.log run/bots-err.log
    wait "$BOTPID"
    python rcon.py stop > /dev/null
    for i in $(seq 1 90); do alive || break; sleep 1; done
    exit 1
  fi
  sleep 1
done
sleep "$SETTLE"
python rcon.py "bench label $LABEL" > /dev/null
"/c/Program Files/Java/jdk-25.0.2/bin/jcmd" $(cat run/server.pid | tr -cd '0-9') JFR.start name=b settings=profile duration=${JFR_SECS:-$MEASURE}s filename="$(cygpath -w "$PWD/run/prof/$LABEL.jfr")" > /dev/null
sleep $MEASURE
python rcon.py "bench label $LABEL-cooldown" > /dev/null  # closes the last 30s sample while bots are still online
wait $BOTPID
python rcon.py stop > /dev/null
for i in $(seq 1 90); do alive || break; sleep 1; done  # wait for save + exit so the next run can lock the world
tail -2 run/bots-out.log
grep '\[verify\]' run/bots-out.log
if ! grep "\[bench\]" run/server-out.log | grep ",$LABEL," | awk -F, -v bots="$BOTS" '
  $3 != bots { invalid = 1 }
  END { exit (NR == 0 || invalid) }
'; then
  echo "BENCHMARK INVALID: measured player count differs from $BOTS or no samples were recorded"
  exit 1
fi
# Tick-weighted summary over the measured window.
echo "30s samples (avg_ms,p50,p95,p99,max,tps):"
grep "\[bench\]" run/server-out.log | grep ",$LABEL," | awk -F, '{printf "  %s ms avg | p50 %s p95 %s p99 %s max %s | tps %s | players %s entities %s chunks %s\n", $7,$8,$9,$10,$11,$12,$3,$4,$5}'
grep "\[bench\]" run/server-out.log | grep ",$LABEL," | awk -F, '{t+=$6; s+=$6*$7; if($9>p95)p95=$9; if($10>p99)p99=$10; pl=$3; en=$4; ch=$5} END {printf "%s players=%d entities=%d chunks=%d ticks=%d avg_mspt=%.2f worst_p95=%.2f worst_p99=%.2f\n", "'$LABEL'", pl, en, ch, t, s/t, p95, p99}' | tee -a results.txt
