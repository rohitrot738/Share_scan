#!/usr/bin/env bash
# Temporary: live prices on an emulator whose clock is set inside market hours (Friday 4 Dec 2026, 15:10 IST): the
# list's "LIVE" line and card prices after a scan, the detail's live time, its "आज" and "3 महीने" charts and the
# Order Flow tab, the app's own network bytes on the list, on the detail and in the background (Home), dropped frames
# while scrolling, and any hang or crash. Pictures for the guide (second run: the live time on its own line under the
# change, so the symbol keeps its room; fourth run: the list asks Yahoo's spark, ten shares a request). Removed before merging.
set -uo pipefail
PKG=com.rohit.share_scan
OUT=live-check
mkdir -p "$OUT"
rm -rf "$OUT"/*.png "$OUT"/anr-* "$OUT/other-anr"
LOG="$OUT/log.txt"
: > "$LOG"
adb root > /dev/null 2>&1; sleep 3
adb shell svc power stayon true

dump() {
  adb shell rm -f /sdcard/ui.xml
  : > /tmp/ui.xml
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
        if y2 > y1:
            print((x1 + x2) // 2, (y1 + y2) // 2)
            sys.exit(0)
sys.exit(1)
PY
}
# The device's load now: is the whole emulator starved, or only the app stuck?
load() { echo "  load $(adb shell cat /proc/loadavg | tr -d '\r') · $(adb shell date -u +%H:%M:%S | tr -d '\r') UTC" >> "$LOG"; }
# Evidence for an "isn't responding" box: Android's own trace of the stuck process (its main thread comes first), the
# app's own note (HangWatch), the busiest processes and the log just before.
evidence() {
  local d="$OUT/anr-$(date +%s)-$1"
  mkdir -p "$d"
  adb exec-out screencap -p > "$d/screen.png"
  adb shell cat /proc/loadavg > "$d/load.txt" 2>&1
  adb shell top -b -n 1 -m 15 >> "$d/load.txt" 2>&1
  adb shell cat "/data/data/$PKG/files/last_hang.txt" > "$d/last_hang.txt" 2>&1
  adb shell ls -lt /data/anr/ > "$d/anr-files.txt" 2>&1
  local f; f=$(adb shell 'ls -t /data/anr/ | head -1' | tr -d '\r')
  [ -n "$f" ] && adb shell "cat /data/anr/$f" | head -400 > "$d/trace-head.txt" 2>&1
  adb logcat -d -t 600 > "$d/logcat.txt" 2>&1
  echo "  evidence in $d" >> "$LOG"
}
# Other apps' "isn't responding" boxes (the emulator's launcher) are waited out; the app's own is a finding.
unstall() {
  for k in 1 2 3; do
    dump
    grep -q "t responding" /tmp/ui.xml || return 0
    if grep -q "Share Scan isn" /tmp/ui.xml; then
      echo "FINDING: Share Scan isn't responding" | tee -a "$LOG"
      evidence app
    else
      echo "  another app isn't responding: $(grep -o '[A-Za-z ]* isn&apos;t responding' /tmp/ui.xml | head -1)" >> "$LOG"
      [ -d "$OUT/other-anr" ] || { evidence other; mv "$(ls -dt "$OUT"/anr-*-other | head -1)" "$OUT/other-anr"; }
    fi
    local xy; xy=$(center text "Wait") && adb shell input tap $xy
    sleep 3
  done
}
tap() { unstall; local xy; xy=$(center "$@") && adb shell input tap $xy && echo "tapped $2" >> "$LOG" || echo "could not find $2" | tee -a "$LOG"; }
texts() { unstall; dump; python3 - <<'PY'
import html, re
xml = open('/tmp/ui.xml', encoding='utf-8').read()
for m in re.finditer(r' text="([^"]*)"', xml):
    t = html.unescape(m.group(1)).strip()
    if t:
        print("  | " + t.replace("\n", " ")[:160])
PY
}
# The cards on the screen: symbol, price and today's move, in order.
cards() { unstall; dump; python3 - <<'PY'
import html, re
xml = open('/tmp/ui.xml', encoding='utf-8').read()
row = {}
for n in re.finditer(r'<node [^>]*>', xml):
    node = n.group(0)
    rid = re.search(r'resource-id="[^"]*:id/([^"]*)"', node)
    t = re.search(r' text="([^"]*)"', node)
    if not rid or not t:
        continue
    key, text = rid.group(1), html.unescape(t.group(1)).strip()
    if key == 'symbol':
        row = {'symbol': text}
    elif key in ('price', 'change') and row:
        row[key] = text
        if 'price' in row and 'change' in row:
            print(f"  card {row['symbol']}: {row['price']} · {row['change']}")
            row = {}
PY
}
shot() { sleep 2; unstall; adb exec-out screencap -p > "$OUT/$1.png"; echo "shot $1" >> "$LOG"; }
step() { echo "=== $1" | tee -a "$LOG"; }
crashes() { local c; c=$(adb logcat -b crash -d 2>&1 | grep -v '^--------- beginning'); [ -n "$c" ] && { echo "CRASH:" >> "$LOG"; echo "$c" | head -40 >> "$LOG"; }; adb logcat -b crash -c; }
# The app's own bytes over the network since boot (received + sent), from Android's per-app counts.
UID_APP=""
appbytes() {
  adb shell dumpsys netstats --poll > /dev/null 2>&1
  adb shell dumpsys netstats --uid > /tmp/netstats.txt 2>/dev/null
  python3 - "$UID_APP" <<'PY'
import re, sys
uid = sys.argv[1]
total = 0
mine = False
for line in open('/tmp/netstats.txt', encoding='utf-8', errors='replace'):
    key = re.search(r'\buid=(-?\d+)\s+set=\S+\s+tag=(0x[0-9a-f]+)', line)
    if key:
        mine = key.group(1) == uid and key.group(2) == '0x0'
        continue
    if mine:
        rb = re.search(r'\brb=(\d+)', line)
        tb = re.search(r'\btb=(\d+)', line)
        if rb:
            total += int(rb.group(1)) + (int(tb.group(1)) if tb else 0)
print(total)
PY
}
kb() { echo $(( ($2 - $1) / 1024 )); }

sleep 30
unstall
step "the clock: Friday 4 Dec 2026, 15:10 IST (09:40 UTC), inside market hours"
adb shell settings put global auto_time 0
adb shell settings put global auto_time_zone 0
adb shell date -u 120409402026.00 >> "$LOG" 2>&1
echo "  device clock now: $(adb shell date -u | tr -d '\r') (UTC)" | tee -a "$LOG"
adb install -r app-debug.apk | tail -1 >> "$LOG"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
UID_APP=$(adb shell cmd package list packages -U "$PKG" | tr -d '\r' | sed -n 's/.*uid:\([0-9]*\).*/\1/p')
echo "  app uid: $UID_APP" >> "$LOG"
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 15
unstall
shot 00-start

