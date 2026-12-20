#!/usr/bin/env bash
# Temporary: 🔍 उछाल की जाँच, 🚀 उछाल शुरू and the new setting on an emulator, from this branch's evening run
# (sambhavna.json) and a morning list made from that run's 18 Dec 15-minute bars (early-today.json, dated the
# emulator's day so the tab shows it). Removed before merging.
set -uo pipefail
PKG=com.rohit.share_scan
OUT=jump-shots
IN=.github/jump-shots
rm -rf "$OUT"; mkdir -p "$OUT"
LOG="$OUT/log.txt"; : > "$LOG"
adb root > /dev/null 2>&1; sleep 3
adb shell svc power stayon true
adb shell settings put global hide_error_dialogs 1
# The screen as XML; empty while the app never goes idle (a running scan redraws all the time).
dump() {
  adb shell rm -f /data/local/tmp/ui.xml; : > /tmp/ui.xml
  for attempt in 1 2 3; do
    adb shell uiautomator dump /data/local/tmp/ui.xml > /tmp/dump.out 2>&1
    if adb exec-out cat /data/local/tmp/ui.xml > /tmp/ui.xml 2>/dev/null && grep -q '<node' /tmp/ui.xml; then return 0; fi
    echo "  dump failed: $(tr '\n' ' ' < /tmp/dump.out | cut -c1-200)" >> "$LOG"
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
down() { adb shell input swipe 540 900 540 1900 500; sleep 2; }
# Back to the main screen: the menu button shows only there.
home() {
  for k in 1 2 3 4 5; do settle; center id menuButton > /dev/null && return 0; adb shell input keyevent 4; sleep 2; done
  echo "  could not get back to the main screen" | tee -a "$LOG"
}
entry() {
  home
  tap id menuButton || return 1
  sleep 3
  for k in 1 2 3 4 5 6; do center text "$1" > /dev/null && { tap text "$1"; return $?; }; up; done
  echo "  could not find menu entry $1" | tee -a "$LOG"; return 1
}
close_warning() { dump; if grep -q 'बंद करें' /tmp/ui.xml; then tap text "बंद करें"; sleep 2; fi; unstall; }
push() {
  adb push "$1" "/data/local/tmp/$2" > /dev/null
  adb shell chmod 644 "/data/local/tmp/$2"
  adb shell run-as "$PKG" cp "/data/local/tmp/$2" "files/$2" \
    || adb shell "cat /data/local/tmp/$2 | run-as $PKG sh -c 'cat > files/$2'"
}

sleep 30
adb install -r app.apk | tail -1 >> "$LOG"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
adb shell cmd locale set-app-locales "$PKG" --locales hi-Latn 2>&1 | tr -d '\r' >> "$LOG"
# First start makes the app's folders; then the files go in and it starts again.
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 20
close_warning
echo "  app locales after first start: $(adb shell cmd locale get-app-locales "$PKG" 2>&1 | tr -d '\r')" >> "$LOG"
adb shell run-as "$PKG" cat shared_prefs/scan.xml 2>/dev/null | grep -i lang >> "$LOG"
adb shell am force-stop "$PKG"; sleep 2
adb shell cmd locale set-app-locales "$PKG" --locales hi-Latn 2>&1 | tr -d '\r' >> "$LOG"
echo "  app locales now: $(adb shell cmd locale get-app-locales "$PKG" 2>&1 | tr -d '\r')" >> "$LOG"
# The app's day is India's (MarketClock), whatever the emulator's zone.
DAY=$(TZ=Asia/Kolkata date +%F)
python3 - "$IN/early-today.json" "$DAY" > /tmp/early-today.json <<'PY'
import json, sys
o = json.load(open(sys.argv[1], encoding='utf-8'))
o['date'] = sys.argv[2]
print(json.dumps(o, ensure_ascii=False))
PY
adb shell run-as "$PKG" mkdir -p files
push "$IN/sambhavna.json" sambhavna.json
push /tmp/early-today.json early-today.json
adb shell run-as "$PKG" ls -l files >> "$LOG"
echo "emulator day $DAY" >> "$LOG"

echo "== the sheet" >> "$LOG"
adb shell am start -W -n "$PKG/.MainActivity" --ez sambhavna true > /dev/null; sleep 15
close_warning
shot sheet
tap has "उछाल की जाँच"; sleep 3
for k in 1 2 3 4 5 6; do shot "jumps-$k"; up; done
# Dragging the sheet back down closes it, so it is opened afresh for the 🚀 tab.
adb shell am force-stop "$PKG"; sleep 2
adb shell am start -W -n "$PKG/.MainActivity" --ez sambhavna true > /dev/null; sleep 15
close_warning
tap has "उछाल शुरू"; sleep 3
for k in 1 2 3 4; do shot "early-$k"; up; done

echo "== the setting" >> "$LOG"
adb shell am force-stop "$PKG"; sleep 2
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 15
close_warning
entry "स्कैन"; sleep 3
# Auto-scan is on by default, so the 🚀 switch under it is live; it is left as it is.
shot setting-0
for k in 1 2; do center id settingEarlyAlertsRow > /dev/null && break; up; done
shot setting
up
shot setting-2

adb logcat -d -b crash | tail -60 > "$OUT/crash.txt"
[ -s "$OUT/crash.txt" ] && echo "FINDING: crash log in crash.txt" | tee -a "$LOG"
exit 0
