#!/usr/bin/env bash
# Temporary: on an emulator, a share tapped on बाज़ार (a lit sector's name tag, a line) and a board row each open the
# Order Block chart, and a tap on the chart's name line opens the share's full sheet over it. Removed before merging.
set -uo pipefail
PKG=com.rohit.share_scan
OUT=market-detail-shots
rm -rf "$OUT"; mkdir -p "$OUT"
LOG="$OUT/log.txt"; : > "$LOG"
python3 -m pip install --quiet pillow > /dev/null 2>&1
adb root > /dev/null 2>&1; sleep 3
adb shell svc power stayon true
adb shell settings put global hide_error_dialogs 1
dump() {
  adb shell rm -f /data/local/tmp/ui.xml; : > /tmp/ui.xml
  for attempt in 1 2 3; do
    adb shell uiautomator dump /data/local/tmp/ui.xml > /dev/null 2>&1
    if adb exec-out cat /data/local/tmp/ui.xml > /tmp/ui.xml 2>/dev/null && grep -q '<node' /tmp/ui.xml; then return 0; fi
    sleep 2
  done
  echo "  (ui dump failed)" >> "$LOG"; return 1
}
windows() { adb shell dumpsys window windows | grep -c "Window{[0-9a-f]* u0 $PKG/"; }
# The centre (or, with "bounds", the bounds) of the first node by id, exact text, text containing, or description shape.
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
            or (mode == 'has' and want in text) or (mode == 'card' and re.match(r'^.+?, [+\-−]?\d+(\.\d+)?%, \d+ ', desc)):
        x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node).groups())
        if y2 > y1 and x2 > x1:
            print(f'{x1} {y1} {x2} {y2}' if what == 'bounds' else f'{(x1 + x2) // 2} {(y1 + y2) // 2}')
            if what == 'desc': print(desc)
            sys.exit(0)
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
texts() {
  dump
  { echo "  $1:"; python3 - <<'PY'
import html, re
xml = open('/tmp/ui.xml', encoding='utf-8').read()
for t in re.findall(r' text="([^"]*)"', xml):
    t = html.unescape(t).strip()
    if t: print('    ' + t.replace('\n', ' / '))
PY
  } >> "$LOG"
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
shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "  screenshot $1 at $(TZ=Asia/Kolkata date +%H:%M:%S) IST" >> "$LOG"; texts "$1"; }
close_warning() { dump; if grep -q 'बंद करें' /tmp/ui.xml; then tap text "बंद करें"; sleep 2; fi; unstall; }
# Waits for a sheet over the screen; prints the seconds it took and which sheet: "full SYMBOL", "chart SYMBOL", or none.
opened() {
  local t0=$(date +%s.%N) took
  for k in $(seq 1 30); do
    if [ "$(windows)" -ge 2 ]; then
      took=$(python3 -c "import time,sys; print(round(time.time() - float(sys.argv[1]), 1))" "$t0")
      sleep 2
      if center id detailSymbol > /dev/null; then echo "${took}s full $(textof detailSymbol)"
      elif center id entryValue > /dev/null; then echo "${took}s chart $(textof symbol)"
      else echo "${took}s other"; fi
      return 0
    fi
    sleep 0.3
  done
  echo none
}
# Name tags of a lit sector, found by their green or red letters left of the lines' right edge (as the earlier runs).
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
# A line's point: the first bright green or red pixel down the column at [2] of the lines' width.
line_at() { python3 - "$1" "$2" $LB <<'PY'
import sys
from PIL import Image
img = Image.open(sys.argv[1]).convert('RGB'); px = img.load()
frac = float(sys.argv[2]); x1, y1, x2, y2 = map(int, sys.argv[3:7])
x = int(x1 + (x2 - x1) * frac)
for y in range(y1 + 20, y2 - 30):
    c = px[x, y]
    if any(sum(abs(a - b) for a, b in zip(c, ref)) < 70 for ref in ((43, 214, 123), (255, 77, 94))):
        print(x, y); break
PY
}
# The sheet scrolled up by about half the screen's height (landscape: 1080 tall).
sheet_up() { adb shell input swipe 1200 900 1200 350 600; sleep 2; }

