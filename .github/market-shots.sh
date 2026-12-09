#!/usr/bin/env bash
# Temporary: बाज़ार with every sector lit in turn on an emulator in market hours (a scan, बाज़ार, each sector card,
# its first and last name tags tapped, how long each took, frame timings).
# Removed before merging.
set -uo pipefail
PKG=com.rohit.share_scan
OUT=market-shots
rm -rf "$OUT"; mkdir -p "$OUT"
LOG="$OUT/log.txt"; : > "$LOG"
python3 -m pip install --quiet pillow > /dev/null 2>&1
adb root > /dev/null 2>&1; sleep 3
adb shell svc power stayon true
adb shell settings put global hide_error_dialogs 1
# As on a phone: animations on, so the lines' loops (shimmer, particles, pulse) redraw every frame.
for k in animator_duration_scale window_animation_scale transition_animation_scale; do adb shell settings put global $k 1; done
dump() {
  adb shell rm -f /sdcard/ui.xml; : > /tmp/ui.xml
  for attempt in 1 2 3; do
    if adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; then adb exec-out cat /sdcard/ui.xml > /tmp/ui.xml; return 0; fi
    sleep 2
  done
  echo "  (ui dump failed)" >> "$LOG"
}
# The app's windows on screen: the screen alone is 1, with a sheet over it 2 (a dialog takes its activity's title).
windows() { adb shell dumpsys window windows | grep -c "Window{[0-9a-f]* u0 $PKG/"; }
# The centre (or, with "bounds", the bounds) of the first node by id, exact text, text containing, or description prefix.
find_node() {
  dump
  python3 - "$1" "$2" "${3:-center}" <<'PY'
import html, re, sys
mode, want, what = sys.argv[1], sys.argv[2], sys.argv[3]
xml = open('/tmp/ui.xml', encoding='utf-8').read()
for n in re.finditer(r'<node [^>]*>', xml):
    node = n.group(0)
    rid = re.search(r'resource-id="([^"]*)"', node)
    t = re.search(r' text="([^"]*)"', node)
    d = re.search(r'content-desc="([^"]*)"', node)
    text = html.unescape(t.group(1)) if t else ''
    desc = html.unescape(d.group(1)) if d else ''
    if (mode == 'id' and rid and rid.group(1).endswith(':id/' + want)) or (mode == 'text' and text == want) \
            or (mode == 'has' and want in text) or (mode == 'desc' and desc.startswith(want)):
        x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node).groups())
        if y2 > y1 and x2 > x1:
            print(f'{x1} {y1} {x2} {y2}' if what == 'bounds' else f'{(x1 + x2) // 2} {(y1 + y2) // 2}'); sys.exit(0)
sys.exit(1)
PY
}
center() { find_node "$1" "$2"; }
textof() { dump; python3 - "$1" <<'PY'
import html, re, sys
xml = open('/tmp/ui.xml', encoding='utf-8').read()
for n in re.finditer(r'<node [^>]*>', xml):
    node = n.group(0)
    if re.search(r'resource-id="[^"]*:id/' + sys.argv[1] + '"', node):
        t = re.search(r' text="([^"]*)"', node); print(html.unescape(t.group(1)) if t else ''); break
PY
}
unstall() {
  for k in 1 2 3; do
    dump; grep -q "t responding" /tmp/ui.xml || return 0
    grep -q "Share Scan isn" /tmp/ui.xml && echo "FINDING: Share Scan isn't responding" | tee -a "$LOG"
    local xy; xy=$(center text "Close app") && adb shell input tap $xy || { xy=$(center text "Wait") && adb shell input tap $xy; }
    sleep 3
  done
}
tap() { unstall; local xy; xy=$(center "$@") && adb shell input tap $xy && echo "  tapped $2" >> "$LOG" || { echo "  could not find $2" | tee -a "$LOG"; return 1; }; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "  screenshot $1 at $(TZ=Asia/Kolkata date +%H:%M:%S) IST" >> "$LOG"; }

sleep 30
adb install -r app.apk | tail -1 >> "$LOG"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
adb shell cmd locale set-app-locales "$PKG" --locales hi-Latn
adb logcat -c
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 15
unstall

