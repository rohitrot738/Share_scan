#!/usr/bin/env bash
# Temporary: the बाज़ार screen on an emulator for the user's look and the guide's pictures (landscape screenshots and a
# recording with the system's animations on, a sector lit, the boards with the strip, the switch both ways, the data
# the screen uses). Removed before merging.
set -uo pipefail
PKG=com.rohit.share_scan
OUT=ob-market
rm -rf "$OUT"
mkdir -p "$OUT"
LOG="$OUT/log.txt"
: > "$LOG"
adb root > /dev/null 2>&1; sleep 3
adb shell svc power stayon true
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
        if y2 > y1 and x2 > x1:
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
# The bounds of the first node with this id (the last dump): x1 y1 x2 y2.
boundsof() { python3 - "$1" <<'PY'
import re, sys
xml = open('/tmp/ui.xml', encoding='utf-8').read()
for n in re.finditer(r'<node [^>]*>', xml):
    node = n.group(0)
    if re.search(r'resource-id="[^"]*:id/' + sys.argv[1] + '"', node):
        print(*re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node).groups())
        break
PY
}
# The content description of the first node with this id (the last dump).
descof() { python3 - "$1" <<'PY'
import html, re, sys
xml = open('/tmp/ui.xml', encoding='utf-8').read()
for n in re.finditer(r'<node [^>]*>', xml):
    node = n.group(0)
    if re.search(r'resource-id="[^"]*:id/' + sys.argv[1] + '"', node):
        d = re.search(r'content-desc="([^"]*)"', node)
        print(html.unescape(d.group(1)) if d else '')
        break
PY
}
# Every sector card's description, top first (the last dump).
cards() { python3 - <<'PY'
import html, re
xml = open('/tmp/ui.xml', encoding='utf-8').read()
for n in re.finditer(r'<node [^>]*>', xml):
    d = re.search(r'content-desc="([^"]*%[^"]*)"', n.group(0))
    if d and 'class="android.view.View"' in n.group(0):
        print('    ' + html.unescape(d.group(1)))
PY
}
# The resumed activity's short name, e.g. MarketActivity.
top() { adb shell dumpsys activity activities | grep -m1 -E 'topResumedActivity|mResumedActivity' | grep -oE '\.[A-Za-z]+Activity' | tr -d '.'; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "  screenshot $1" >> "$LOG"; }
sleep 30
adb shell settings put global auto_time 0
adb shell settings put global auto_time_zone 0
for k in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $k 1; done
echo "=== Fri 4 Dec 2026 11:00 IST (the market open by the clock; Yahoo answers with that day's session)" | tee -a "$LOG"
adb shell date -u 120405302026.00 > /dev/null
adb install -r app.apk | tail -1 >> "$LOG"
APPUID=$(adb shell dumpsys package "$PKG" | grep -m1 -oE 'userId=[0-9]+' | cut -d= -f2)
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
shot main
frames

echo "--- बाज़ार from the main screen's chip" >> "$LOG"
before=$(appbytes); dev_before=$(devbytes)
adb shell screenrecord --time-limit 40 /sdcard/market-open.mp4 &
sleep 1
# The fourth chip can sit past the right edge of the chip row (a node with no width): slide the row left first.
for k in 1 2 3; do
  center id modeMarket > /dev/null && break
  read -r x1 y1 x2 y2 <<< "$(boundsof modeScroll)"
  [ -n "${x1:-}" ] || break
  adb shell input swipe $(( x2 - 60 )) $(( (y1 + y2) / 2 )) $(( x1 + 60 )) $(( (y1 + y2) / 2 )) 500; sleep 2
  echo "  slid the chip row left" >> "$LOG"
done
shot main-chips
tap id modeMarket
sleep 4
if [ "$(top)" != MarketActivity ]; then
  echo "  FINDING: the chip did not open बाज़ार (on $(top)); opening it directly" | tee -a "$LOG"
  adb shell am start -n "$PKG/.MarketActivity" > /dev/null
