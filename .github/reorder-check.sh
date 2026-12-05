#!/usr/bin/env bash
# Temporary: the ANR of 5 Dec 2026, 16:18 IST (the screen's thread in RecyclerView's OpReorderer while the long list
# took a re-ranked set of rows), with the released build (before) and this branch's (after). Two ways in: the
# Breakout/Support switch, which re-sorts the same shares, and a second scan after the close replacing the first.
# Removed before merging.
set -uo pipefail
PKG=com.rohit.share_scan
OUT=reorder-check/run2
rm -rf "$OUT"
mkdir -p "$OUT"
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
# Evidence for the app's "isn't responding" box: Android's trace of the stuck process (main thread first) and the log.
evidence() {
  local d="$OUT/anr-$(date +%s)-$1"
  mkdir -p "$d"
  adb exec-out screencap -p > "$d/screen.png"
  adb shell cat "/data/data/$PKG/files/last_hang.txt" > "$d/last_hang.txt" 2>&1
  local f; f=$(adb shell 'ls -t /data/anr/ | head -1' | tr -d '\r')
  [ -n "$f" ] && adb shell "cat /data/anr/$f" | head -120 > "$d/trace-head.txt" 2>&1
  adb logcat -d -t 300 > "$d/logcat.txt" 2>&1
  echo "  evidence in $d" >> "$LOG"
}
# Other apps' "isn't responding" boxes (the emulator's launcher) are waited out; the app's own is a finding.
unstall() {
  for k in 1 2 3; do
    dump
    grep -q "t responding" /tmp/ui.xml || return 0
    if grep -q "Share Scan isn" /tmp/ui.xml; then
      echo "FINDING: Share Scan isn't responding ($RUN)" | tee -a "$LOG"
      evidence "$RUN"
    else
      echo "  another app isn't responding" >> "$LOG"
    fi
    local xy; xy=$(center text "Wait") && adb shell input tap $xy
    sleep 3
  done
}
tap() { unstall; local xy; xy=$(center "$@") && adb shell input tap $xy && echo "  tapped $2" >> "$LOG" || echo "  could not find $2" | tee -a "$LOG"; }
# The first cards' symbols, to see the list re-ranked.
symbols() { dump; python3 - <<'PY'
import html, re
xml = open('/tmp/ui.xml', encoding='utf-8').read()
found = []
for n in re.finditer(r'<node [^>]*>', xml):
    node = n.group(0)
    if re.search(r'resource-id="[^"]*:id/symbol"', node):
        t = re.search(r' text="([^"]*)"', node)
        if t and t.group(1):
            found.append(html.unescape(t.group(1)))
print(" ".join(found[:6]) or "(none)")
PY
}
# Key presses the app must take, as a finger's would: a held screen thread turns them into "isn't responding".
poke() { adb shell input keyevent 59; }
# The app's own hang note (HangWatch) since the last look, then cleared.
note() {
  local n; n=$(adb shell cat "/data/data/$PKG/files/last_hang.txt" 2>/dev/null | tr -d '\r')
  if [ -n "$n" ]; then
    echo "  HANG NOTE:" >> "$LOG"; echo "$n" | sed -n '2,9p' | sed 's/^/    /' >> "$LOG"
  else
    echo "  hang note: none" >> "$LOG"
  fi
  adb shell rm -f "/data/data/$PKG/files/last_hang.txt"
}
frames() {
  local m; m=$(adb logcat -d | grep -oE 'Skipped [0-9]+ frames' | grep -oE '[0-9]+' | sort -n | tail -1)
  echo "  most frames skipped at once: ${m:-0}" >> "$LOG"
  adb logcat -c
}
watch() {
  local end=$(( $(date +%s) + $1 ))
  while [ "$(date +%s)" -lt "$end" ]; do poke; sleep 2; poke; sleep 2; poke; sleep 2; unstall; done
}

run() {
  RUN=$1
  echo "=== $RUN" | tee -a "$LOG"
  adb uninstall "$PKG" > /dev/null 2>&1
  adb shell date -u 120409402026.00 > /dev/null
  adb install -r "$RUN.apk" | tail -1 >> "$LOG"
  adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
  adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 15
  unstall
  center id startButton > /dev/null && tap id startButton
  local done1=0
  for i in $(seq 1 90); do
    sleep 10; unstall
    center text "दोबारा स्कैन करें" > /dev/null && { echo "  first scan (15:10 IST) done after ~$((i * 10))s" >> "$LOG"; done1=1; break; }
  done
  [ "$done1" = 1 ] || { echo "  the first scan did not finish" | tee -a "$LOG"; return; }
  echo "  top: $(symbols)" >> "$LOG"
  sleep 5; note; adb logcat -c

  echo "--- A: Support स्कैन (the same shares, another order)" >> "$LOG"
  tap text "Support स्कैन"
  watch 30
  echo "  top: $(symbols)" >> "$LOG"
  note; frames
  echo "--- A: back to Breakout स्कैन" >> "$LOG"
  tap text "Breakout स्कैन"
  watch 30
  echo "  top: $(symbols)" >> "$LOG"
  note; frames
  adb exec-out screencap -p > "$OUT/$RUN-a.png"

  echo "--- B: a second scan after the close (16:10 IST) replacing the first" >> "$LOG"
  adb shell date -u 120410402026.00 > /dev/null
  tap text "दोबारा स्कैन करें"
  sleep 10
  for i in $(seq 1 150); do
    poke; sleep 3; poke; sleep 3; unstall
    center text "दोबारा स्कैन करें" > /dev/null && { echo "  second scan done after ~$((10 + i * 6))s" >> "$LOG"; break; }
  done
  watch 40
  echo "  top: $(symbols)" >> "$LOG"
  note; frames
  adb exec-out screencap -p > "$OUT/$RUN-b.png"
  echo "  'isn't responding' boxes so far: $(grep -c FINDING "$LOG")" >> "$LOG"
}

# Second run: the same kept scan shown by both builds (an in-place upgrade keeps it), so a difference in the
# Support list's order would be the code's, not the data's.
support() {
  tap text "Support स्कैन"
  sleep 8
  echo "  Support top ($1): $(symbols)" >> "$LOG"
  adb exec-out screencap -p > "$OUT/$1-support.png"
  note; frames
  tap text "Breakout स्कैन"
  sleep 8
  echo "  Breakout top ($1): $(symbols)" >> "$LOG"
}
sleep 30
adb shell settings put global auto_time 0
adb shell settings put global auto_time_zone 0
RUN=boot; unstall
RUN=before
echo "=== before, one scan at 15:10 IST" | tee -a "$LOG"
adb shell date -u 120409402026.00 > /dev/null
adb install -r before.apk | tail -1 >> "$LOG"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 15
unstall
center id startButton > /dev/null && tap id startButton
for i in $(seq 1 90); do sleep 10; unstall; center text "दोबारा स्कैन करें" > /dev/null && { echo "  scan done after ~$((i * 10))s" >> "$LOG"; break; }; done
sleep 5; note; adb logcat -c
support before
echo "=== after: the same app data, upgraded in place" | tee -a "$LOG"
RUN=after
adb install -r after.apk | tail -1 >> "$LOG"
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 20
unstall
echo "  Breakout top (after, kept scan): $(symbols)" >> "$LOG"
note; adb logcat -c
support after
echo "  'isn't responding' boxes: $(grep -c FINDING "$LOG")" >> "$LOG"
echo "done" | tee -a "$LOG"
