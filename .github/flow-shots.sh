#!/usr/bin/env bash
# Temporary: the branch's debug build on an emulator, for the guide's picture of a share's Order Flow tab and a check
# of its candle lengths and sideways scroll. Removed before merging.
set -uo pipefail
PKG=com.rohit.share_scan
OUT=flow-shots
mkdir -p "$OUT"
LOG="$OUT/log.txt"
: > "$LOG"
adb root > /dev/null 2>&1; sleep 3
adb shell svc power stayon true

dump() {
  adb shell rm -f /sdcard/ui.xml
  : > /tmp/ui.xml
  for attempt in 1 2 3; do
    if adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; then adb exec-out cat /sdcard/ui.xml > /tmp/ui.xml; return 0; fi
    sleep 2
  done
}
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
    if (mode == 'id' and rid and rid.group(1).endswith(':id/' + want)) or (mode == 'text' and text == want) or (mode == 'has' and want in text):
        x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node).groups())
        if y2 > y1:
            print((x1 + x2) // 2, (y1 + y2) // 2)
            sys.exit(0)
sys.exit(1)
PY
}
unstall() {
  for k in 1 2 3; do
    dump
    grep -q "t responding" /tmp/ui.xml || return 0
    grep -q "Share Scan isn" /tmp/ui.xml && echo "FINDING: Share Scan isn't responding" | tee -a "$LOG"
    local xy; xy=$(center text "Close app") && adb shell input tap $xy
    sleep 3
  done
}
tap() { unstall; local xy; xy=$(center "$@") && adb shell input tap $xy && echo "tapped $2" >> "$LOG" || echo "could not find $2" | tee -a "$LOG"; }
texts() { unstall; dump; python3 - <<'PY'
import html, re
xml = open('/tmp/ui.xml', encoding='utf-8').read()
for m in re.finditer(r' text="([^"]*)"', xml):
    t = html.unescape(m.group(1)).strip()
    if t:
        print("  | " + t.replace("\n", " ")[:150])
PY
}
shot() { sleep 2; unstall; adb exec-out screencap -p > "$OUT/$1.png"; echo "shot $1" >> "$LOG"; }
step() { echo "=== $1" | tee -a "$LOG"; }
crashes() { local c; c=$(adb logcat -b crash -d 2>&1 | grep -v '^--------- beginning'); [ -n "$c" ] && { echo "CRASH:" >> "$LOG"; echo "$c" | head -40 >> "$LOG"; }; adb logcat -b crash -c; }

adb install -r app-debug.apk | tee -a "$LOG"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
sleep 30
unstall
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 15

step "a scan"
tap id startButton
for i in $(seq 1 90); do
  sleep 10
  unstall
  if center text "दोबारा स्कैन करें" > /dev/null; then echo "scan done after ~$((i * 10))s" >> "$LOG"; break; fi
done
crashes

step "a share's detail, its Order Flow tab"
for k in 1 2 3; do adb shell input swipe 540 600 540 2000 250; sleep 1; done
adb shell input swipe 540 1900 540 1100 400; sleep 2
tap id symbol
sleep 6
texts | head -6 >> "$LOG"
tap text "Order Flow"
sleep 15
texts | head -30 >> "$LOG"
shot 01-tab
crashes

step "the chart in view"
adb shell input swipe 540 1700 540 1150 500; sleep 2
shot 02-chart
adb shell input swipe 540 1700 540 900 500; sleep 2
shot 03-notes
texts | head -40 >> "$LOG"
crashes

step "15 minutes, then 1 minute (the tab tapped again goes back to its top)"
tap text "Order Flow"; sleep 2
tap text "15 मिनट"; sleep 3
texts | grep -E "की candle" >> "$LOG"
adb shell input swipe 540 1700 540 1150 500; sleep 2
shot 04-fifteen
crashes
tap text "Order Flow"; sleep 2
tap text "1 मिनट"; sleep 3
texts | grep -E "की candle" >> "$LOG"
adb shell input swipe 540 1700 540 1150 500; sleep 2
shot 05-one
crashes

step "older candles: the chart dragged right"
adb shell input swipe 300 1500 1000 1500 400; sleep 1
adb shell input swipe 300 1500 1000 1500 400; sleep 2
shot 06-older
crashes
echo "done" | tee -a "$LOG"