step "a scan"
tap id startButton
done_scan=0
for i in $(seq 1 120); do
  sleep 10
  unstall
  if center text "दोबारा स्कैन करें" > /dev/null; then echo "  scan done after ~$((i * 10))s" >> "$LOG"; done_scan=1; break; fi
  if [ $((i % 6)) -eq 0 ]; then
    load
    python3 - >> "$LOG" <<'PY'
import html, re
xml = open('/tmp/ui.xml', encoding='utf-8').read()
for t in re.findall(r' text="([^"]*stocks[^"]*)"', xml)[:1]:
    print("    progress: " + html.unescape(t))
PY
  fi
done
load
if [ "$done_scan" = 0 ]; then
  echo "  the scan did not finish in 20 minutes" | tee -a "$LOG"
  shot 00-scan-stuck
  texts | head -30 >> "$LOG"
fi
crashes

step "the list: first live round (within 30 s of the scan), then a minute later"
sleep 40
texts | grep -E "LIVE|लाइव|बाज़ार" >> "$LOG"
cards | head -8 >> "$LOG"
a=$(appbytes)
sleep 60
echo "  a minute later:" >> "$LOG"
texts | grep -E "LIVE|लाइव|बाज़ार" >> "$LOG"
cards | head -8 >> "$LOG"
b=$(appbytes)
echo "  DATA on the list: $(kb "$a" "$b") KB in 60 s" | tee -a "$LOG"
shot 01-list
crashes

step "scrolling the list while live runs"
adb shell dumpsys gfxinfo "$PKG" reset > /dev/null
adb logcat -c
for k in 1 2 3 4; do adb shell input swipe 540 1800 540 700 300; sleep 1; done
for k in 1 2 3 4; do adb shell input swipe 540 700 540 1800 300; sleep 1; done
sleep 35
for k in 1 2; do adb shell input swipe 540 1800 540 700 300; sleep 1; done
for k in 1 2 3; do adb shell input swipe 540 600 540 2000 250; sleep 1; done
adb shell dumpsys gfxinfo "$PKG" | grep -E "Total frames rendered|Janky frames:" | sed 's/^/  /' >> "$LOG"
echo "  'Skipped frames' lines: $(adb logcat -d | grep -cE 'Skipped [0-9]+ frames')" >> "$LOG"
crashes

step "a share's detail: live time, today's chart"
tap id symbol
sleep 10
texts | head -14 >> "$LOG"
shot 02-detail-top
adb shell input swipe 540 1700 540 1150 500; sleep 3
shot 03-detail-chart
texts | grep -E "LIVE|लाइव|आज|3 महीने|पिछला बंद|Prev close" >> "$LOG"
c=$(appbytes)
sleep 60
d=$(appbytes)
echo "  DATA on the detail: $(kb "$c" "$d") KB in 60 s" | tee -a "$LOG"
texts | grep -E "LIVE|लाइव" >> "$LOG"
crashes

step "3 months, then today again"
tap text "3 महीने"
shot 04-months
tap text "आज"
shot 05-today-again
crashes

step "Order Flow tab, refreshed each minute"
tap text "Order Flow"
sleep 12
shot 06-flow
texts | grep -E "candle|अनुमान|Delta|POC" | head -8 >> "$LOG"
sleep 65
texts | grep -E "candle|अनुमान" | head -4 >> "$LOG"
crashes

step "Home: nothing live in the background"
adb shell input keyevent KEYCODE_BACK; sleep 2
adb shell input keyevent KEYCODE_BACK; sleep 2
adb shell input keyevent KEYCODE_HOME; sleep 5
e=$(appbytes)
sleep 120
f=$(appbytes)
echo "  DATA in the background: $(kb "$e" "$f") KB in 120 s ($((f - e)) bytes)" | tee -a "$LOG"

step "back to the app: live again"
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 40
texts | grep -E "LIVE|लाइव|बाज़ार" >> "$LOG"
crashes

step "the app's own hang note (should be none)"
adb shell cat "/data/data/$PKG/files/last_hang.txt" >> "$LOG" 2>&1 || true
echo >> "$LOG"
echo "  'Share Scan isn't responding' findings: $(grep -c 'FINDING' "$LOG")" >> "$LOG"
adb shell dumpsys activity exit-info "$PKG" | grep -E "reason=|description=|timestamp=" | head -9 | sed 's/^/  exit-info: /' >> "$LOG"
echo "done" | tee -a "$LOG"
