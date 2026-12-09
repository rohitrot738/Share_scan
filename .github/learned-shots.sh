#!/usr/bin/env bash
# Temporary: the same stock's card and trade window before (main) and after (this branch), on an emulator; the learner still works, unseen.
# Removed before merging.
set -uo pipefail
PKG=com.rohit.share_scan
OUT=learned-shots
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
# The centre (or, with "bounds", the bounds) of the first node by id, exact text, or text containing.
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
    text = html.unescape(t.group(1)) if t else ''
    if (mode == 'id' and rid and rid.group(1).endswith(':id/' + want)) or (mode == 'text' and text == want) \
            or (mode == 'has' and want in text):
        x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node).groups())
        if y2 > y1 and x2 > x1:
            print(f'{x1} {y1} {x2} {y2}' if what == 'bounds' else f'{(x1 + x2) // 2} {(y1 + y2) // 2}'); sys.exit(0)
sys.exit(1)
PY
}
center() { find_node "$1" "$2"; }
# Every text on screen that comes from the old learner, one per line.
learned_texts() {
  dump
  python3 - <<'PY'
import html, re
xml = open('/tmp/ui.xml', encoding='utf-8').read()
for t in re.findall(r' text="([^"]*)"', xml):
    t = html.unescape(t)
    if any(w in t for w in ('सीखा', 'सीखी', 'सीखे', 'तेज़ी setup', 'Learned', 'learned')):
        print(t)
PY
}
# The symbol of the card whose learned line is on screen (the nearest symbol above the line); exit 1 without one.
learned_symbol() {
  dump
  python3 - <<'PY'
import html, re, sys
xml = open('/tmp/ui.xml', encoding='utf-8').read()
symbols, lines = [], []
for n in re.finditer(r'<node [^>]*>', xml):
    node = n.group(0)
    rid = re.search(r'resource-id="([^"]*)"', node)
    t = re.search(r' text="([^"]*)"', node)
    text = html.unescape(t.group(1)) if t else ''
    x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node).groups())
    if rid and rid.group(1).endswith(':id/symbol') and text:
        symbols.append((y1, text))
    if rid and rid.group(1).endswith(':id/setupLine') and ('सीखा' in text or 'तेज़ी setup' in text):
        lines.append(y1)
    if rid and rid.group(1).endswith(':id/mistakeLine') and text:
        lines.append(y1)
for y in lines:
    above = [s for s in symbols if s[0] < y]
    if above and y < 2000:
        print(max(above)[1]); sys.exit(0)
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
shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "  screenshot $1" >> "$LOG"; }
up() { adb shell input swipe 540 1700 540 900 500; sleep 2; }
# The stock's trade window, scrolled to its plan, then a screenshot and the learner's words on it.
trade_window() {
  adb shell am start -n "$PKG/.MainActivity" --es symbol "$SYM" > /dev/null
  sleep 12; unstall
  for k in 1 2 3; do center id detailChart > /dev/null && break; up; done
  tap id detailChart || return 1
  sleep 8; unstall
  # Small steps, so the plan's first line stops in the upper half rather than scrolling past.
  for k in $(seq 1 40); do
    if b=$(find_node id detailPlanRule bounds); then
      read -r x1 y1 x2 y2 <<< "$b"
      [ "$y1" -lt 1000 ] && { echo "  plan rule at y=$y1 after $k checks" >> "$LOG"; break; }
    fi
    adb shell input swipe 540 1600 540 1200 400; sleep 1.5
  done
  shot "$1-trade"
  { echo "  $1 trade window, learner's words:"; learned_texts | sed 's/^/    /'; } >> "$LOG"
  adb shell input swipe 540 1600 540 1000 500; sleep 2
  shot "$1-trade-2"
  { echo "  $1 trade window lower, learner's words:"; learned_texts | sed 's/^/    /'; } >> "$LOG"
  adb shell input keyevent 4; sleep 2; adb shell input keyevent 4; sleep 3
}

sleep 30
echo "--- before (main)" >> "$LOG"
adb install -r before.apk | tail -1 >> "$LOG"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
adb shell cmd locale set-app-locales "$PKG" --locales hi-Latn
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 15
unstall
center id startButton > /dev/null && tap id startButton
start=$(date +%s)
while [ $(( $(date +%s) - start )) -lt 3600 ]; do
  sleep 15; unstall
  { center text "दोबारा स्कैन करें" > /dev/null || center text "Scan again" > /dev/null; } && { echo "  scan done after ~$(( $(date +%s) - start ))s" >> "$LOG"; break; }
done
sleep 20; unstall
shot before-list
SYM=""
for k in $(seq 0 40); do
  if SYM=$(learned_symbol); then echo "  learned line on $SYM after $k swipes" >> "$LOG"; break; fi
  SYM=""; up
done
if [ -z "$SYM" ]; then echo "FINDING: no card with a learned line in the first 40 screens" | tee -a "$LOG"; exit 0; fi
shot before-card
{ echo "  before card, learner's words:"; learned_texts | sed 's/^/    /'; } >> "$LOG"
trade_window before

echo "--- after (this branch), over the same install and scan" >> "$LOG"
adb install -r after.apk | tail -1 >> "$LOG"
adb shell am force-stop "$PKG"
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 20
unstall
shot after-list
for k in $(seq 0 60); do
  center text "$SYM" > /dev/null && { echo "  $SYM found after $k swipes" >> "$LOG"; break; }
  up
done
shot after-card
{ echo "  after card, learner's words:"; learned_texts | sed 's/^/    /'; } >> "$LOG"
trade_window after
grep -A20 "^  after" "$LOG" | grep -q "^    " && echo "FINDING: the learner's words still show after" | tee -a "$LOG"
adb logcat -d -b crash | tail -40 > "$OUT/crash.txt"
[ -s "$OUT/crash.txt" ] && echo "FINDING: crash log in crash.txt" | tee -a "$LOG"
exit 0
