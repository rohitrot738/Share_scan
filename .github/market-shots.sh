#!/usr/bin/env bash
# Temporary: बाज़ार with a sector lit on an emulator in market hours (a scan, बाज़ार, BANK lit, its name tags tapped).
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
dump() {
  adb shell rm -f /sdcard/ui.xml; : > /tmp/ui.xml
  for attempt in 1 2 3; do
    if adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; then adb exec-out cat /sdcard/ui.xml > /tmp/ui.xml; return 0; fi
    sleep 2
  done
}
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

echo "--- BANK lit" >> "$LOG"
found=""
for i in 1 2 3 4 5 6 7 8; do
  if xy=$(find_node desc "BANK, "); then adb shell input tap $xy; echo "  tapped BANK card" >> "$LOG"; found=1; break; fi
  b=$(find_node id sectors bounds) || break
  read -r x1 y1 x2 y2 <<< "$b"
  adb shell input swipe $(( (x1 + x2) / 2 )) $(( y1 + (y2 - y1) * 4 / 5 )) $(( (x1 + x2) / 2 )) $(( y1 + (y2 - y1) / 5 )) 400
  sleep 2
done
[ -z "$found" ] && echo "FINDING: no BANK card" | tee -a "$LOG"
sleep 4
shot bank-lit

# The name tags in the lit screenshot: rows of green or red text in the tag column, left of the bars.
DPI=$(adb shell wm density | grep -o '[0-9]\+' | tail -1)
LB=$(find_node id lines bounds)
echo "  density $DPI, lines $LB" >> "$LOG"
python3 - "$OUT/bank-lit.png" "$DPI" $LB > /tmp/tags.txt <<'PY'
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
echo "  tag rows (x y height): $(tr '\n' ';' < /tmp/tags.txt)" >> "$LOG"
n=$(wc -l < /tmp/tags.txt)
echo "  tags found: $n" >> "$LOG"
k=0
for pick in 1 "$n"; do
  [ "$n" -ge 1 ] || break
  k=$((k + 1))
  read -r tx ty th <<< "$(sed -n "${pick}p" /tmp/tags.txt)"
  adb shell input tap "$tx" "$ty"; sleep 1; shot "tag-$k-flash"; sleep 3
  echo "  tag $k at $tx,$ty opened: $(textof symbol) $(textof price)" >> "$LOG"
  shot "tag-$k-open"
  adb shell input keyevent 4; sleep 3
done

# A bar far from every BANK bar (the day's lowest mover) still opens while BANK is lit.
read -r x1 y1 x2 y2 <<< "$LB"
adb shell input tap $(( x2 - (x2 - x1) / 10 )) $(( y2 - DPI * 17 / 160 )); sleep 4
echo "  lowest bar opened: $(textof symbol) $(textof price)" >> "$LOG"
shot bar-open
adb shell input keyevent 4; sleep 3
shot back-to-market

adb logcat -d -b crash | tail -40 > "$OUT/crash.txt"
[ -s "$OUT/crash.txt" ] && echo "FINDING: crash log in crash.txt" | tee -a "$LOG"
exit 0
