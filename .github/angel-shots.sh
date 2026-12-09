#!/usr/bin/env bash
# Temporary: बाज़ार, the boards, a chart sheet and a detail without Angel One keys, on an emulator in market hours.
# Removed before merging.
set -uo pipefail
PKG=com.rohit.share_scan
OUT=angel-shots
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

echo "--- बाज़ार (no keys)" >> "$LOG"
adb shell am start -n "$PKG/.MarketActivity" > /dev/null
sleep 150; unstall
shot market
echo "  time: $(textof asOf)" >> "$LOG"
sleep 65
echo "  time a round later: $(textof asOf)" >> "$LOG"
shot market-later

echo "--- Order Block" >> "$LOG"
tap id switchBoards
sleep 60; unstall
shot boards
echo "  time: $(textof asOf)" >> "$LOG"
if b=$(find_node id bullishList bounds); then
  read -r x1 y1 x2 y2 <<< "$b"
  adb shell input tap $(( (x1 + x2) / 2 )) $(( y1 + 60 ))
  sleep 20
  echo "  chart sheet: $(textof symbol) $(textof price) at $(textof asOf)" >> "$LOG"
  shot chart-sheet
  adb shell input keyevent 4; sleep 3
fi
adb shell input keyevent 4; sleep 2
adb shell input keyevent 4; sleep 3

echo "--- detail" >> "$LOG"
adb shell am start -n "$PKG/.MainActivity" > /dev/null; sleep 5; unstall
if b=$(find_node id results bounds); then
  read -r x1 y1 x2 y2 <<< "$b"
  adb shell input tap $(( (x1 + x2) / 2 )) $(( y1 + 120 ))
  sleep 25
  echo "  detail: $(textof detailPrice) / $(textof detailChange)" >> "$LOG"
  shot detail
fi

adb logcat -d -s AngelFeed:* | tail -20 > "$OUT/angel-log.txt"
[ -s "$OUT/angel-log.txt" ] && echo "FINDING: AngelFeed logged without keys" | tee -a "$LOG"
adb logcat -d -b crash | tail -40 > "$OUT/crash.txt"
[ -s "$OUT/crash.txt" ] && echo "FINDING: crash log in crash.txt" | tee -a "$LOG"
exit 0
