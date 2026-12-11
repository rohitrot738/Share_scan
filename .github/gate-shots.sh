#!/usr/bin/env bash
# Temporary: the required update and the required login on an emulator. The R8 release build (a CI key, so it is
# version 1.1.0 and the update check finds the latest release) shows the update screen; with the network off it opens
# as usual, for the settings sheet; started with ci_gate (a CI-only patch) it shows the login. Removed before merging.
set -uo pipefail
PKG=com.rohit.share_scan
OUT=gate-shots
rm -rf "$OUT"; mkdir -p "$OUT"
LOG="$OUT/log.txt"; : > "$LOG"
adb root > /dev/null 2>&1; sleep 3
adb shell svc power stayon true
adb shell settings put global hide_error_dialogs 1
# The screen as XML; empty while the app never goes idle (a running scan redraws all the time).
dump() {
  adb shell rm -f /sdcard/ui.xml; : > /tmp/ui.xml
  for attempt in 1 2 3; do
    if adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; then adb exec-out cat /sdcard/ui.xml > /tmp/ui.xml; return 0; fi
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
# Back to the main screen: the menu button shows only there. A screen that cannot be read yet (a scan running) is
# waited for, not backed out of.
home() {
  for k in 1 2 3 4 5; do settle; center id menuButton > /dev/null && return 0; adb shell input keyevent 4; sleep 2; done
  echo "  could not get back to the main screen" | tee -a "$LOG"
}
# Menu, then the entry with this title, scrolling the menu down to it.
entry() {
  home
  tap id menuButton || return 1
  sleep 3
  for k in 1 2 3 4 5 6; do center text "$1" > /dev/null && { tap text "$1"; return $?; }; up; done
  echo "  could not find menu entry $1" | tee -a "$LOG"; return 1
}

resumed() { echo "  $1: $(adb shell dumpsys activity activities | grep -m1 -E 'mResumedActivity|topResumedActivity' | tr -s ' ')" >> "$LOG"; }
# Waits up to about 2 minutes for a node by id.
wait_for() { for k in $(seq 1 24); do center id "$1" > /dev/null && return 0; sleep 5; done; echo "  never saw $1" | tee -a "$LOG"; return 1; }
close_warning() { settle; tap text "बंद करें" || tap text "Close"; sleep 2; unstall; }

sleep 30
adb install -r app.apk | tail -1 >> "$LOG"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
adb logcat -c

# What GitHub's API tells this machine (the emulator goes out through it): a used-up rate limit finds no release.
api() { echo "  api ($1): $(curl -s -o /dev/null -D - https://api.github.com/repos/rohitrot738/Share_scan/releases/latest | grep -iE '^HTTP|x-ratelimit-remaining|x-ratelimit-reset' | tr -d '\r' | tr '\n' ' ')" >> "$LOG"; }

echo "== 1. Update required (network on)" >> "$LOG"
api "before launch"
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 25
close_warning
if ! wait_for updateAction; then
  # The launch check found nothing: the menu's check finds the same release and brings the update screen up.
  api "after the launch check"
  adb logcat -d --pid="$(adb shell pidof $PKG)" | tail -150 > "$OUT/app-log.txt"
  entry "Update देखें"; sleep 15
  wait_for updateAction
fi
sleep 2
shot update
tap id menuButton; sleep 2
center text "शुरुआती गाइड" > /dev/null && echo "FINDING: the menu opened under the update screen" | tee -a "$LOG"
shot update-after-menu-tap
tap id updateAction; sleep 6
shot update-downloading
adb shell input keyevent 4; sleep 3
resumed "after Back on the update screen"

echo "== 2. Offline: no update screen, settings without the update switch" >> "$LOG"
adb shell svc wifi disable; adb shell svc data disable
adb shell am force-stop "$PKG"; sleep 2
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 20
close_warning
center id updateAction > /dev/null && echo "FINDING: update screen while offline" | tee -a "$LOG"
shot offline-main
entry "सेटिंग्स"; sleep 3
shot settings

echo "== 3. Login required" >> "$LOG"
adb shell am force-stop "$PKG"; sleep 2
adb shell am start -W -n "$PKG/.MainActivity" --ez ci_gate true > /dev/null; sleep 20
close_warning
sleep 3
shot login
adb shell input swipe 540 900 540 2200 400; sleep 2
shot login-after-swipe
adb shell input keyevent 4; sleep 3
resumed "after Back on the login"

adb logcat -d -b crash | tail -60 > "$OUT/crash.txt"
[ -s "$OUT/crash.txt" ] && echo "FINDING: crash log in crash.txt" | tee -a "$LOG"
exit 0
