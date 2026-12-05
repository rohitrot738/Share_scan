#!/usr/bin/env bash
# Temporary: the main thread's stalls while a scan runs with the app open, main's debug build against this branch's:
# frames skipped, slow frames and blocking GCs from Android's log, and the app's memory. Removed before merging.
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
mem() { adb shell dumpsys meminfo "$PKG" | grep -E "Java Heap:|Native Heap:|TOTAL PSS:" | tr -s ' ' | head -3 | sed "s/^/  mem $1: /" >> "$LOG"; }
cat > /tmp/stalls.py <<'EOS'
import re, sys
pid, label = sys.argv[1], sys.argv[2]
skips, daveys, gcs = [], [], 0
for line in open('/tmp/lc.txt', encoding='utf-8', errors='replace'):
    f = line.split()
    if len(f) < 6 or f[2] != pid:
        continue
    m = re.search(r'Skipped (\d+) frames', line)
    if m and f[3] == pid:
        skips.append(int(m.group(1)))
    m = re.search(r'Davey! duration=(\d+)ms', line)
    if m:
        daveys.append(int(m.group(1)))
    if 'Waiting for a blocking GC' in line:
        gcs += 1
print(f"  STALLS {label}: skipped-frame events {len(skips)}, frames skipped {sum(skips)}, worst {max(skips, default=0)}; "
      f"slow frames (Davey) {len(daveys)}, worst {max(daveys, default=0)} ms; blocking GCs {gcs}")
EOS
# The main thread's stalls since the log was last cleared.
stalls() { adb logcat -d > /tmp/lc.txt; python3 /tmp/stalls.py "$1" "$2" >> "$LOG"; adb logcat -c; }
wait_scan() {
  for i in $(seq 1 120); do
    sleep 5
    unstall
    center text "दोबारा स्कैन करें" > /dev/null && { echo "  scan done after ~$((i * 5))s" >> "$LOG"; return; }
  done
  echo "  scan did not finish" >> "$LOG"
}

phase() {
  local label=$1 apk=$2
  echo "=== $label" | tee -a "$LOG"
  adb uninstall "$PKG" > /dev/null 2>&1
  adb install -r "$apk" | tail -1 >> "$LOG"
  adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
  adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 15
  unstall
  local pid; pid=$(adb shell pidof "$PKG" | tr -d '\r')
  adb logcat -c
  local xy; xy=$(center id startButton) && adb shell input tap $xy
  wait_scan
  stalls "$pid" "$label: first scan"
  mem "$label after the first scan"
  # A second scan with a kept scan on screen (as a live scan has), the app left for the home screen and back midway.
  xy=$(center text "दोबारा स्कैन करें") && adb shell input tap $xy
  sleep 20
  adb shell input keyevent KEYCODE_HOME; sleep 3
  adb shell am start -n "$PKG/.MainActivity" > /dev/null
  wait_scan
  stalls "$pid" "$label: second scan"
  mem "$label after the second scan"
  adb logcat -b crash -d | grep -v "^--------- beginning" | head -10 | sed 's/^/  crash: /' >> "$LOG"
  adb logcat -b crash -c
}

sleep 30
unstall
phase "before (main)" before.apk
phase "after (this branch)" after.apk
echo "done" | tee -a "$LOG"
