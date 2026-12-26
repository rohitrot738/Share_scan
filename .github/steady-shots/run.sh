#!/usr/bin/env bash
# Temporary: a scan the internet leaves (for good, and for a moment), and the bars shown while data is on its way.
# Removed before merging.
set -uo pipefail
PKG=com.rohit.share_scan
PART=$1
OUT=steady-shots/$PART
mkdir -p "$OUT"
LOG="$OUT/log.txt"; : > "$LOG"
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
stamp() { adb shell run-as "$PKG" stat -c %Y files/last_scan.gz 2>/dev/null | tr -d '\r'; }
# Waits for a scan kept after [1] (a stamp), up to [2] seconds.
kept_after() {
  local k; for k in $(seq 1 $(( $2 / 5 ))); do
    local s; s=$(stamp); [ -n "$s" ] && [ "$s" != "$1" ] && { echo "  kept a scan after $(( k * 5 )) s" >> "$LOG"; sleep 4; return 0; }
    sleep 5
  done
  echo "FINDING: no scan was kept within $2 s" | tee -a "$LOG"; return 1
}
rows() {
  adb exec-out run-as "$PKG" cat files/last_scan.gz > /tmp/scan.gz
  python3 - <<'PY' >> "$LOG"
import gzip, json
lines = gzip.open('/tmp/scan.gz', 'rt').read().splitlines()
head = json.loads(lines[0]); rows = [json.loads(l) for l in lines[1:]]
print('  kept scan: %d rows, %d without a chart, stopped=%s lost=%s' % (
    sum(not r.get('u') and not r.get('w') and r.get('p', 0) > 0 for r in rows), sum(1 for r in rows if r.get('u')), head.get('stopped'), head.get('lost', False)))
PY
}
online() { adb shell svc wifi enable; adb shell svc data enable; sleep 8; }
offline() { adb shell svc wifi disable; adb shell svc data disable; }
# Requests hang without an answer, as on a line that is up but dead.
hang() { adb shell iptables -I OUTPUT -p tcp --dport 443 -j DROP; adb shell ip6tables -I OUTPUT -p tcp --dport 443 -j DROP; }
unhang() { adb shell iptables -D OUTPUT -p tcp --dport 443 -j DROP; adb shell ip6tables -D OUTPUT -p tcp --dport 443 -j DROP; }

sleep 20
adb install -r app.apk | tail -1 >> "$LOG"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
printf '%s' '<?xml version="1.0" encoding="utf-8" standalone="yes" ?><map><string name="background">horizon</string></map>' > /tmp/scan.xml
adb push /tmp/scan.xml /data/local/tmp/scan.xml > /dev/null; adb shell chmod 644 /data/local/tmp/scan.xml
adb shell "run-as $PKG sh -c 'mkdir -p shared_prefs && cp /data/local/tmp/scan.xml shared_prefs/scan.xml'"
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 20
close_warning
shot 00-home

lost() {
  echo "== a whole scan" >> "$LOG"
  [ -n "$(stamp)" ] || { tap id horizonScan; kept_after "" 1200; }
  rows; shot 01-whole
  echo "== the internet goes in the middle of a scan and stays away" >> "$LOG"
  local was; was=$(stamp); tap id horizonScan; sleep 25
  offline; echo "  offline $(date +%T)" >> "$LOG"
  sleep 20; shot 02-waiting
  kept_after "$was" 150; rows; shot 03-lost
  tap id scanSummary || tap id scanLine; sleep 3; shot 04-lost-board; adb shell input keyevent 4; sleep 2
  adb shell am force-stop "$PKG"; sleep 4; adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 8; shot 05-opened-again
  adb shell dumpsys notification --noredact | grep -o 'android.title=String ([^)]*)' | sort -u >> "$LOG"
}
gap() {
  echo "== the internet goes for a moment only, in the first scan" >> "$LOG"
  [ -n "$(stamp)" ] || tap id horizonScan
  sleep 40; shot 01-before
  hang; echo "  hanging $(date +%T)" >> "$LOG"; sleep 30; shot 02-hanging; unhang; echo "  back $(date +%T)" >> "$LOG"
  sleep 30; shot 03-going-on
  kept_after "" 1200; rows; shot 04-done
}
look() {
  echo "== a list to look at: a first scan the internet cut" >> "$LOG"
  tap id horizonScan; sleep 45; offline; kept_after "" 150; rows; shot 01-first-lost; online
  echo "== the search box" >> "$LOG"
  tap id horizonSearch; sleep 3
  adb shell input text "aart"; sleep 2; shot 02-search
  for i in 1 2 3 4; do adb shell input keyevent 67; done; sleep 2; shot 03-search-empty
  for i in 1 2 3; do dump; grep -q 'id/searchField"' /tmp/ui.xml || break; adb shell input keyevent 4; sleep 2; done
  adb shell am start -n "$PKG/.MainActivity" > /dev/null; sleep 3; shot 04-search-closed
  echo "== data on its way" >> "$LOG"
  hang
  tap text AARTIPHARM || tap text AETHER; sleep 4; shot 10-share
  tap has "खबरें"; sleep 2; shot 11-news
  tap has "Order Flow"; sleep 2; shot 12-orderflow
  unhang; sleep 25; shot 13-orderflow-in
  tap has "खबरें"; sleep 2; shot 14-news-in
  adb shell am force-stop "$PKG"; adb shell run-as "$PKG" rm -f files/sambhavna.json
  hang
  adb shell am start -W -n "$PKG/.MainActivity" --ez sambhavna true > /dev/null; sleep 9
  shot 15-sambhavna
  unhang; sleep 25; shot 16-sambhavna-in
}
again() {
  echo "== a scan the internet cut, after the app is opened again" >> "$LOG"
  tap id horizonScan; sleep 45; offline; kept_after "" 150; rows; online
  adb shell am force-stop "$PKG"; sleep 4; adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 25; shot 01-opened-again
  tap id scanSummary; sleep 3; shot 02-board
}
share() {
  tap id horizonScan; sleep 30; offline; kept_after "" 150; online
  hang; tap text AETHER || tap text AARTIPHARM || tap text AARTIDRUGS; sleep 4
  tap has "Order Flow"; sleep 3; shot 01-orderflow; unhang; sleep 20; shot 02-orderflow-in
}
"$PART"
finish
