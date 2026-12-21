#!/usr/bin/env bash
# Temporary: on an emulator, the Menu in four parts (15 entries), रूप-रंग and its four sheets with ← back to it and
# then to the Menu, a theme picked from there, and App के बारे में with Update देखें and App शेयर करें. Removed before merging.
set -uo pipefail
PKG=com.rohit.share_scan
OUT=menu-shots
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
# Every node on screen as "x y id|text" lines (centre, the id's last part, its text).
nodes() {
  dump
  python3 - <<'PY'
import html, re
xml = open('/tmp/ui.xml', encoding='utf-8').read()
for n in re.finditer(r'<node [^>]*>', xml):
    node = n.group(0)
    rid = re.search(r'resource-id="(?:[^"]*:id/)?([^"]*)"', node)
    t = re.search(r' text="([^"]*)"', node)
    x1, y1, x2, y2 = map(int, re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', node).groups())
    if y2 > y1 and x2 > x1:
        text = html.unescape(t.group(1)).replace('\n', ' / ') if t else ''
        print(f'{(x1 + x2) // 2} {(y1 + y2) // 2} {rid.group(1) if rid else ""}|{text}')
PY
}
# The centre of the first node by id ("id X") or exact text ("text X").
center() { nodes | python3 -c "
import sys
mode, want = sys.argv[1], sys.argv[2]
for line in sys.stdin:
    x, y, rest = line.rstrip('\n').split(' ', 2)
    rid, text = rest.split('|', 1)
    if (mode == 'id' and rid == want) or (mode == 'text' and text.upper() == want.upper()):
        print(x, y); sys.exit(0)
sys.exit(1)" "$1" "$2"; }
textsof() { nodes | python3 -c "
import sys
for line in sys.stdin:
    rid, text = line.rstrip('\n').split(' ', 2)[2].split('|', 1)
    if rid == sys.argv[1]: print(text)" "$1"; }
texts() { { echo "  $1:"; nodes | sed -E 's/^[0-9]+ [0-9]+ [^|]*\|//' | grep -v '^$' | sed 's/^/    /'; } >> "$LOG"; }
unstall() {
  for k in 1 2 3; do
    dump; grep -q "t responding" /tmp/ui.xml || return 0
    grep -q "Share Scan isn" /tmp/ui.xml && echo "FINDING: Share Scan isn't responding" | tee -a "$LOG"
    local xy; xy=$(center text "Close app") && adb shell input tap $xy || { xy=$(center text "Wait") && adb shell input tap $xy; }
    sleep 3
  done
}
tap() { unstall; local xy; xy=$(center "$@") && adb shell input tap $xy && echo "  tapped $2" >> "$LOG" || { echo "  could not find $2" | tee -a "$LOG"; return 1; }; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "  screenshot $1 at $(TZ=Asia/Kolkata date +%H:%M:%S) IST" >> "$LOG"; texts "$1"; }
pass() { echo "PASS: $1" | tee -a "$LOG"; }
finding() { echo "FINDING: $1" | tee -a "$LOG"; }
check() { if eval "$2"; then pass "$1"; else finding "$1"; fi; }
up() { adb shell input swipe 540 1900 540 700 700; sleep 2; }
down() { adb shell input swipe 540 900 540 2100 700; sleep 2; }
close_warning() { dump; if grep -q 'बंद करें' /tmp/ui.xml; then tap text "बंद करें"; sleep 2; fi; unstall; }
open_menu() { tap id menuButton; sleep 3; }
on_menu() { center id menuVersion > /dev/null || center text "शुरुआती गाइड" > /dev/null; }
on_look() { center text "रूप-रंग" > /dev/null && center text "थीम" > /dev/null && center text "भाषा और Font" > /dev/null; }
# Where the open sheet's top bar is, in pixels from the screen's top, written to $TOPS under [1]: every sheet the Menu
# leads to should sit at the same height as the Menu.
TOPS="$OUT/tops.txt"; : > "$TOPS"
top_of() {
  dump
  local t; t=$(python3 -c "
import re
xml = open('/tmp/ui.xml', encoding='utf-8').read()
m = re.search(r'resource-id=\"[^\"]*:id/sheetTopBar\"[^>]*bounds=\"\[\d+,(\d+)\]', xml)
print(m.group(1) if m else '-')")
  printf '%s\t%s\n' "$t" "$1" >> "$TOPS"; echo "  $1: sheet top $t" >> "$LOG"
}

sleep 30
adb install -r app.apk | tail -1 >> "$LOG"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
adb shell cmd locale set-app-locales "$PKG" --locales hi-Latn
adb logcat -c
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 20
close_warning
shot home

echo "--- the Menu, top to bottom" >> "$LOG"
open_menu
shot menu
top_of Menu
: > /tmp/menu.txt
for k in 1 2 3 4; do nodes >> /tmp/menu.txt; up; done
shot menu-end
nodes >> /tmp/menu.txt
python3 - /tmp/menu.txt >> "$LOG" <<'PY'
import sys
seen, groups = [], []
heads = ('शुरुआत', 'Scan और trading', 'बाज़ार का data', 'App')
for line in open(sys.argv[1], encoding='utf-8'):
    rid, text = line.rstrip('\n').split(' ', 2)[2].split('|', 1)
    if rid == 'menuTitle' and text not in seen: seen.append(text)
    head = next((h for h in heads if text.upper() == h.upper()), None)
    if rid == '' and head and head not in groups: groups.append(head)
want_groups = list(heads)
want = ['शुरुआती गाइड', 'अकाउंट', 'सूचनाएँ', 'स्कैन', 'आज के Intraday', 'Paper Trading', 'Trade log', 'Track record',
        'सेक्टर की ताकत', 'बड़े पैसे की चाल', 'Footprint और Order Flow', 'Angel One live data', 'सेटिंग्स', 'रूप-रंग',
        'App के बारे में']
gone = ['थीम', 'Background', 'Layout', 'भाषा और Font', 'Update देखें', 'App शेयर करें', 'Score कैसे बनता है']
print('  entries seen (%d): %s' % (len(seen), ' · '.join(seen)))
print('  parts seen: %s' % ' · '.join(groups))
print(('PASS' if groups == want_groups else 'FINDING') + ': the Menu has the four parts in order')
print(('PASS' if seen == want else 'FINDING') + ': the Menu has the 15 entries in order')
left = [g for g in gone if g in seen]
print(('PASS' if not left else 'FINDING') + ': no old entry is left in the Menu' + (' (%s)' % ', '.join(left) if left else ''))
PY
grep -q 'अभी:' /tmp/menu.txt && pass "रूप-रंग says the theme in use" || finding "रूप-रंग does not say the theme in use"
NOW_THEME=$(grep -o 'अभी: [^|]*$' /tmp/menu.txt | head -1 | sed 's/अभी: //')
echo "  theme now: $NOW_THEME" >> "$LOG"

echo "--- रूप-रंग" >> "$LOG"
tap text "रूप-रंग"; sleep 3
shot look
top_of रूप-रंग
check "रूप-रंग's font card shows its sample (अ Aa)" 'center text "अ Aa" > /dev/null'
check "रूप-रंग opened with its four rows" on_look
check "रूप-रंग has Background and Layout too" 'center text Background > /dev/null && center text Layout > /dev/null'
check "रूप-रंग has its ← button" 'center id sheetBack > /dev/null'

# [1] the row, [2] the title of the sheet it opens, [3] the shot's name, [4] "arrow" or "key" for how to go back.
sub() {
  tap text "$1"; sleep 3
  shot "$3"
  top_of "$1"
  check "$1 opened ($2)" "center text '$2' > /dev/null"
  if [ "$4" = arrow ]; then tap id sheetBack; else adb shell input keyevent 4; echo "  pressed Back" >> "$LOG"; fi
  sleep 3
  check "$1: ← ($4) came back to रूप-रंग" on_look
}
sub "भाषा और Font" "भाषा और Font" look-text arrow
sub "थीम" "थीम चुनें" look-theme key
sub "Background" "Background चुनें" look-background arrow
sub "Layout" "Layout चुनें" look-layout key

tap id sheetBack; sleep 3
check "← on रूप-रंग came back to the Menu" on_menu
shot menu-again
adb shell input keyevent 4; sleep 3

echo "--- a theme picked from रूप-रंग" >> "$LOG"
open_menu; for k in 1 2 3 4; do up; done
tap text "रूप-रंग"; sleep 3
tap text "थीम"; sleep 3
pick=$(textsof themeName | grep -vxF "$NOW_THEME" | head -1)
echo "  picking: $pick" >> "$LOG"
tap text "$pick"; sleep 8; unstall; close_warning
shot theme-picked
open_menu; for k in 1 2 3 4; do up; done
nodes > /tmp/menu2.txt
grep -q "अभी: $pick" /tmp/menu2.txt && pass "after the pick, रूप-रंग says अभी: $pick" || finding "after the pick, रूप-रंग does not say अभी: $pick"
shot menu-new-theme

echo "--- App के बारे में" >> "$LOG"
tap text "App के बारे में"; sleep 3
shot about
top_of "App के बारे में"
check "Update देखें and App शेयर करें show without scrolling" 'center id aboutUpdate > /dev/null && center id aboutShare > /dev/null'
# Its buttons sit below क्या नया है: scrolled to, a swipe at a time.
for k in 1 2 3 4 5 6; do center id aboutShare > /dev/null && break; up; done
shot about-buttons
check "App के बारे में has Update देखें" 'center id aboutUpdate > /dev/null'
check "App के बारे में has App शेयर करें" 'center id aboutShare > /dev/null'
tap id aboutUpdate; sleep 1
adb exec-out screencap -p > "$OUT/about-update.png"; echo "  screenshot about-update (the toast)" >> "$LOG"
sleep 4
check "Update देखें left App के बारे में open" 'center id aboutUpdate > /dev/null'
tap id aboutShare; sleep 4
shot share
dump; pkgs=$(grep -o 'package="[^"]*"' /tmp/ui.xml | sort -u | tr '\n' ' '); echo "  on screen: $pkgs" >> "$LOG"
echo "$pkgs" | grep -qE 'package="(com.android.intentresolver|android)"' && pass "App शेयर करें opened Android's share sheet" || finding "App शेयर करें opened no share sheet"
adb shell input keyevent 4; sleep 3
adb shell input keyevent 4; sleep 3

echo "--- one height" >> "$LOG"
python3 - "$TOPS" >> "$LOG" <<'PY'
import sys
rows = [l.split('\t', 1) for l in open(sys.argv[1], encoding='utf-8').read().splitlines() if l.strip()]
tops = {name: int(t) for t, name in rows if t.isdigit()}
missing = [name for t, name in rows if not t.isdigit()]
print('  tops: ' + ', '.join(f'{n} {t}' for n, t in tops.items()))
same = len(tops) >= 7 and max(tops.values()) - min(tops.values()) <= 4 and not missing
print(('PASS' if same else 'FINDING') + ': every sheet opens at the same height' + (f' (no top for {", ".join(missing)})' if missing else ''))
PY

echo "--- crashes" >> "$LOG"
adb logcat -d -b crash > "$OUT/crash.txt" 2>/dev/null
adb logcat -d | grep -E "AndroidRuntime|FATAL" > "$OUT/errors.txt" 2>/dev/null
[ -s "$OUT/crash.txt" ] && finding "a crash was logged" || pass "no crash"
for f in "$OUT"/*.png; do python3 -c "
import sys
from PIL import Image
im = Image.open(sys.argv[1]).convert('RGB'); w = 360
im.resize((w, round(im.height * w / im.width)), Image.LANCZOS).save(sys.argv[1][:-4] + '.jpg', quality=82)" "$f" 2>/dev/null; done
echo "done at $(TZ=Asia/Kolkata date +%H:%M:%S) IST" >> "$LOG"