fi
for i in $(seq 1 40); do sleep 3; dump; d=$(descof lines); case "$d" in *[1-9]*) break;; esac; done
sleep 38
adb pull /sdcard/market-open.mp4 "$OUT/market-open.mp4" > /dev/null 2>&1
dump
echo "  header: $(textof flow)" >> "$LOG"
echo "  status: $(textof status)" >> "$LOG"
echo "  strip: $(descof strip)" >> "$LOG"
echo "  lines: $(descof lines)" >> "$LOG"
echo "  breadth: $(descof breadth)" >> "$LOG"
echo "  cards:" >> "$LOG"; cards >> "$LOG"
after=$(appbytes); dev_after=$(devbytes)
echo "  bytes on opening (lines + one round): app $(( after - before )), device $(( dev_after - dev_before ))" >> "$LOG"
shot market
adb shell screenrecord --time-limit 20 /sdcard/market.mp4; adb pull /sdcard/market.mp4 "$OUT/market.mp4" > /dev/null 2>&1
note; frames

echo "--- a minute's round on बाज़ार" >> "$LOG"
before=$(appbytes)
sleep 75
after=$(appbytes)
dump
echo "  header after a round: $(textof flow) · as of $(textof asOf)" >> "$LOG"
echo "  bytes for one minute's round: app $(( after - before ))" >> "$LOG"
shot market-round

echo "--- the first sector card lit, then cleared" >> "$LOG"
dump
read -r x1 y1 x2 y2 <<< "$(boundsof sectors)"
if [ -n "${x1:-}" ]; then
  adb shell input tap $(( (x1 + x2) / 2 )) $(( y1 + 40 )); sleep 2
  shot market-lit
  adb shell input tap $(( (x1 + x2) / 2 )) $(( y1 + 40 )); sleep 2
  echo "  tapped the first card twice" >> "$LOG"
else
  echo "  could not find the sector cards" | tee -a "$LOG"
fi

echo "--- the switch to the boards" >> "$LOG"
tap text "Bullish/Bearish"
sleep 3
[ "$(top)" = OrderBlockActivity ] || echo "  FINDING: the switch did not open the boards ($(top))" | tee -a "$LOG"
for i in $(seq 1 30); do sleep 3; dump; grep -q ':id/symbol"' /tmp/ui.xml && break; done
sleep 4
dump
echo "  strip on the boards: $(descof stripCard)" >> "$LOG"
echo "  footer: $(textof footer)" >> "$LOG"
shot board-strip
adb shell screenrecord --time-limit 12 /sdcard/board.mp4; adb pull /sdcard/board.mp4 "$OUT/board.mp4" > /dev/null 2>&1

echo "--- back with the switch (the boards were opened from बाज़ार, so it goes back)" >> "$LOG"
tap text "बाज़ार"
sleep 6
dump
if [ "$(top)" = MarketActivity ]; then echo "  back on बाज़ार" >> "$LOG"; else echo "  FINDING: not on बाज़ार after the switch ($(top))" | tee -a "$LOG"; fi
adb shell input keyevent KEYCODE_BACK; sleep 4
if [ "$(top)" = MainActivity ]; then echo "  back on the main screen" >> "$LOG"; else echo "  FINDING: back did not reach the main screen ($(top))" | tee -a "$LOG"; fi

echo "--- the boards from the main screen, then the strip opens बाज़ार" >> "$LOG"
tap text "Order Block"
for i in $(seq 1 30); do sleep 3; dump; grep -q ':id/symbol"' /tmp/ui.xml && break; done
sleep 3
tap id stripCard
sleep 8
if [ "$(top)" = MarketActivity ]; then echo "  the strip opened बाज़ार" >> "$LOG"; else echo "  FINDING: the strip did not open बाज़ार ($(top))" | tee -a "$LOG"; fi
tap text "Bullish/Bearish"
sleep 5
if [ "$(top)" = OrderBlockActivity ]; then echo "  the switch went back to the boards" >> "$LOG"; else echo "  FINDING: the switch did not go back to the boards ($(top))" | tee -a "$LOG"; fi
adb shell input keyevent KEYCODE_BACK; sleep 3
if [ "$(top)" = MainActivity ]; then echo "  back from the boards reached the main screen (no stacked बाज़ार)" >> "$LOG"; else echo "  FINDING: back from the boards went to $(top)" | tee -a "$LOG"; fi
note; frames
adb shell am force-stop "$PKG"

echo "--- animations off: end states, nothing ticking" >> "$LOG"
for k in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $k 0; done
adb shell am start -W -n "$PKG/.MarketActivity" > /dev/null 2>&1 || adb shell am start -n "$PKG/.MainActivity" > /dev/null
sleep 25
shot market-still
note; frames
echo "done" | tee -a "$LOG"