echo "--- a scan" >> "$LOG"
center id startButton > /dev/null && tap id startButton
start=$(date +%s)
while [ $(( $(date +%s) - start )) -lt 3000 ]; do
  sleep 15; unstall
  { center text "दोबारा स्कैन करें" > /dev/null || center text "Scan again" > /dev/null; } && { echo "  scan done after ~$(( $(date +%s) - start ))s" >> "$LOG"; break; }
done

echo "--- बाज़ार" >> "$LOG"
adb shell am start -n "$PKG/.MarketActivity" > /dev/null
sleep 150; unstall
shot market-all
DPI=$(adb shell wm density | grep -o '[0-9]\+' | tail -1)
LB=$(find_node id lines bounds)
SB=$(find_node id sectors bounds)
echo "  density $DPI, lines $LB, sectors $SB" >> "$LOG"
read -r sx1 sy1 sx2 sy2 <<< "$SB"
scroll_sectors() { # $1 = up (towards the list's end) or down (back to its start)
  local mid=$(( (sx1 + sx2) / 2 )) a=$(( sy1 + (sy2 - sy1) * 4 / 5 )) b=$(( sy1 + (sy2 - sy1) / 5 ))
  if [ "$1" = up ]; then adb shell input swipe $mid $a $mid $b 400; else adb shell input swipe $mid $b $mid $a 400; fi
  sleep 1
}
names_now() { dump; python3 - <<'PY'
import html, re
xml = open('/tmp/ui.xml', encoding='utf-8').read()
for d in re.findall(r'content-desc="([^"]*)"', xml):
    d = html.unescape(d)
    m = re.match(r'^(.+?), [+\-−]?\d+(\.\d+)?%', d)
    if m: print(m.group(1))
PY
}
for i in 1 2 3 4 5 6; do scroll_sectors down; done
: > /tmp/names.txt
for i in $(seq 1 14); do
  before=$(wc -l < /tmp/names.txt)
  names_now >> /tmp/names.txt; sort -u /tmp/names.txt -o /tmp/names.txt
  [ "$(wc -l < /tmp/names.txt)" -eq "$before" ] && [ "$i" -gt 1 ] && break
  scroll_sectors up
