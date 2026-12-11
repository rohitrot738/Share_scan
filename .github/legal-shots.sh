#!/usr/bin/env bash
# Temporary: the R8 release build on an emulator, signed with a key of its own so it shows the copy warning. Then
# Menu → App के बारे में (its new lines and buttons), the privacy policy and terms from their top, and a walk through the
# menu's screens and the background jobs to catch anything R8 broke. Removed before merging.
set -uo pipefail
PKG=com.rohit.share_scan
OUT=legal-shots
rm -rf "$OUT"; mkdir -p "$OUT"
LOG="$OUT/log.txt"; : > "$LOG"
adb root > /dev/null 2>&1; sleep 3
adb shell svc power stayon true
adb shell settings put global hide_error_dialogs 1
# The screen as XML; empty while the app never goes idle (a running scan redraws all the time).
dump() {
  adb shell rm -f /sdcard/ui.xml; : > /tmp/ui.xml
  for attempt in 1 2 3; do
    if adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; then adb exec-out cat /sdcard/ui.xml > /tmp/ui.xml; return 0; fi
    sleep 2
  done
  return 1
}
# Waits up to about 8 minutes for a screen that can be read: a scan the app starts on its own runs to its end first.
settle() {
  for k in $(seq 1 40); do dump && grep -q '<node' /tmp/ui.xml && return 0; sleep 5; done
  echo "FINDING: the screen never settled" | tee -a "$LOG"
}
# The centre of the first node by id, exact text, or text containing.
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
    if (mode == 'id' and rid and rid.group(1).endswith(':id/' + want)) or (mode == 'text' and text == want) \
            or (mode == 'has' and want in text):
        x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node).groups())
        if y2 > y1 and x2 > x1:
            print(f'{(x1 + x2) // 2} {(y1 + y2) // 2}'); sys.exit(0)
sys.exit(1)
PY
}
texts() {
  dump
  { echo "  $1:"; python3 - <<'PY'
import html, re
xml = open('/tmp/ui.xml', encoding='utf-8').read()
for t in re.findall(r' text="([^"]*)"', xml):
    t = html.unescape(t).strip()
    if t:
        print('    ' + t.replace('\n', ' / '))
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
shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "  screenshot $1" >> "$LOG"; texts "$1"; }
# A smaller picture for the walk through the menu.
small() {
  adb exec-out screencap -p > /tmp/s.png
  if command -v convert > /dev/null; then convert /tmp/s.png -resize 540x "$OUT/$1.jpg"; else cp /tmp/s.png "$OUT/$1.png"; fi
  echo "  screenshot $1" >> "$LOG"; texts "$1"
}
up() { adb shell input swipe 540 1900 540 900 500; sleep 2; }
# Back to the main screen: the menu button shows only there. A screen that cannot be read yet (a scan running) is
# waited for, not backed out of.
home() {
  for k in 1 2 3 4 5; do settle; center id menuButton > /dev/null && return 0; adb shell input keyevent 4; sleep 2; done
  echo "  could not get back to the main screen" | tee -a "$LOG"
}
# Menu, then the entry with this title, scrolling the menu down to it.
entry() {
  home
  tap id menuButton || return 1
  sleep 3
  for k in 1 2 3 4 5 6; do center text "$1" > /dev/null && { tap text "$1"; return $?; }; up; done
  echo "  could not find menu entry $1" | tee -a "$LOG"; return 1
}

# The locale lists Android gives the app's screens.
locales() { echo "  $1: $(adb shell dumpsys activity activities | grep -oE '\[[a-zA-Z_,-]+\]' | sort | uniq -c | tr -s ' ' | tr '\n' ';')" >> "$LOG"; }

sleep 30
echo "phone: $(adb shell getprop persist.sys.locale) $(adb shell settings get system system_locales)" >> "$LOG"
# As a new user finds it: no language set, so the app picks Hinglish itself on its first start (Languages.settle),
# which re-creates the screen. First the release now on GitHub, then this build.
curl -sSL -o /tmp/old.apk https://github.com/rohitrot738/Share_scan/releases/latest/download/ShareScan.apk
adb install /tmp/old.apk | tail -1 >> "$LOG"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 25
adb exec-out screencap -p > "$OUT/old-fresh.png"
echo "released app, fresh: $(adb shell cmd locale get-app-locales "$PKG")" >> "$LOG"
adb shell am force-stop "$PKG"
adb uninstall "$PKG" >> "$LOG"
adb install -r app.apk | tail -1 >> "$LOG"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
adb logcat -c
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 25
shot warning
echo "app locales after start: $(adb shell cmd locale get-app-locales "$PKG")" >> "$LOG"
locales "R8 build"
settle
texts warning-settled
tap text "बंद करें" || tap text "Close"
sleep 2
unstall
shot main

# App के बारे में: the genuine-copy line under the version, then its last buttons.
entry "App के बारे में"
sleep 3
shot about-top
for k in 1 2 3 4; do up; done
shot about
tap has "गोपनीयता नीति"
sleep 5
shot privacy-1
up; shot privacy-2
up; up; shot privacy-3
tap id sheetBack
sleep 3
for k in 1 2 3 4; do up; done
tap has "नियम और शर्तें"
sleep 5
shot terms-1
up; shot terms-2
for k in 1 2 3 4 5 6 7 8 9; do up; done
shot terms-end

# The rest of the menu, one screen each.
n=0
for title in "शुरुआती गाइड" "सूचनाएँ" "Paper Trading" "आज के Intraday" "Footprint और Order Flow" "Angel One live data" \
    "बड़े पैसे की चाल" "Trade log" "Track record" "सेक्टर की ताकत" "सेटिंग्स" "थीम" "Score कैसे बनता है"; do
  n=$((n + 1))
  entry "$title" && { sleep 5; unstall; small "menu-$n"; }
done

# A stock's detail from the list.
home
xy=$(center has "आज ·") && { adb shell input tap $xy; sleep 5; small detail; }

# The background jobs: WorkManager finds each worker by class name, so run every job the app has queued.
adb shell dumpsys jobscheduler > /tmp/jobs.txt
for id in $(grep -oE "JOB #u0a[0-9]+/[0-9]+: [0-9a-f]+ $PKG" /tmp/jobs.txt | sed -E 's#JOB \#u0a[0-9]+/([0-9]+):.*#\1#' | sort -u); do
  echo "  running job $id" >> "$LOG"
  adb shell cmd jobscheduler run -f "$PKG" "$id" >> "$LOG" 2>&1
done
sleep 20

adb logcat -d -b crash | tail -60 > "$OUT/crash.txt"
[ -s "$OUT/crash.txt" ] && echo "FINDING: crash log in crash.txt" | tee -a "$LOG"
adb logcat -d | grep -E "ClassNotFound|NoSuchMethod|NoSuchField|AbstractMethodError|IncompatibleClassChange|ExceptionInInitializer|Could not (create|instantiate)|WM-WorkerWrapper|FATAL" \
  > "$OUT/r8.txt"
[ -s "$OUT/r8.txt" ] && echo "FINDING: see r8.txt" | tee -a "$LOG"
exit 0
