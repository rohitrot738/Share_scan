#!/usr/bin/env bash
# Temporary: the third look (Horizon: white by day, dark by night, the bottom bar, the list home, the thin row and the
# share page), every screen by day and by night, sideways, in English and Hindi, and Galaxy and Space Glass after it,
# on an emulator. The helpers come from the space audit's script. Removed before merging.
set -uo pipefail
PKG=com.rohit.share_scan
OUT=${OUT:-horizon-shots}
rm -rf "$OUT"; mkdir -p "$OUT"
LOG="$OUT/log.txt"; : > "$LOG"
# Run 4 sat 80 minutes on one step: no adb call may hang the run. Each gets 30 s (the install and the logcat stream
# call adb themselves), and after 40 minutes the run keeps what it has.
ADB=$(command -v adb)
adb() { timeout 30 "$ADB" "$@"; }
trap 'echo "FINDING: 40 minutes, stopping here" | tee -a "$LOG"; finish' USR1
( sleep 2400; kill -USR1 $$ ) &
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
# The JPEGs, the crash log and the end of the full log; then the run ends.
finish() {
  kill "$LOGCAT_PID" 2> /dev/null
  [ -f "$OUT/logcat-full.txt" ] && tail -n 6000 "$OUT/logcat-full.txt" > "$OUT/logcat.txt"; rm -f "$OUT/logcat-full.txt"
  adb logcat -d -b crash 2> /dev/null | tail -80 > "$OUT/crash.txt"
  [ -s "$OUT/crash.txt" ] && echo "FINDING: crash log in crash.txt" | tee -a "$LOG"
  for f in "$OUT"/*.png; do [ -s "$f" ] || { rm -f "$f"; continue; }; python3 -c "
import sys
from PIL import Image
im = Image.open(sys.argv[1]).convert('RGB'); w = 540 if im.width < im.height else 1000
im.resize((w, round(im.height * w / im.width)), Image.LANCZOS).save(sys.argv[1][:-4] + '.jpg', quality=78)" "$f" && rm -f "$f"; done
  echo "done at $(TZ=Asia/Kolkata date +%H:%M:%S) IST" >> "$LOG"
  exit 0
}
# The emulator went away (it once did right after Horizon was picked): say so and keep what there is.
alive() { adb get-state > /dev/null 2>&1 || { echo "FINDING: the emulator is gone ($1)" | tee -a "$LOG"; finish; }; }
# The picture and its screen dump, and the texts on it in the log.
shot() {
  alive "$1"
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
open_menu() { home; tap id nav_menu || tap id menuButton || tap id compactMenu; sleep 3; }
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

# Back to the home screen from Market or Order Block (their own activities), then as home().
main() {
  for k in 1 2 3 4; do
    adb shell dumpsys window | grep -q "mCurrentFocus=.*$PKG/$PKG.MainActivity\|mCurrentFocus=.*$PKG/.MainActivity" && break
    adb shell input keyevent 4; sleep 2
  done
  home
}
# A long press on the first three thin rows: they go on the watchlist.
star_rows() {
  dump; local rows; rows=$(python3 - <<'PY'
import re
xml = open('/tmp/ui.xml', encoding='utf-8').read()
for n in [m.group(0) for m in re.finditer(r'<node [^>]*>', xml) if ':id/cleanSymbol"' in m.group(0)][:3]:
    x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', n).groups())
    print('%d,%d' % ((x1 + x2) // 2, (y1 + y2) // 2))
PY
)
  for xy in $rows; do adb shell input swipe "${xy%,*}" "${xy#*,}" "${xy%,*}" "${xy#*,}" 900; sleep 2; done
}
# Day or night the same way: the app stopped, the phone's night changed, the app started in it.
night() {
  adb shell am force-stop "$PKG"; sleep 2
  adb shell cmd uimode night "$1"; sleep 5
  adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 20; unstall; close_warning
}
wait_scan() {
  local start; start=$(date +%s)
  while [ $(( $(date +%s) - start )) -lt 3000 ]; do
    sleep 15; unstall
    { center text "दोबारा स्कैन करें" > /dev/null || center text "Scan again" > /dev/null || center text "Rescan" > /dev/null; } && { echo "  scan done after ~$(( $(date +%s) - start ))s" >> "$LOG"; break; }
  done
  close_warning
}

# Every screen in one light ([1]: d by day, n by night).
every_screen() {
  local p=$1
  echo "=== the $p set" >> "$LOG"
  home; shot ${p}01-home-1; up; shot ${p}01-home-2; top
  tap id scanLine && { sleep 3; shot ${p}02-panel-1; up; shot ${p}02-panel-2; }
  home
  tap id horizonSupport && { sleep 8; unstall; shot ${p}03-support-1; up; shot ${p}03-support-2; top; }
  tap id filtersButton && { sleep 3; shot ${p}04-support-filters; }
  home; tap id horizonBreakout; sleep 4
  tap id sortButton && { sleep 2; shot ${p}05-sort; adb shell input keyevent 4; sleep 1; }
  home; tap id filtersButton && { sleep 3; shot ${p}06-filters-1; up; shot ${p}06-filters-2; }
  home; tap id filtersButton && { sleep 3; tap id filterSector || tap starts "सेक्टर" || tap starts "Sector"; sleep 4; shot ${p}07-sectors; }
  home
  [ "$p" = d ] && { up; star_rows; top; }
  tap id starToggle && { sleep 4; shot ${p}08-watchlist-1; up; shot ${p}08-watchlist-2; }
  home
  tap id horizonSearch && { sleep 2; adb shell input text "TATA"; sleep 3; shot ${p}09-search; tap id searchClose; sleep 2; adb shell input keyevent 4; sleep 1; }
  home
  echo "--- $p: a share's page" >> "$LOG"
  tap id cleanSymbol && { sleep 6; unstall; shot ${p}10-detail-1; up; shot ${p}10-detail-2; up; shot ${p}10-detail-3; up; shot ${p}10-detail-4; }
  home
  echo "--- $p: the bottom bar" >> "$LOG"
  tap id nav_sambhavna && { sleep 8; unstall; shot ${p}11-sambhavna-1; up; shot ${p}11-sambhavna-2; }
  home
  tap id nav_market && { sleep 10; unstall; shot ${p}12-market
    adb shell input tap 1000 600; sleep 6; unstall; shot ${p}12-market-chart; adb shell input keyevent 4; sleep 2
    tap id nav_order_block && { sleep 10; unstall; shot ${p}13-order-block
      tap id row && { sleep 6; unstall; shot ${p}13-order-block-chart; adb shell input keyevent 4; sleep 2; }
      tap id nav_menu && { sleep 3; shot ${p}13-order-block-menu; }
    }
  }
  main
  tap id nav_menu && { sleep 3; shot ${p}14-menu-1; up; shot ${p}14-menu-2; up; shot ${p}14-menu-3; }
  home
  echo "--- $p: Menu" >> "$LOG"
  entry "अकाउंट" ${p}20-account 1
  entry "शुरुआती गाइड" ${p}21-guide 2
  entry "सूचनाएँ" ${p}22-inbox 0
  entry "स्कैन" ${p}23-scan 1
  entry "आज के Intraday" ${p}24-intraday 1
  entry "Paper Trading" ${p}25-paper 1
  entry "Trade log" ${p}26-trade-log 0
  entry "Track record" ${p}27-track 1
  entry "Footprint और Order Flow" ${p}28-orderflow 0
  entry "सेक्टर की ताकत" ${p}29-sector-strength 1
  entry "बड़े पैसे की चाल" ${p}30-big-money 1
  entry "Angel One live data" ${p}31-angel 0
  entry "सेटिंग्स" ${p}32-settings 2
  entry "रूप-रंग" ${p}33-look 0
  entry "App के बारे में" ${p}34-about 1
  open_menu; for k in 1 2 3 4 5; do center text "रूप-रंग" > /dev/null && break; up; done
  tap text "रूप-रंग" && { sleep 3; tap text "दिन या रात" && { sleep 3; shot ${p}35-day-night; }; }
  home
}

sleep 30
timeout 300 "$ADB" install -r app.apk | tail -1 >> "$LOG"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
adb shell cmd locale set-app-locales "$PKG" --locales hi-Latn
DPI=$(adb shell wm density | grep -o '[0-9]\+' | tail -1); echo "density $DPI" >> "$LOG"
adb shell wm size >> "$LOG"
adb shell cmd uimode night no
adb logcat -c
"$ADB" logcat -v threadtime > "$OUT/logcat-full.txt" 2>&1 &
LOGCAT_PID=$!
# The emulator went away twice (runs 1 and 5) right as the running app turned from Galaxy into Horizon, and never
# otherwise: so each look is put in the settings while the app is stopped, and the app starts in it.
relook() {
  adb shell am force-stop "$PKG"; sleep 2
  adb shell "run-as $PKG sed -i 's#name=\"background\">[a-z_]*<#name=\"background\">$1<#' shared_prefs/scan.xml"
  adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 20
  close_warning
}
printf '%s' '<?xml version="1.0" encoding="utf-8" standalone="yes" ?><map><string name="background">horizon</string></map>' > /tmp/scan.xml
adb push /tmp/scan.xml /data/local/tmp/scan.xml > /dev/null
adb shell chmod 644 /data/local/tmp/scan.xml
adb shell "run-as $PKG sh -c 'mkdir -p shared_prefs && cp /data/local/tmp/scan.xml shared_prefs/scan.xml'"
adb shell "run-as $PKG cat shared_prefs/scan.xml" >> "$LOG"; echo >> "$LOG"
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 20
close_warning

# Run 4: only the screens the review fixed (run 3 shot every screen): Horizon's switches by day and night, the
# Menu's look entry, the guide and the privacy page following day and night, and Galaxy / Space Glass unchanged.
privacy() {
  open_menu; for k in 1 2 3 4 5; do center text "App के बारे में" > /dev/null && break; up; done
  tap text "App के बारे में" || return 0; sleep 4
  for k in 1 2 3 4 5 6 7 8; do center text "🔒 गोपनीयता नीति" > /dev/null && break; up; done
  tap text "🔒 गोपनीयता नीति" && { sleep 5; unstall; shot "$1"; }
  home
}
fixes() {
  local p=$1
  echo "=== the $p fixes" >> "$LOG"
  # The scan line's own words open the board (its middle is the SCAN button, which run 3 hit by mistake).
  home; tap id scanSummary && { sleep 3; shot ${p}02-panel-1; up; shot ${p}02-panel-2; }
  home
  entry "स्कैन" ${p}23-scan 0
  entry "सेटिंग्स" ${p}32-settings 0
  open_menu; for k in 1 2 3 4 5; do up; done; shot ${p}14-menu-3; home
  entry "शुरुआती गाइड" ${p}21-guide 1
  privacy ${p}36-privacy
}

echo "--- Horizon by day" >> "$LOG"
home; shot d00-home-1
fixes d

echo "--- Horizon by night" >> "$LOG"
night yes
fixes n
night no

echo "--- Galaxy and Space Glass, unchanged" >> "$LOG"
relook galaxy; home; shot g01-galaxy
entry "शुरुआती गाइड" g05-galaxy-guide 0
privacy g06-galaxy-privacy
relook space_glass; home; shot g03-space-glass
entry "सेटिंग्स" g07-space-glass-settings 0
entry "शुरुआती गाइड" g08-space-glass-guide 0

finish