done
echo "  sectors: $(tr '\n' '|' < /tmp/names.txt)" >> "$LOG"
for i in 1 2 3 4 5 6 7 8; do scroll_sectors down; done
# Finds a sector card by name, scrolling down the list and then from its start again.
card() {
  local xy
  for pass in 1 2; do
    for i in $(seq 1 12); do
      xy=$(find_node desc "$1, ") && { echo "$xy"; return 0; }
      scroll_sectors up
    done
    for i in $(seq 1 10); do scroll_sectors down; done
  done
  return 1
}
tags() { python3 - "$1" "$DPI" $LB <<'PY'
import sys
from PIL import Image
img = Image.open(sys.argv[1]).convert('RGB'); px = img.load()
dp = int(sys.argv[2]) / 160.0
x1, y1, x2, y2 = map(int, sys.argv[3:7])
w = x2 - x1
panel_right = x2 - 8 * dp
panel_left = panel_right - min(max(w * 0.22, 64 * dp), 190 * dp)
lo, hi = int(panel_left - 112 * dp), int(panel_left - 14 * dp)
def tone(c):
    for ref in ((43, 214, 123), (255, 77, 94)):
        if sum(abs(a - b) for a, b in zip(c, ref)) < 90: return True
    return False
rows = []
for y in range(y1, y2):
    xs = [x for x in range(lo, hi) if tone(px[x, y])]
    if len(xs) >= 6: rows.append((y, sum(xs) / len(xs)))
clusters, cur = [], []
for y, mx in rows:
    if cur and y - cur[-1][0] > 2: clusters.append(cur); cur = []
    cur.append((y, mx))
if cur: clusters.append(cur)
for c in clusters:
    print(int(sum(m for _, m in c) / len(c)), c[len(c) // 2][0], len(c))
PY
}
small() { python3 -c "
from PIL import Image; import sys
i = Image.open(sys.argv[1]).convert('RGB'); i.thumbnail((1200, 1200)); i.save(sys.argv[2], quality=80)" "$1" "$2"; rm -f "$1"; }
# Waits for the chart sheet; prints the seconds it took and what it shows, or "none".
opened() {
  local t0=$(date +%s.%N) took
  for k in $(seq 1 25); do
    if [ "$(windows)" -ge 2 ]; then
      took=$(python3 -c "import time,sys; print(round(time.time() - float(sys.argv[1]), 1))" "$t0")
      sleep 1
      echo "${took}s $(textof symbol) $(textof price)"; return 0
    fi
    sleep 0.3
  done
  echo none
}
echo "  app windows with no sheet: $(windows)" >> "$LOG"
adb shell dumpsys gfxinfo "$PKG" reset > /dev/null
n=0
# fd 3: adb shell would otherwise swallow the rest of the list from stdin.
while read -r name <&3; do
  [ -n "$name" ] || continue
  n=$((n + 1))
  echo "--- $n $name" >> "$LOG"
  xy=$(card "$name") || { echo "FINDING: no card for $name" | tee -a "$LOG"; continue; }
  t0=$(date +%s)
  adb shell input tap $xy; sleep 3; unstall
  adb exec-out screencap -p > /tmp/lit.png
  tags /tmp/lit.png > /tmp/tags.txt
  t=$(wc -l < /tmp/tags.txt)
  echo "  tags: $t" >> "$LOG"
  python3 -c "
from PIL import Image; import sys
i = Image.open('/tmp/lit.png').convert('RGB'); i.thumbnail((1200, 1200)); i.save(sys.argv[1], quality=80)" "$OUT/sector-$(printf %02d $n).jpg"
  [ "$t" -ge 1 ] || { echo "FINDING: $name lit with no name tags" | tee -a "$LOG"; continue; }
  for pick in 1 "$t"; do
    read -r tx ty th <<< "$(sed -n "${pick}p" /tmp/tags.txt)"
    adb shell input tap "$tx" "$ty"
    got=$(opened)
    echo "  tag $pick ($tx,$ty) opened: $got" >> "$LOG"
    [ "$got" = none ] && echo "FINDING: $name tag $pick opened nothing" | tee -a "$LOG"
    [ "$got" = none ] || { adb shell input keyevent 4; sleep 2; }
    [ "$t" -eq 1 ] && break
  done
  # A lit line, well left of the tags: the first bright green or red pixel down the column at 2/5 of the panel.
  read -r lx1 ly1 lx2 ly2 <<< "$LB"
  cx=$(( lx1 + (lx2 - lx1) * 2 / 5 ))
  adb exec-out screencap -p > /tmp/lit2.png
  ly=$(python3 - /tmp/lit2.png "$cx" "$ly1" "$ly2" <<'PY2'
import sys
from PIL import Image
img = Image.open(sys.argv[1]).convert('RGB'); px = img.load()
x, y1, y2 = map(int, sys.argv[2:5])
for y in range(y1 + 20, y2 - 30):
    c = px[x, y]
    if any(sum(abs(a - b) for a, b in zip(c, ref)) < 70 for ref in ((43, 214, 123), (255, 77, 94))):
        print(y); break
PY2
)
  if [ -n "$ly" ]; then
    adb shell input tap "$cx" "$ly"
    got=$(opened)
    echo "  lit line ($cx,$ly) opened: $got" >> "$LOG"
    [ "$got" = none ] && echo "FINDING: $name lit line opened nothing" | tee -a "$LOG"
    [ "$got" = none ] || { adb shell input keyevent 4; sleep 2; }
  else
    echo "  no bright line found at x=$cx" >> "$LOG"
  fi
  echo "  sector done in $(( $(date +%s) - t0 ))s" >> "$LOG"
done 3< /tmp/names.txt
shot back-to-market
echo "--- frames" >> "$LOG"
adb shell dumpsys gfxinfo "$PKG" | grep -E "Total frames rendered|Janky frames|50th|90th|95th|99th|Slow UI thread|Frame deadline missed" | sed 's/^/  /' >> "$LOG"
adb logcat -d -b crash | tail -40 > "$OUT/crash.txt"
[ -s "$OUT/crash.txt" ] && echo "FINDING: crash log in crash.txt" | tee -a "$LOG"
exit 0
