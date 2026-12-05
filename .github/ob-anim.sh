#!/usr/bin/env bash
# Temporary: the Order Block screen's animations on video, with the system's animations ON (the emulator runner turns
# them off by default, which froze the earlier recordings). Removed before merging.
set -uo pipefail
PKG=com.rohit.share_scan
OUT=ob-anim
rm -rf "$OUT"
mkdir -p "$OUT"
LOG="$OUT/log.txt"
: > "$LOG"
adb root > /dev/null 2>&1; sleep 3
adb shell svc power stayon true
# Another app's "isn't responding" box (the launcher, slow under a scan on swiftshader) covered the app for the whole
# first run; system error boxes are hidden, and the app's own ANRs are read from the events log at the end.
adb shell settings put global hide_error_dialogs 1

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
# The text of the first node with this id (the last dump).
textof() { python3 - "$1" <<'PY'
import html, re, sys
xml = open('/tmp/ui.xml', encoding='utf-8').read()
for n in re.finditer(r'<node [^>]*>', xml):
    node = n.group(0)
    if re.search(r'resource-id="[^"]*:id/' + sys.argv[1] + '"', node):
        t = re.search(r' text="([^"]*)"', node)
        print(html.unescape(t.group(1)) if t else '')
        break
PY
}
# Every row's symbol and change on the boards (the last dump), left board first.
rows() { python3 - <<'PY'
import html, re
xml = open('/tmp/ui.xml', encoding='utf-8').read()
out, cur = [], []
for n in re.finditer(r'<node [^>]*>', xml):
    node = n.group(0)
    rid = re.search(r'resource-id="[^"]*:id/(\w+)"', node)
    t = re.search(r' text="([^"]*)"', node)
    text = html.unescape(t.group(1)) if t else ''
    if rid and rid.group(1) in ('rank', 'symbol', 'change', 'strength'):
        cur.append(text)
        if rid.group(1) == 'strength':
            out.append(' '.join(cur)); cur = []
print('\n'.join('    ' + r for r in out) or '    (none)')
PY
}
evidence() {
  local d="$OUT/anr-$(date +%s)"
  mkdir -p "$d"
  adb exec-out screencap -p > "$d/screen.png"
  adb shell cat "/data/data/$PKG/files/last_hang.txt" > "$d/last_hang.txt" 2>&1
  local f; f=$(adb shell 'ls -t /data/anr/ | head -1' | tr -d '\r')
  [ -n "$f" ] && adb shell "cat /data/anr/$f" | head -120 > "$d/trace-head.txt" 2>&1
  adb logcat -d -t 300 > "$d/logcat.txt" 2>&1
  echo "  evidence in $d" >> "$LOG"
}
unstall() {
  for k in 1 2 3; do
    dump
    grep -q "t responding" /tmp/ui.xml || return 0
    if grep -q "Share Scan isn" /tmp/ui.xml; then
      echo "FINDING: Share Scan isn't responding" | tee -a "$LOG"
      evidence
    else
      echo "  another app isn't responding" >> "$LOG"
    fi
    local xy; xy=$(center text "Close app") && adb shell input tap $xy || { xy=$(center text "Wait") && adb shell input tap $xy; }
    sleep 3
  done
}
tap() { unstall; local xy; xy=$(center "$@") && adb shell input tap $xy && echo "  tapped $2" >> "$LOG" || echo "  could not find $2" | tee -a "$LOG"; }
note() {
  local n; n=$(adb shell cat "/data/data/$PKG/files/last_hang.txt" 2>/dev/null | tr -d '\r')
  if [ -n "$n" ]; then
    echo "  HANG NOTE:" >> "$LOG"; echo "$n" | sed -n '2,9p' | sed 's/^/    /' >> "$LOG"
  else
    echo "  hang note: none" >> "$LOG"
  fi
  adb shell rm -f "/data/data/$PKG/files/last_hang.txt"
}
frames() {
  local m; m=$(adb logcat -d | grep -oE 'Skipped [0-9]+ frames' | grep -oE '[0-9]+' | sort -n | tail -1)
  echo "  most frames skipped at once: ${m:-0}" >> "$LOG"
  adb logcat -c
}
# Bytes the app's uid has moved (netstats), and the device's total over every interface but lo.
appbytes() {
  # Netstats records per-app use on a 30-minute poll; force one so the totals are current.
  adb shell dumpsys netstats --poll > /dev/null 2>&1
  adb shell dumpsys netstats detail > /tmp/netstats.txt 2>/dev/null
  python3 - "$APPUID" <<'PY'
import re, sys
uid = sys.argv[1]
total, inside = 0, False
for line in open('/tmp/netstats.txt', encoding='utf-8', errors='replace'):
    if 'ident=' in line or line.strip().startswith('uid='):
        inside = re.search(r'\buid=' + uid + r'\b', line) is not None
    if inside:
        for key in ('rb', 'tb'):
            for v in re.findall(r'\b' + key + r'=(\d+)', line):
                total += int(v)
print(total)
PY
}
devbytes() { adb shell cat /proc/net/dev | awk -F'[: ]+' 'NR>2 && $2!="lo" {s+=$3+$11} END {print s+0}'; }
sleep 30
adb shell settings put global auto_time 0
adb shell settings put global auto_time_zone 0
for k in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $k 1; done
echo "  animator_duration_scale: $(adb shell settings get global animator_duration_scale | tr -d '\r')" | tee -a "$LOG"
echo "=== Fri 4 Dec 2026 11:00 IST" | tee -a "$LOG"
adb shell date -u 120405302026.00 > /dev/null
adb install -r app.apk | tail -1 >> "$LOG"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
adb shell cmd locale set-app-locales "$PKG" --locales hi-Latn
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 15
unstall
center id startButton > /dev/null && tap id startButton
scan_start=$(date +%s)
while [ $(( $(date +%s) - scan_start )) -lt 2700 ]; do
  sleep 15; unstall
  { center text "दोबारा स्कैन करें" > /dev/null || center text "Scan again" > /dev/null; } && { echo "  scan done after ~$(( $(date +%s) - scan_start ))s" >> "$LOG"; break; }
done
sleep 10

echo "--- the boards, opened and then live" >> "$LOG"
tap text "Order Block"
for i in $(seq 1 30); do sleep 3; dump; grep -q ':id/symbol"' /tmp/ui.xml && break; done
echo "  footer: $(textof footer)" >> "$LOG"
sleep 4
adb shell screenrecord --time-limit 15 /sdcard/board.mp4; adb pull /sdcard/board.mp4 "$OUT/board.mp4" > /dev/null 2>&1

echo "--- the first Bullish row's chart" >> "$LOG"
xy=$(center id symbol)
adb shell screenrecord --time-limit 20 /sdcard/chart.mp4 &
sleep 1
adb shell input tap $xy && echo "  tapped the first row" >> "$LOG"
sleep 22
adb pull /sdcard/chart.mp4 "$OUT/chart.mp4" > /dev/null 2>&1
dump; echo "  header: $(textof symbol) $(textof price) $(textof rank)" >> "$LOG"
note; frames
echo "done" | tee -a "$LOG"
