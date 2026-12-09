#!/usr/bin/env bash
# Temporary: the बाज़ार screen on an emulator in market hours (a scan, then बाज़ार twice a minute apart). Removed
# before merging.
set -uo pipefail
PKG=com.rohit.share_scan
OUT=bazaar-shots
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
# The text and bounds of the header's buyers/sellers line (the last dump).
flowtext() { python3 - <<'PY'
import html, re
xml = open('/tmp/ui.xml', encoding='utf-8').read()
for n in re.finditer(r'<node [^>]*>', xml):
    node = n.group(0)
    if re.search(r'resource-id="[^"]*:id/flow"', node):
        t = re.search(r' text="([^"]*)"', node); b = re.search(r'bounds="([^"]*)"', node)
        print('    flow: ' + repr(html.unescape(t.group(1)) if t else '') + ' ' + (b.group(1) if b else ''))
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
shot scan-end

echo "--- बाज़ार" >> "$LOG"
adb shell am start -n "$PKG/.MarketActivity" > /dev/null
sleep 150; unstall
dump; flowtext >> "$LOG"; shot market-1
sleep 75
dump; flowtext >> "$LOG"; shot market-2
adb logcat -d -b crash | tail -40 > "$OUT/crash.txt"
[ -s "$OUT/crash.txt" ] && echo "FINDING: crash log in crash.txt" | tee -a "$LOG"
exit 0