sleep 30
adb install -r app.apk | tail -1 >> "$LOG"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
adb shell cmd locale set-app-locales "$PKG" --locales hi-Latn
adb logcat -c
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 20
close_warning

echo "--- a scan" >> "$LOG"
center id startButton > /dev/null && tap id startButton
start=$(date +%s)
while [ $(( $(date +%s) - start )) -lt 3000 ]; do
  sleep 15; unstall
  { center text "दोबारा स्कैन करें" > /dev/null || center text "Scan again" > /dev/null; } && { echo "  scan done after ~$(( $(date +%s) - start ))s" >> "$LOG"; break; }
done
shot home

echo "--- बाज़ार" >> "$LOG"
adb shell am start -n "$PKG/.MarketActivity" > /dev/null
sleep 150; unstall
shot market-all
DPI=$(adb shell wm density | grep -o '[0-9]\+' | tail -1)
LB=$(find_node id lines bounds)
echo "  density $DPI, lines $LB" >> "$LOG"

# Waits up to 15 s for a node by id; true once it shows.
wait_id() { for k in $(seq 1 10); do center id "$1" > /dev/null && return 0; sleep 1; done; return 1; }
# On an open Order Block chart: its name line tapped, the full sheet over it. [1] names the place for the log.
name_opens_full() {
  if ! center id header > /dev/null; then echo "FINDING: $1: no name line on the chart" | tee -a "$LOG"; return 1; fi
  local sym; sym=$(textof symbol)
  tap id header
  if wait_id detailSymbol; then
    local full; full=$(textof detailSymbol)
    [ "$full" = "$sym" ] && echo "PASS: $1: the chart's name ($sym) opened its full sheet" | tee -a "$LOG" \
      || echo "FINDING: $1: the chart's name ($sym) opened $full's sheet" | tee -a "$LOG"
    return 0
  fi
  echo "FINDING: $1: the chart's name opened no full sheet" | tee -a "$LOG"; return 1
}
# Back from the full sheet: the chart again, then Back again: [2] (an id) on the screen under it.
back_twice() {
  adb shell input keyevent 4; sleep 3
  { ! center id detailSymbol > /dev/null && center id entryValue > /dev/null; } \
    && echo "PASS: $1: Back from the full sheet left the chart" | tee -a "$LOG" || echo "FINDING: $1: Back from the full sheet did not leave the chart" | tee -a "$LOG"
  adb shell input keyevent 4; sleep 3
  center id "$2" > /dev/null && echo "PASS: $1: Back again left the screen under it" | tee -a "$LOG" || echo "FINDING: $1: Back again did not reach the screen" | tee -a "$LOG"
}

