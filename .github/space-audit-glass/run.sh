#!/usr/bin/env bash
# Temporary: the second look (Space Glass: compact table, floating bar, scan panel), the phone turned sideways, and
# the English and Hindi texts, on an emulator, for the space audit. The helpers are the same as in
# .github/space-audit/run.sh. Removed before merging.
set -uo pipefail
PKG=com.rohit.share_scan
OUT=${OUT:-space-audit-glass-shots}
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

# A sheet opened by its id, pictured as [2] and [3] swipes further down.
sheet_of() { tap id "$1" || return 0; sleep 5; unstall; shot "$2-1"; local n; for n in $(seq 2 $(( $3 + 1 ))); do up; shot "$2-$n"; done; }
star3() {
  dump; local stars; stars=$(python3 - <<'PY'
import re
xml = open('/tmp/ui.xml', encoding='utf-8').read()
for n in [m.group(0) for m in re.finditer(r'<node [^>]*>', xml) if ':id/star"' in m.group(0)][:3]:
    x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n).groups())
    print('%d,%d' % ((x1 + x2) // 2, (y1 + y2) // 2))
PY
)
  for xy in $stars; do adb shell input tap "${xy%,*}" "${xy#*,}"; sleep 2; done
}
turn() { adb shell settings put system accelerometer_rotation 0; adb shell settings put system user_rotation "$1"; sleep 6; }
speak() { adb shell cmd locale set-app-locales "$PKG" --locales "$1"; sleep 10; unstall; close_warning; }

sleep 30
adb install -r app.apk | tail -1 >> "$LOG"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
adb shell cmd locale set-app-locales "$PKG" --locales hi-Latn
DPI=$(adb shell wm density | grep -o '[0-9]\+' | tail -1); echo "density $DPI" >> "$LOG"
adb shell wm size >> "$LOG"
adb logcat -c
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 20
close_warning

echo "--- Space Glass, before a scan" >> "$LOG"
look Background "Space Glass" g00-empty
tap id statusPill && { sleep 3; shot g01-panel-empty; }
echo "--- a scan from the panel" >> "$LOG"
tap id startButton; sleep 25
shot g02-panel-scanning
start=$(date +%s)
while [ $(( $(date +%s) - start )) -lt 3000 ]; do
  sleep 15; unstall
  { center text "दोबारा स्कैन करें" > /dev/null || center text "Scan again" > /dev/null; } && { echo "  scan done after ~$(( $(date +%s) - start ))s" >> "$LOG"; break; }
done
close_warning
shot g03-panel-done
home
shot g04-list-1; up; shot g04-list-2
top

echo "--- the floating bar" >> "$LOG"
tap id sortChip && { sleep 2; shot g13-sort-dropdown; adb shell input keyevent 4; sleep 1; }
home; up; star3
top; tap id watchlistChip && { sleep 4; shot g14-watchlist; }
home
tap id filterChip; sleep 3; shot g10-filters; home
tap id sectorChip; sleep 4; shot g11-sector; home
tap id compactSearch; sleep 2; adb shell input text "TATA"; sleep 3; shot g12-search
tap id searchClose; sleep 2; adb shell input keyevent 4; sleep 1; home

echo "--- a stock's sheet" >> "$LOG"
tap id rowSymbol || tap id symbol; sleep 6; unstall
shot g20-detail-1; up; shot g20-detail-2; up; shot g20-detail-3
home
sheet_of compactPaper g30-paper 1
home

echo "--- Menu" >> "$LOG"
open_menu; shot g40-menu-1; up; shot g40-menu-2; home
entry "अकाउंट" g42-account 1
entry "सूचनाएँ" g44-inbox 0
entry "स्कैन" g45-scan 1
entry "आज के Intraday" g46-intraday 1
entry "Track record" g48-track 1
entry "Angel One live data" g52-angel 1
entry "सेटिंग्स" g53-settings 1
entry "रूप-रंग" g54-look 0
entry "App के बारे में" g55-about 1

echo "--- Support and संभावना from the panel" >> "$LOG"
home; tap id statusPill && { sleep 3; tap id modeSupport; sleep 8; shot g60-panel-support; }
home; shot g60-support-list
tap id supportReachChip && { sleep 2; shot g62-reach-dropdown; adb shell input keyevent 4; sleep 1; }
home; tap id statusPill && { sleep 3; tap id modeBreakout; sleep 3; }
home; tap id statusPill && { sleep 3; tap id modeSambhavna && { sleep 8; unstall; shot g61-sambhavna-1
  tap id targetPick && { sleep 2; shot g63-sambhavna-pick; adb shell input keyevent 4; sleep 1; }
  up; shot g61-sambhavna-2; }; }
home

echo "--- sideways, Space Glass" >> "$LOG"
turn 1
home; shot g70-land-home
tap id statusPill && { sleep 3; shot g71-land-panel; }
home; tap id rowSymbol || tap id symbol; sleep 6; unstall; shot g72-land-detail-1; adb shell input swipe 1200 900 1200 300 700; sleep 2; shot g72-land-detail-2
home; open_menu; shot g73-land-menu
for k in 1 2 3 4 5; do center text "सेटिंग्स" > /dev/null && break; up; done
tap text "सेटिंग्स" && { sleep 4; shot g74-land-settings; }
home
turn 0

echo "--- Galaxy: sideways, then English and Hindi" >> "$LOG"
look Background "Galaxy" g80-galaxy
turn 1
home; shot g81-land-galaxy
adb shell input swipe 1200 900 1200 150 700; sleep 2; shot g81-land-galaxy-list
tap id symbol || tap id price; sleep 6; unstall; shot g82-land-galaxy-detail-1; adb shell input swipe 1200 900 1200 300 700; sleep 2; shot g82-land-galaxy-detail-2
home
turn 0
speak en
home; shot g83-en-home
tap id sortChip && { sleep 2; shot g84-en-sort; adb shell input keyevent 4; sleep 1; }
home; up; tap id symbol || tap id price; sleep 6; unstall; shot g85-en-detail
home
speak hi
home; shot g86-hi-home
tap id sortChip && { sleep 2; shot g87-hi-sort; adb shell input keyevent 4; sleep 1; }
home; up; tap id symbol || tap id price; sleep 6; unstall; shot g88-hi-detail
home
speak hi-Latn

adb logcat -d -b crash | tail -60 > "$OUT/crash.txt"
[ -s "$OUT/crash.txt" ] && echo "FINDING: crash log in crash.txt" | tee -a "$LOG"
for f in "$OUT"/*.png; do python3 -c "
import sys
from PIL import Image
im = Image.open(sys.argv[1]).convert('RGB'); w = 540 if im.width < im.height else 1000
im.resize((w, round(im.height * w / im.width)), Image.LANCZOS).save(sys.argv[1][:-4] + '.jpg', quality=78)" "$f" && rm -f "$f"; done
echo "done at $(TZ=Asia/Kolkata date +%H:%M:%S) IST" >> "$LOG"
exit 0
