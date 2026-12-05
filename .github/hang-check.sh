#!/usr/bin/env bash
# Temporary: (1) the app's memory after a scan and rounds of opening stocks' detail (Order Flow tab) and the Menu,
# each after a forced GC, to see whether it keeps growing; (2) the screen's thread held on purpose (a debug-only
# receiver, written by the workflow) until Android says "isn't responding", Close app, and the next start's report:
# does it carry the app's own look at the stuck thread? Removed before merging.
set -uo pipefail
PKG=com.rohit.share_scan
OUT=hang-check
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
# Waits out other apps' "isn't responding" boxes (the emulator's launcher); notes the app's own.
unstall() {
  for k in 1 2 3; do
    dump
    grep -q "t responding" /tmp/ui.xml || return 0
    grep -q "Share Scan isn" /tmp/ui.xml && echo "FINDING: Share Scan isn't responding dialog" | tee -a "$LOG"
    local xy; xy=$(center text "Wait") && adb shell input tap $xy
    sleep 2
  done
}
pid() { adb shell pidof "$PKG" | tr -d '\r'; }
# Memory after a forced GC (SIGUSR1 makes ART collect): what stays is what the app holds on to.
mem() {
  local p; p=$(pid)
  [ -n "$p" ] && adb shell kill -10 "$p"; sleep 4
  adb shell dumpsys meminfo "$PKG" > /tmp/mem.txt
  local java native gfx total
  java=$(grep -E "^\s+Java Heap:" /tmp/mem.txt | awk '{print $3}')
  native=$(grep -E "^\s+Native Heap:" /tmp/mem.txt | awk '{print $3}')
  gfx=$(grep -E "^\s+Graphics:" /tmp/mem.txt | awk '{print $2}')
  total=$(grep -E "TOTAL PSS:" /tmp/mem.txt | awk '{print $3}')
  echo "  mem $1: Java ${java:-?} KB · native ${native:-?} KB · graphics ${gfx:-?} KB · total PSS ${total:-?} KB" | tee -a "$LOG"
}
wait_scan() {
  for i in $(seq 1 120); do
    sleep 5
    unstall
    center text "दोबारा स्कैन करें" > /dev/null && { echo "  scan done after ~$((i * 5))s" >> "$LOG"; return; }
  done
  echo "  scan did not finish" >> "$LOG"
}
back() { adb shell input keyevent KEYCODE_BACK; sleep 2; }
# One round: three stocks' detail with their Order Flow tab, then the Menu.
round() {
  local xy
  for k in 1 2 3; do
    xy=$(center id symbol) || { echo "  no card to open" >> "$LOG"; break; }
    adb shell input tap $xy; sleep 4
    xy=$(center text "Order Flow") && { adb shell input tap $xy; sleep 8; }
    back; back
    adb shell input swipe 540 1700 540 1300 300; sleep 2
  done
  xy=$(center id menuButton) && { adb shell input tap $xy; sleep 3; back; }
  unstall
}

sleep 30
unstall
echo "=== memory" | tee -a "$LOG"
adb install -r app-debug.apk | tail -1 >> "$LOG"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 15
unstall
mem "at start"
xy=$(center id startButton) && adb shell input tap $xy
wait_scan
mem "after the scan"
for r in 1 2 3 4 5; do
  round
  mem "after round $r"
done
adb logcat -d | grep -E "Waiting for a blocking GC|Davey!|Skipped [0-9]+ frames" | grep -c . | sed 's/^/  stall lines in the log: /' >> "$LOG"

echo "=== hang" | tee -a "$LOG"
adb logcat -c
adb shell input swipe 540 600 540 1500 300; sleep 2
# Holds the screen's thread for 40 seconds, then taps: Android gives the tap about five seconds.
adb shell am broadcast -n "$PKG/.HangProbe" > /dev/null
sleep 1
adb shell input tap 540 1200
for i in $(seq 1 20); do
  sleep 2
  dump
  grep -q "Share Scan isn" /tmp/ui.xml && { echo "  Android: Share Scan isn't responding (after ~$((i * 2))s)" | tee -a "$LOG"; break; }
  [ $((i % 3)) -eq 0 ] && adb shell input tap 540 1200
done
sleep 8
adb exec-out screencap -p > "$OUT/anr-dialog.png"
echo "  --- the app's note while stuck (files/last_hang.txt):" >> "$LOG"
adb shell cat "/data/data/$PKG/files/last_hang.txt" >> "$LOG" 2>&1
echo >> "$LOG"
xy=$(center text "Close app") && adb shell input tap $xy
sleep 5
echo "  process after Close app: '$(pid)'" >> "$LOG"
adb shell dumpsys activity exit-info "$PKG" | grep -E "reason=|description=" | head -4 | sed 's/^/  exit-info: /' >> "$LOG"
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 12
adb exec-out screencap -p > "$OUT/report-window.png"
dump
python3 - >> "$LOG" <<'PY'
import html, re
xml = open('/tmp/ui.xml', encoding='utf-8').read()
texts = [html.unescape(t) for t in re.findall(r' text="([^"]*)"', xml) if t.strip()]
print("  --- the window on the next start:")
for t in texts[:12]:
    print("   | " + t.replace("\n", "\n   | "))
PY
adb exec-out run-as "$PKG" cat files/notifications.json > /tmp/inbox.json 2>/dev/null || adb shell cat "/data/data/$PKG/files/notifications.json" > /tmp/inbox.json
python3 - >> "$LOG" <<'PY'
import json
print("  --- the full report kept in सूचनाएँ:")
try:
    data = json.load(open('/tmp/inbox.json', encoding='utf-8'))
    entries = data if isinstance(data, list) else data.get('entries', [])
    crash = [e for e in entries if e.get('k') == 'CRASH']
    text = crash[0].get('x', '') if crash else ''
    print(text or '  (none)')
    print("  RESULT: " + ("the report carries the app's own look" if "The app's own look" in text else "the app's own look is MISSING"))
except Exception as error:
    print(f"  could not read the inbox: {error}")
PY
echo "done" | tee -a "$LOG"