echo "--- a lit sector's first name tag" >> "$LOG"
card=$(find_node card x desc) || card=""
if [ -n "$card" ]; then
  xy=$(echo "$card" | head -1); echo "  card: $(echo "$card" | tail -1)" >> "$LOG"
  adb shell input tap $xy; sleep 3; unstall
  adb exec-out screencap -p > /tmp/lit.png; cp /tmp/lit.png "$OUT/market-lit.png"
  tags /tmp/lit.png > /tmp/tags.txt
  echo "  tags: $(wc -l < /tmp/tags.txt)" >> "$LOG"
  read -r tx ty th <<< "$(sed -n 1p /tmp/tags.txt)"
  if [ -n "${tx:-}" ]; then
    adb shell input tap "$tx" "$ty"
    got=$(opened); echo "  tag ($tx,$ty) opened: $got" >> "$LOG"
    case "$got" in *chart*) echo "PASS: a name tag opened the Order Block chart" | tee -a "$LOG";;
      *) echo "FINDING: a name tag opened $got, not the Order Block chart" | tee -a "$LOG";; esac
    shot ob-chart
    if name_opens_full "बाज़ार tag"; then
      shot detail-1
      seen_chart=""
      for k in 2 3 4 5 6; do
        sheet_up; shot "detail-$k"
        if center id detailChartCard > /dev/null; then seen_chart=$k; break; fi
      done
      [ -n "$seen_chart" ] && echo "PASS: the chart showed after $((seen_chart - 1)) swipes" | tee -a "$LOG" || echo "FINDING: the chart never showed" | tee -a "$LOG"
      txy=""
      for k in 1 2 3 4 5 6; do
        if xy2=$(center id detailOpenTrade); then
          read -r bx by <<< "$xy2"
          [ "$by" -ge 150 ] && [ "$by" -le 950 ] && { txy="$bx $by"; break; }
        fi
        sheet_up
      done
      shot plan-button
      if [ -n "$txy" ]; then
        adb shell input tap $txy; sleep 5
        center id tradeTitle > /dev/null && echo "PASS: the plan button opened the trade window" | tee -a "$LOG" || echo "FINDING: the plan button opened no trade window" | tee -a "$LOG"
        shot trade-1
        adb shell input keyevent 4; sleep 3
        { center id detailSymbol > /dev/null || center id detailOpenTrade > /dev/null || center text "Score कैसे बना" > /dev/null; } \
          && echo "PASS: Back from the trade window left the sheet" | tee -a "$LOG" || echo "FINDING: Back from the trade window closed the sheet too" | tee -a "$LOG"
      else
        echo "FINDING: the plan button never came fully on the screen" | tee -a "$LOG"
      fi
      back_twice "बाज़ार tag" lines
      shot back-to-market
    fi
    # Opened afresh for the खबरें tab.
    adb shell input tap "$tx" "$ty"
    got=$(opened); echo "  tag again opened: $got" >> "$LOG"
    if name_opens_full "बाज़ार tag again"; then
      tap has "खबरें" && { sleep 8; shot detail-news; }
      back_twice "खबरें" lines
    fi
  else
    echo "FINDING: no name tags found" | tee -a "$LOG"
  fi
  adb shell input tap $xy; sleep 3
else
  echo "FINDING: no sector card found" | tee -a "$LOG"
fi

echo "--- a line" >> "$LOG"
adb exec-out screencap -p > /tmp/lines.png
for frac in 0.6 0.4 0.75; do
  pt=$(line_at /tmp/lines.png "$frac")
  [ -n "$pt" ] || continue
  adb shell input tap $pt
  got=$(opened); echo "  line at $pt opened: $got" >> "$LOG"
  case "$got" in
    *chart*) echo "PASS: a line opened the Order Block chart" | tee -a "$LOG"; shot line-chart
      name_opens_full "line" && { shot detail-line; back_twice "line" lines; } || { adb shell input keyevent 4; sleep 3; }
      break;;
    none) ;;
    *) echo "FINDING: a line opened $got" | tee -a "$LOG"; adb shell input keyevent 4; sleep 3; break;;
  esac
done

echo "--- Order Block board row" >> "$LOG"
adb shell am start -n "$PKG/.OrderBlockActivity" > /dev/null
sleep 90; unstall
shot boards
row=$(find_node id bullishList bounds) || row=$(find_node id bearishList bounds) || row=""
if [ -n "$row" ]; then
  read -r rx1 ry1 rx2 ry2 <<< "$row"
  adb shell input tap $(( (rx1 + rx2) / 2 )) $(( ry1 + 60 ))
  got=$(opened); echo "  board row opened: $got" >> "$LOG"
  case "$got" in *chart*) echo "PASS: the board row opened its Order Block chart" | tee -a "$LOG";;
    *) echo "FINDING: the board row opened $got" | tee -a "$LOG";; esac
  shot board-chart
  if name_opens_full "board row"; then
    sleep 3; shot board-detail
    adb shell input swipe 540 1900 540 900 600; sleep 2; shot board-detail-2
    back_twice "board row" bullishList
  fi
else
  echo "  no board rows (boards empty?)" >> "$LOG"
fi

adb logcat -d -b crash | tail -60 > "$OUT/crash.txt"
[ -s "$OUT/crash.txt" ] && echo "FINDING: crash log in crash.txt" | tee -a "$LOG"
adb logcat -d | grep -iE "FATAL|AndroidRuntime|WindowLeaked" | tail -30 > "$OUT/errors.txt"
exit 0
