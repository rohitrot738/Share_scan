#!/usr/bin/env bash
# Temporary: every screen and sheet of the app on an emulator, each with its screen dump (.xml) beside the picture, for
# the space audit (where space is wasted, where it is short, where chips should be a drop-down). Removed before merging.
set -uo pipefail
PKG=com.rohit.share_scan
OUT=${OUT:-space-audit-shots}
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
# The centre of the first node by id ("id X"), exact text ("text X"), text that starts with X ("starts X") or holds it
# ("has X").
center() {
  dump
  python3 - "$1" "$2" <<'PY'
import html, re, sys
mode, want = sys.argv[1], sys.argv[2]
xml = open('/tmp/ui.xml', encoding='utf-8').read()
for n in re.finditer(r'<node [^>]*>', xml):
    node = n.group(0)
    rid = re.search(r'resource-id="(?:[^"]*:id/)?([^"]*)"', node)
    t = re.search(r' text="([^"]*)"', node)
    text = html.unescape(t.group(1)) if t else ''
    ok = (mode == 'id' and rid and rid.group(1) == want) or (mode == 'text' and text.upper() == want.upper()) \
        or (mode == 'starts' and text.startswith(want)) \
        or (mode == 'has' and want in text)
    if ok:
        x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node).groups())
        if y2 > y1 and x2 > x1 and y1 >= 0:
            print((x1 + x2) // 2, (y1 + y2) // 2); sys.exit(0)
sys.exit(1)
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
# The picture and its screen dump, and the texts on it in the log.
shot() {
  sleep 1
  adb exec-out screencap -p > "$OUT/$1.png"
  dump && cp /tmp/ui.xml "$OUT/$1.xml"
  { echo "  $1 ($(TZ=Asia/Kolkata date +%H:%M:%S) IST):"; python3 - <<'PY'
import html, re
xml = open('/tmp/ui.xml', encoding='utf-8').read()
for t in re.findall(r' text="([^"]*)"', xml):
    t = html.unescape(t).strip()
    if t: print('    ' + t.replace('\n', ' / ')[:160])
PY
  } >> "$LOG"
}
up() { adb shell input swipe 540 1900 540 800 700; sleep 2; }
down() { adb shell input swipe 540 700 540 2000 500; sleep 1; }
close_warning() { dump; if grep -q 'बंद करें' /tmp/ui.xml; then tap text "बंद करें"; sleep 2; fi; unstall; }
# Back until no sheet is over the home screen (the app started again if it was left), the list at its top. A sheet's
# screen dump holds its frame (design_bottom_sheet); the bare home screen's does not.
home() {
  for k in 1 2 3 4 5; do
    adb shell dumpsys window | grep -q "mCurrentFocus=.*$PKG/" || { adb shell am start -n "$PKG/.MainActivity" > /dev/null; sleep 4; }
    dump
    grep -q ':id/design_bottom_sheet' /tmp/ui.xml || grep -q 'android:id/alertTitle\|:id/buttonPanel' /tmp/ui.xml || break
    adb shell input keyevent 4; sleep 2
  done
  top
}
top() { for k in 1 2 3 4; do down; done; }
open_menu() { home; tap id menuButton || tap id compactMenu || tap id menuButton; sleep 3; }
# A Menu entry: [1] its name, [2] the picture's name, [3] how many swipes further down to picture.
entry() {
  echo "--- Menu → $1" >> "$LOG"
  open_menu
  for k in 1 2 3 4 5; do center text "$1" > /dev/null && break; up; done
  tap text "$1" || return 0
  sleep 5; unstall
  shot "$2-1"
  local n
  for n in $(seq 2 $(( $3 + 1 ))); do up; shot "$2-$n"; done
  home
}
# A card picked in रूप-रंग → [1] (Layout or Background) by its name [2]; the list then pictured as [3].
look() {
  open_menu
  for k in 1 2 3 4 5; do center text "रूप-रंग" > /dev/null && break; up; done
  tap text "रूप-रंग"; sleep 3
  tap text "$1"; sleep 3
  tap text "$2"; sleep 10; unstall; close_warning
  home
  shot "$3-1"; up; shot "$3-2"
}

sleep 30
adb install -r app.apk | tail -1 >> "$LOG"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
adb shell cmd locale set-app-locales "$PKG" --locales hi-Latn
DPI=$(adb shell wm density | grep -o '[0-9]\+' | tail -1); echo "density $DPI" >> "$LOG"
adb shell wm size >> "$LOG"
adb logcat -c
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 20
close_warning
shot 01-home-empty

echo "--- a scan" >> "$LOG"
tap id startButton; sleep 25
shot 02-home-scanning
start=$(date +%s)
while [ $(( $(date +%s) - start )) -lt 3000 ]; do
  sleep 15; unstall
  { center text "दोबारा स्कैन करें" > /dev/null || center text "Scan again" > /dev/null; } && { echo "  scan done after ~$(( $(date +%s) - start ))s" >> "$LOG"; break; }
done
close_warning
shot 03-home-list
up; shot 04-home-scrolled
up; shot 05-home-scrolled-more
# The list's tools row, slid to its end.
xy=$(center id filterChip) && { read -r fx fy <<< "$xy"; adb shell input swipe 1000 "$fy" 80 "$fy" 500; sleep 1; adb shell input swipe 1000 "$fy" 80 "$fy" 500; sleep 1; }
shot 06-home-tools-end
adb shell input swipe 80 "${fy:-1500}" 1000 "${fy:-1500}" 500; sleep 1; adb shell input swipe 80 "${fy:-1500}" 1000 "${fy:-1500}" 500; sleep 1
top
shot 07-home-top
# The sort as one drop-down, and the Watchlist page with one stock starred.
tap id sortChip && { sleep 2; shot 13-sort-dropdown; adb shell input keyevent 4; sleep 1; }
home; up
dump; stars=$(python3 - <<'PY'
import re
xml = open('/tmp/ui.xml', encoding='utf-8').read()
for n in [m.group(0) for m in re.finditer(r'<node [^>]*>', xml) if ':id/star"' in m.group(0)][:3]:
    x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n).groups())
    print('%d,%d' % ((x1 + x2) // 2, (y1 + y2) // 2))
PY
)
for xy in $stars; do adb shell input tap "${xy%,*}" "${xy#*,}"; sleep 2; done
top; tap id watchlistChip && { sleep 4; shot 14-watchlist; }
home

echo "--- the list's tools" >> "$LOG"
tap id filterChip; sleep 3; shot 10-filters-1; up; shot 10-filters-2; home
tap id sectorChip; sleep 4; shot 11-sector-chip-1; up; shot 11-sector-chip-2; home
tap id searchButton; sleep 2; adb shell input text "TATA"; sleep 3; shot 12-search; tap id searchClose; sleep 2; adb shell input keyevent 4; sleep 1; home
top

echo "--- a stock's sheet" >> "$LOG"
up
tap id symbol || tap id price; sleep 6; unstall
shot 20-detail-1
for n in 2 3 4 5 6 7 8; do up; shot "20-detail-$n"; done
for k in 1 2 3 4 5 6 7 8 9 10; do down; done
tap starts "खबरें" && { sleep 8; shot 21-detail-news; }
tap text "Order Flow" && { sleep 6; shot 22-detail-orderflow; }
tap text "जानकारी"; sleep 2
for k in 1 2 3 4 5 6 7 8; do center id detailOpenTrade > /dev/null && break; up; done
tap id detailOpenTrade && { sleep 6; shot 23-trade-1; up; shot 23-trade-2; up; shot 23-trade-3; up; shot 23-trade-4; }
home

echo "--- Paper Trading (home button)" >> "$LOG"
tap id paperButton; sleep 5; shot 30-paper-1; up; shot 30-paper-2
tap id paperNewOrder && { sleep 4; shot 31-paper-order-1; up; shot 31-paper-order-2; }
home

open_menu; shot 40-menu-1; up; shot 40-menu-2; up; shot 40-menu-3; home
entry "शुरुआती गाइड" 41-guide 1
entry "अकाउंट" 42-account 2
entry "App का इस्तेमाल" 43-usage 1
entry "सूचनाएँ" 44-inbox 1
entry "स्कैन" 45-scan 2
entry "आज के Intraday" 46-intraday 2
entry "Trade log" 47-tradelog 1
entry "Track record" 48-track 2
entry "सेक्टर की ताकत" 49-sectors 1
entry "बड़े पैसे की चाल" 50-bigmoney 2
entry "Footprint और Order Flow" 51-orderflow 1
entry "Angel One live data" 52-angel 2
entry "सेटिंग्स" 53-settings 2
entry "रूप-रंग" 54-look 0
entry "App के बारे में" 55-about 2

echo "--- Support स्कैन" >> "$LOG"
home; tap id modeSupport; sleep 8; shot 60-support-1; up; shot 60-support-2
top; tap id supportReachChip && { sleep 2; shot 62-reach-dropdown; adb shell input keyevent 4; sleep 1; }
top; tap id modeBreakout; sleep 3

echo "--- 🎯 संभावना" >> "$LOG"
home
tap id modeSambhavna && { sleep 8; unstall; shot 61-sambhavna-1
  # The targets' drop-down, then the कल 8% and कल 5% उछाल targets picked from it (no swipe down: it would close the sheet).
  tap id targetPick && { sleep 2; shot 63-sambhavna-pick; tap has "कल 8%" && { sleep 3; shot 64-sambhavna-held; }; }
  tap id targetPick && { sleep 2; tap has "कल 5%" && { sleep 3; shot 65-sambhavna-jump; }; }
  up; shot 61-sambhavna-2; up; shot 61-sambhavna-3; }
home

echo "--- the other list layouts" >> "$LOG"
look Layout "Accordion" 70-layout-accordion
look Layout "Bento grid" 71-layout-bento
look Layout "Swipe cards" 72-layout-swipe
look Layout "Background वाला" 73-layout-auto
look Background "Space Glass" 74-compact
top; tap id statusPill && { sleep 3; shot 76-compact-panel; adb shell input keyevent 4; sleep 2; }
look Background "Galaxy" 75-galaxy-again

echo "--- Order Block" >> "$LOG"
adb shell am start -n "$PKG/.OrderBlockActivity" > /dev/null
sleep 90; unstall
shot 80-ob-board-1; up; shot 80-ob-board-2
down
xy=$(center id bullishList) && { read -r bx by <<< "$xy"; adb shell input tap 300 $(( by - 200 )); sleep 5; shot 81-ob-chart-1; up; shot 81-ob-chart-2
  tap id header && { sleep 5; shot 82-ob-full; }
  adb shell input keyevent 4; sleep 2; }
adb shell input keyevent 4; sleep 2
adb shell input keyevent 4; sleep 2

echo "--- बाज़ार" >> "$LOG"
adb shell am start -n "$PKG/.MarketActivity" > /dev/null
sleep 150; unstall
shot 90-market
adb exec-out screencap -p > /dev/null
dump; card=$(python3 - <<'PY'
import html, re
xml = open('/tmp/ui.xml', encoding='utf-8').read()
for n in re.finditer(r'<node [^>]*>', xml):
    node = n.group(0)
    d = re.search(r'content-desc="([^"]*)"', node)
    if d and re.match(r'^.+?, [+\-−]?\d+(\.\d+)?%, \d+ ', html.unescape(d.group(1))):
        x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node).groups())
        print((x1 + x2) // 2, (y1 + y2) // 2); break
PY
)
[ -n "$card" ] && { adb shell input tap $card; sleep 3; shot 91-market-lit; }
xy=$(center id lines) && { read -r lx ly <<< "$xy"; adb shell input tap "$lx" "$ly"; sleep 5; shot 92-market-tap
  tap id header && { sleep 6; shot 93-market-detail; up; shot 93-market-detail-2; adb shell input keyevent 4; sleep 2; }; }
adb shell input keyevent 4; sleep 2

adb logcat -d -b crash | tail -60 > "$OUT/crash.txt"
[ -s "$OUT/crash.txt" ] && echo "FINDING: crash log in crash.txt" | tee -a "$LOG"
for f in "$OUT"/*.png; do python3 -c "
import sys
from PIL import Image
im = Image.open(sys.argv[1]).convert('RGB'); w = 540 if im.width < im.height else 1000
im.resize((w, round(im.height * w / im.width)), Image.LANCZOS).save(sys.argv[1][:-4] + '.jpg', quality=78)" "$f" && rm -f "$f"; done
echo "done at $(TZ=Asia/Kolkata date +%H:%M:%S) IST" >> "$LOG"
exit 0
