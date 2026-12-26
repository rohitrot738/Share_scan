#!/usr/bin/env bash
# Opens an APK on the running emulator as a phone would: installed, started, its other screens, then closed and started
# again on what the first start kept. Fails when the app does not start, crashes or closes. An update is compulsory in
# the app, so a release that closes on opening would lock everyone out: the release job runs this before publishing.
#   bash .github/smoke/opens.sh app.apk
set -uo pipefail
APK=$1
PKG=com.rohit.share_scan
# Says what went wrong and why Android ended the app: the crash, its own record of the exits, and its lines on the process.
bad() {
  echo "::error::$1"
  adb logcat -d -b crash | tail -60
  adb shell dumpsys activity exit-info $PKG | head -50
  adb logcat -d | grep -E " (ActivityManager|ActivityTaskManager|WindowManager|Zygote|lmkd|lowmemorykiller) *:" | grep -E "$PKG|[Kk]ill" | tail -40
  exit 1
}
# Still running, without a crash since the last screen; $1 says which.
alive() {
  adb logcat -d -b crash | grep -q "Process: $PKG" && bad "$1: the app crashed"
  adb shell pidof $PKG > /dev/null || bad "$1: the app is not running"
  # A slow emulator can be late to answer, so this is told, not failed on.
  adb logcat -d | grep -q "ANR in $PKG" && echo "::warning::$1: the app was slow to answer"
  echo "ok  $1"
}
open() {
  local out
  out=$(adb shell am start -W -n "$PKG/.$2" 2>&1)
  echo "$out" | grep -q "Status: ok" || { echo "$out"; bad "$1: did not open"; }
  echo "$out" | grep -E "Warning|LaunchState|TotalTime"
  sleep "$3"
  alive "$1"
}
adb install -r "$APK" || bad "the APK did not install"
adb logcat -c; adb logcat -b crash -c
open "first start" MainActivity 25
# The two inner screens are not open to other apps; the emulator's root may start them.
adb root > /dev/null 2>&1; sleep 4; adb wait-for-device
open "Order Block" OrderBlockActivity 12
open "बाज़ार" MarketActivity 12
adb shell am force-stop $PKG
# Android is still closing the old screens for a moment; a start sent then only brings those to the front and is lost.
for i in $(seq 20); do adb shell pidof $PKG > /dev/null || break; sleep 1; done
sleep 5
open "second start" MainActivity 20
echo "The app opens."
