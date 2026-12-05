#!/usr/bin/env bash
# Temporary: what the main thread is busy with while a scan runs with the app open (a stack every 3 s from SIGQUIT
# dumps), with the app's memory and the frames it skipped; the branch's debug build. Removed before merging.
set -uo pipefail
PKG=com.rohit.share_scan
OUT=anr-probe
mkdir -p "$OUT"
LOG="$OUT/log.txt"
: > "$LOG"
adb root > /dev/null 2>&1; sleep 3
adb shell svc power stayon true

dump() { adb shell rm -f /sdcard/ui.xml; : > /tmp/ui.xml; adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1 && adb exec-out cat /sdcard/ui.xml > /tmp/ui.xml; }
center() {
  dump
  python3 - "$1" "$2" <<'PY'
import html, re, sys
mode, want = sys.argv[1], sys.argv[2]
xml = open('/tmp/ui.xml', encoding='utf-8').read()
for n in re.finditer(r'<node [^>]*>', xml):
    node = n.group(0)
    rid = re.search(r'resource-id="([^"]*)"', node)
    t = re.search(r' text="([^"]*)"', node)
    text = html.unescape(t.group(1)) if t else ''
    if (mode == 'id' and rid and rid.group(1).endswith(':id/' + want)) or (mode == 'text' and text == want):
        x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node).groups())
        print((x1 + x2) // 2, (y1 + y2) // 2); sys.exit(0)
sys.exit(1)
PY
}
unstall() {
  for k in 1 2 3; do
    dump
    grep -q "t responding" /tmp/ui.xml || return 0
    grep -q "Share Scan isn" /tmp/ui.xml && echo "FINDING: Share Scan isn't responding dialog" | tee -a "$LOG"
    local xy; xy=$(center text "Wait") && adb shell input tap $xy
    sleep 2
  done
}
mem() { adb shell dumpsys meminfo "$PKG" | grep -E "Java Heap:|Native Heap:|Graphics:|TOTAL PSS:|TOTAL:" | tr -s ' ' | head -5 | sed "s/^/  mem $1: /" >> "$LOG"; }
# The main thread's stack now: a SIGQUIT dump, its "main" block, the top frames.
sample() {
  local pid=$1
  adb shell "rm -f /data/anr/trace_*" > /dev/null 2>&1
  adb shell kill -3 "$pid"
  sleep 1.2
  local f; f=$(adb shell "ls -t /data/anr/ 2>/dev/null | head -1" | tr -d '\r')
  [ -z "$f" ] && { echo "  sample $2: no dump" >> "$LOG"; return; }
  adb shell cat "/data/anr/$f" > /tmp/trace.txt
  python3 - "$2" >> "$LOG" <<'PY'
import re, sys
t = open('/tmp/trace.txt', encoding='utf-8', errors='replace').read()
blocks = re.split(r'\n\s*\n', t)
main = next((b for b in blocks if b.lstrip().startswith('"main"')), None)
if not main:
    print(f"  sample {sys.argv[1]}: no main thread"); sys.exit()
lines = [l.strip() for l in main.splitlines()]
head = lines[0][:90]
frames = [l for l in lines if l.startswith('at ') or l.startswith('native:')][:14]
app = [l for l in frames if 'rohit' in l][:4]
print(f"  sample {sys.argv[1]}: {head}")
for l in (app or frames[:5]):
    print(f"      {l[:160]}")
PY
}

adb install -r app-debug.apk | tee -a "$LOG"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
sleep 30
unstall
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 15
pid=$(adb shell pidof "$PKG" | tr -d '\r'); echo "pid $pid" >> "$LOG"
mem before
adb logcat -c

echo "=== first scan, app open: a main-thread stack every 3 s" | tee -a "$LOG"
xy=$(center id startButton) && adb shell input tap $xy
for i in $(seq 1 40); do
  sample "$pid" "$i"
  [ $((i % 5)) -eq 0 ] && mem "scan-$i"
  sleep 1.5
  center text "दोबारा स्कैन करें" > /dev/null && { echo "scan done at sample $i" >> "$LOG"; break; }
done
mem after-first
adb logcat -d | grep -E "Choreographer.*Skipped|Davey!|blocking GC|ANR in|Input dispatching" | tail -30 | sed 's/^/  log: /' >> "$LOG"
adb logcat -c

echo "=== second scan (a scan kept, as after a live scan), app open, then away and back" | tee -a "$LOG"
xy=$(center text "दोबारा स्कैन करें") && adb shell input tap $xy
for i in $(seq 1 20); do sample "$pid" "r$i"; sleep 1.5; done
adb shell input keyevent KEYCODE_HOME; sleep 3
adb shell am start -n "$PKG/.MainActivity" > /dev/null; sleep 3
for i in $(seq 21 40); do
  sample "$pid" "r$i"
  sleep 1.5
  center text "दोबारा स्कैन करें" > /dev/null && { echo "second scan done at sample $i" >> "$LOG"; break; }
done
mem after-second
adb logcat -d | grep -E "Choreographer.*Skipped|Davey!|blocking GC|ANR in|Input dispatching" | tail -30 | sed 's/^/  log: /' >> "$LOG"
adb logcat -b crash -d | head -20 | sed 's/^/  crash: /' >> "$LOG"
echo "done" | tee -a "$LOG"
