#!/usr/bin/env bash
# Temporary: the detail sheet's Bid/Ask strip on an emulator (no Angel One login; a sample book in a debug-only
# preview). Removed before merging.
set -uo pipefail
PKG=com.rohit.share_scan
OUT=bidask-shots
rm -rf "$OUT"; mkdir -p "$OUT"
LOG="$OUT/log.txt"; : > "$LOG"
adb root > /dev/null 2>&1; sleep 3
adb shell svc power stayon true
adb shell settings put global hide_error_dialogs 1
shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "  screenshot $1 at $(TZ=Asia/Kolkata date +%H:%M:%S) IST" >> "$LOG"; }
open() {
  adb shell am force-stop "$PKG"; sleep 2
  adb shell am start -W -n "$PKG/.BidAskPreviewActivity" --es mode "$1" > /dev/null
  sleep "$2"
}

sleep 30
adb install -r app.apk | tail -1 >> "$LOG"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS
adb shell cmd locale set-app-locales "$PKG" --locales hi-Latn
adb logcat -c
# The app itself once, so its first-run screens are out of the way.
adb shell am start -W -n "$PKG/.MainActivity" > /dev/null; sleep 15

echo "--- no keys" >> "$LOG"; open hint 15; shot hint
echo "--- book" >> "$LOG"; open book 20; shot book
echo "--- depth" >> "$LOG"; open depth 20; shot depth
echo "--- order flow tab" >> "$LOG"; open flow 25; shot flow
adb shell input keyevent KEYCODE_BACK; sleep 2
adb logcat -d -b crash > "$OUT/crash.txt" 2>&1
grep -c "FATAL" "$OUT/crash.txt" | sed 's/^/fatal crashes: /' >> "$LOG"
