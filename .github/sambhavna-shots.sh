#!/usr/bin/env bash
# Temporary: 🎯 संभावना on an emulator from a real evening file (.github/sambhavna-shots.json): the chip, the sheet and
# every tab (held ones marked ⚠), a card's 🎯 line in the list and a held name's card without one. Removed before merging.
set -uo pipefail
PKG=com.rohit.share_scan
OUT=sambhavna-shots
FILE=.github/sambhavna-shots.json
rm -rf "$OUT"; mkdir -p "$OUT"
LOG="$OUT/log.txt"; : > "$LOG"
cp "$FILE" "$OUT/sambhavna.json"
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
# Every text on screen, one per line, into the log under [1].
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
up() { adb shell input swipe 540 1700 540 900 500; sleep 2; }
down() { adb shell input swipe 540 900 540 1700 500; sleep 2; }
# What the file names: the first name of a shown target, the first of a held one, and every tab's label (held ones
# marked ⚠) with the tab the sheet opens on first.
read -r SYM HELD < <(python3 - "$FILE" <<'PY'
import json, sys
book = json.load(open(sys.argv[1], encoding='utf-8'))
order = ['spike1', 'spike5', 'day', 'swing', 'month']
tabs = sorted((t for t in book['targets'] if t.get('check')), key=lambda t: order.index(t['id']))
shown = [p['symbol'] for t in tabs if t.get('hidden') is None for p in t['picks']]
held = [p['symbol'] for t in tabs if t.get('hidden') is not None for p in t['picks'] if p['symbol'] not in shown]
print(shown[0] if shown else '-', held[0] if held else '-')
PY
)
mapfile -t TABS < <(python3 - "$FILE" <<'PY'
import json, re, sys
book = json.load(open(sys.argv[1], encoding='utf-8'))
xml = open('app/src/main/res/values/strings_sambhavna.xml', encoding='utf-8').read()
order = ['spike1', 'spike5', 'day', 'swing', 'month']
tabs = sorted((t for t in book['targets'] if t.get('check')), key=lambda t: order.index(t['id']))
opening = next((t for t in tabs if t.get('hidden') is None), tabs[0] if tabs else None)
for t in ([opening] if opening else []) + [t for t in tabs if t is not opening]:
    name = re.search(r'name="sambhavna_tab_%s"[^>]*>([^<]*)<' % t['id'], xml).group(1)
    print(('⚠ ' if t.get('hidden') is not None else '') + name)
PY
)
echo "file: session $(python3 -c "import json;print(json.load(open('$FILE'))['session'])"), first name $SYM, first held name $HELD, tabs: ${TABS[*]}" >> "$LOG"

sleep 30
adb install -r app.apk | tail -1 >> "$LOG"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
adb shell cmd locale set-app-locales "$PKG" --locales hi-Latn
# The evening's file, where the app keeps it, before the app first reads it.
adb push "$FILE" /data/local/tmp/sambhavna.json > /dev/null
adb shell chmod 644 /data/local/tmp/sambhavna.json
adb shell run-as "$PKG" mkdir -p files
adb shell run-as "$PKG" cp /data/local/tmp/sambhavna.json files/sambhavna.json \
  || adb shell "cat /data/local/tmp/sambhavna.json | run-as $PKG sh -c 'cat > files/sambhavna.json'"
adb shell run-as "$PKG" ls -l files >> "$LOG"
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 15
unstall
center id startButton > /dev/null && tap id startButton
start=$(date +%s)
while [ $(( $(date +%s) - start )) -lt 3600 ]; do
  sleep 15; unstall
  { center text "दोबारा स्कैन करें" > /dev/null || center text "Scan again" > /dev/null; } && { echo "  scan done after ~$(( $(date +%s) - start ))s" >> "$LOG"; break; }
done
sleep 20; unstall
shot main
# The chip row scrolls sideways (off-screen chips are not in the dump): swipe it by the Order Block chip.
for k in 1 2 3; do
  center id modeSambhavna > /dev/null && break
  if b=$(find_node text "Order Block" bounds); then
    read -r x1 y1 x2 y2 <<< "$b"; adb shell input swipe 1000 $(( (y1 + y2) / 2 )) 150 $(( (y1 + y2) / 2 )) 600; sleep 2
  fi
done
shot chips

# A named share's card in the list, through the search.
if [ "$SYM" != "-" ]; then
  tap id searchButton && sleep 2 && adb shell input text "$SYM" && sleep 4
  adb shell input keyevent 4; sleep 2
  shot list-card
  center id searchClose > /dev/null && tap id searchClose; sleep 2
fi
# A held target's name: its card must carry no 🎯 line.
if [ "$HELD" != "-" ]; then
  tap id searchButton && sleep 2 && adb shell input text "$HELD" && sleep 4
  adb shell input keyevent 4; sleep 2
  shot held-card
  center id searchClose > /dev/null && tap id searchClose; sleep 2
fi

# Back until the main screen's menu button shows (a swipe down would close a sheet, so never scroll back up).
home() {
  for k in 1 2 3 4; do center id menuButton > /dev/null && return 0; adb shell input keyevent 4; sleep 2; done
  adb shell am start -n "$PKG/.MainActivity" > /dev/null; sleep 4
}
opensheet() { adb shell am start -n "$PKG/.MainActivity" --ez sambhavna true > /dev/null; sleep 6; unstall; }

# The sheet, through the chip.
tap id modeSambhavna || opensheet
sleep 6; unstall
shot sheet-1
up; shot sheet-2
up; shot sheet-3
up; shot sheet-4
i=0
for t in "${TABS[@]}"; do
  i=$((i + 1)); [ "$i" -eq 1 ] && continue
  home; opensheet
  tap text "$t" || continue
  sleep 3; shot "tab-$i"
  up; shot "tab-$i-2"
done

home
adb logcat -d -b crash | tail -40 > "$OUT/crash.txt"
[ -s "$OUT/crash.txt" ] && echo "FINDING: crash log in crash.txt" | tee -a "$LOG"
exit 0
