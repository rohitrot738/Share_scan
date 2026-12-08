#!/usr/bin/env bash
# Temporary: the Angel One screens on an emulator. Sends no login to Angel One: the one form submit below has a TOTP
# key that is not Base32, which the app turns down before any request. Removed before merging.
set -uo pipefail
PKG=com.rohit.share_scan
OUT=angel-shots
rm -rf "$OUT"; mkdir -p "$OUT"
LOG="$OUT/log.txt"; : > "$LOG"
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
            print((x1 + x2) // 2, (y1 + y2) // 2); sys.exit(0)
sys.exit(1)
PY
}
texts() { dump; python3 - <<'PY'
import html, re
xml = open('/tmp/ui.xml', encoding='utf-8').read()
for t in re.findall(r' text="([^"]+)"', xml):
    print('    ' + html.unescape(t))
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
shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "  screenshot $1" >> "$LOG"; }
# Scrolls the open sheet up until [text] shows, at most 8 swipes.
seek() { for i in $(seq 1 8); do center "$1" "$2" > /dev/null && return 0; adb shell input swipe 540 1900 540 1100 400; sleep 1; done; return 1; }
crashed() { adb logcat -d -b crash | tail -40 > "$OUT/crash.txt"; [ -s "$OUT/crash.txt" ] && echo "FINDING: crash log in crash.txt" | tee -a "$LOG"; }

sleep 30
for k in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $k 0; done
adb install -r app.apk | tail -1 >> "$LOG"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
adb shell cmd locale set-app-locales "$PKG" --locales hi-Latn
adb logcat -c
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 15
unstall

echo "--- Menu → Angel One live data" >> "$LOG"
tap id menuButton; sleep 3
seek text "Angel One live data" && { sleep 1; shot menu; }
tap text "Angel One live data"; sleep 3
shot angel-one
texts >> "$LOG"

echo "--- an empty submit, then a TOTP key that is not Base32 (both turned down on the phone)" >> "$LOG"
tap id angelAdd; sleep 2; shot angel-empty
for f in angelApiKey:demo angelClientCode:A1 angelPin:1234 angelTotpKey:123; do
  tap id "${f%%:*}"; sleep 1; adb shell input text "${f#*:}"; sleep 1
done
adb shell input keyevent KEYCODE_BACK; sleep 1
tap id angelAdd; sleep 2; shot angel-bad-totp
dump; grep -o 'text="[^"]*TOTP[^"]*"' /tmp/ui.xml | head -3 >> "$LOG"
adb shell input keyevent KEYCODE_BACK; sleep 2
adb shell input keyevent KEYCODE_BACK; sleep 2

echo "--- Menu → Footprint और Order Flow buttons" >> "$LOG"
tap id menuButton; sleep 3
seek text "Footprint और Order Flow"; tap text "Footprint और Order Flow"; sleep 3
shot orderflow-sheet
tap has "Scanner"; sleep 2; shot orderflow-sheet-scanner
adb shell input keyevent KEYCODE_BACK; sleep 2

echo "--- a scan, then the first NSE share's Order Flow tab" >> "$LOG"
center id startButton > /dev/null && tap id startButton
start=$(date +%s)
while [ $(( $(date +%s) - start )) -lt 2700 ]; do
  sleep 15; unstall
  { center text "दोबारा स्कैन करें" > /dev/null || center text "Scan again" > /dev/null; } && { echo "  scan done after ~$(( $(date +%s) - start ))s" >> "$LOG"; break; }
done
for i in 1 2 3 4 5 6; do
  tap id symbol || break; sleep 4
  if center text "Order Flow" > /dev/null; then
    tap text "Order Flow"; sleep 25; shot detail-orderflow
    texts | head -20 >> "$LOG"
    adb shell input swipe 540 1700 540 900 400; sleep 2; shot detail-orderflow-2
    break
  fi
  adb shell input keyevent KEYCODE_BACK; sleep 2
  adb shell input swipe 540 1600 540 1200 300; sleep 2
done
crashed
