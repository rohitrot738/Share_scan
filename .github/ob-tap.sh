#!/usr/bin/env bash
# Temporary: बाज़ार's line and bar tap on an emulator (a lit sector's line, a bar, a drag, animations off), with
# screenshots and a recording of the flash. Removed before merging.
set -uo pipefail
PKG=com.rohit.share_scan
OUT=ob-tap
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
# The chart sheet is open when its rank chip is on screen (the last dump); prints "SYMBOL · chip".
# The open sheet's "SYMBOL · chip · plan to y=N" (N: the Entry value's bottom edge; on screen when under 1080).
sheet() { dump; grep -q ':id/rank"' /tmp/ui.xml && echo "$(textof symbol) · $(textof rank) · plan to y=$(boundsof entryValue | awk '{print $4}')"; }
close_sheet() { adb shell input keyevent KEYCODE_BACK; sleep 2; }
# Taps down the lines view at x (percent of its width) until a sheet opens; prints "x y SYMBOL · chip" of the first hit.
sweep() {
  dump; read -r x1 y1 x2 y2 <<< "$(boundsof lines)"
  local x=$(( x1 + (x2 - x1) * $1 / 100 )) y got
  for y in $(seq $(( y1 + 20 )) 30 $(( y2 - 40 ))); do
    adb shell input tap $x $y; sleep 1.2
    got=$(sheet) && { echo "$x $y $got"; return 0; }
  done
  return 1
}
sleep 30
for k in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $k 1; done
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

echo "--- बाज़ार, opened twice so the lines Yahoo left out are read again" >> "$LOG"
adb shell am start -n "$PKG/.MarketActivity" > /dev/null
for i in $(seq 1 40); do sleep 3; dump; d=$(descof lines); case "$d" in *[1-9]*) break;; esac; done
sleep 130
adb shell input keyevent KEYCODE_BACK; sleep 3
adb shell am start -n "$PKG/.MarketActivity" > /dev/null; sleep 25
dump
echo "  lines: $(descof lines)" >> "$LOG"
shot market

echo "--- a lit sector, then a tap on one of its lines" >> "$LOG"
read -r sx1 sy1 sx2 sy2 <<< "$(boundsof sectors)"
adb shell input tap $(( (sx1 + sx2) / 2 )) $(( sy1 + 40 )); sleep 2
dump; echo "  lit: $(cards | sed -n 2p)" >> "$LOG"
shot market-lit
if hit=$(sweep 70); then
  read -r hx hy rest <<< "$hit"
  echo "  line tap at $hx,$hy opened: $rest" >> "$LOG"
  sleep 4; shot chart-from-line
  close_sheet
  # The same tap again, recorded, for the flash.
  adb shell screenrecord --time-limit 6 /sdcard/line-tap.mp4 &
  sleep 1.5; adb shell input tap $hx $hy; sleep 5
  adb pull /sdcard/line-tap.mp4 "$OUT/line-tap.mp4" > /dev/null 2>&1
  echo "  again: $(sheet)" >> "$LOG"
  shot chart-again
  close_sheet
else
  echo "  FINDING: no tap down the lines opened a sheet" | tee -a "$LOG"
fi

echo "--- a drag across the lines opens nothing" >> "$LOG"
dump; read -r x1 y1 x2 y2 <<< "$(boundsof lines)"
adb shell input swipe $(( x1 + 120 )) $(( (y1 + y2) / 2 )) $(( x1 + 520 )) $(( (y1 + y2) / 2 + 30 )) 400; sleep 2
if got=$(sheet); then echo "  FINDING: the drag opened $got" | tee -a "$LOG"; close_sheet; else echo "  the drag opened nothing" >> "$LOG"; fi

echo "--- the sector cleared, then a tap on the top bar" >> "$LOG"
adb shell input tap $(( (sx1 + sx2) / 2 )) $(( sy1 + 40 )); sleep 2
dump; read -r x1 y1 x2 y2 <<< "$(boundsof lines)"
adb shell screenrecord --time-limit 6 /sdcard/bar-tap.mp4 &
sleep 1.5; adb shell input tap $(( x2 - (x2 - x1) * 10 / 100 )) $(( y1 + 30 )); sleep 5
adb pull /sdcard/bar-tap.mp4 "$OUT/bar-tap.mp4" > /dev/null 2>&1
if got=$(sheet); then echo "  bar tap opened: $got" >> "$LOG"; shot chart-from-bar; close_sheet; else echo "  FINDING: the bar tap opened nothing" | tee -a "$LOG"; fi
note; frames

echo "--- animations off: a lit sector's line still opens" >> "$LOG"
for k in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $k 0; done
adb shell input tap $(( (sx1 + sx2) / 2 )) $(( sy1 + 40 )); sleep 2
if hit=$(sweep 55); then echo "  opened: $hit" >> "$LOG"; close_sheet; else echo "  FINDING: nothing opened with animations off" | tee -a "$LOG"; fi
note; frames
echo "done" | tee -a "$LOG"
