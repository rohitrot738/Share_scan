#!/usr/bin/env bash
# Temporary: in which cases Android does not start a force-stopped app again. Removed before merging.
set -uo pipefail
PKG=com.rohit.share_scan
AM="am start -W -n"
ICON="am start -W -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -f 0x10200000 -n"
tasks() { adb shell dumpsys activity activities | grep -E "^ *\* (Task|Hist)|topResumedActivity|mFocusedApp|state=|finishing=" | grep -A2 -E "$1|topResumed|mFocused" | cut -c1-200 | head -30; }
reset() {
  adb shell input keyevent 3; sleep 2; adb shell am force-stop "$1"; sleep 2
  adb shell am stack list | grep -B3 "$1" | grep -oE "taskId=[0-9]+" | sort -u | cut -d= -f2 | while read -r t; do adb shell am stack remove "$t" < /dev/null; done
  sleep 2
}
again() { # name, package, start command, the screen to start
  adb shell am force-stop "$2"; sleep 6
  echo "[$1] left after the stop:"; tasks "$2"
  adb shell "$3" "$4" 2>&1 | grep -E "Warning|Status|LaunchState"
  sleep 6
  adb shell pidof "$2" > /dev/null && echo "[$1] => STARTED" || { echo "[$1] => NOT STARTED"; adb logcat -d -t 400 | grep -E "ActivityTaskManager|ActivityManager: (Force|Kill|Start)" | grep "$2" | tail -8; }
  reset "$2"
}
adb install -r "$1" > /dev/null; adb root > /dev/null 2>&1; sleep 4; adb wait-for-device
three() { adb shell $AM $PKG/.MainActivity > /dev/null; sleep 9; adb shell $AM $PKG/.OrderBlockActivity > /dev/null; sleep 4; adb shell $AM $PKG/.MarketActivity > /dev/null; sleep 5; }
adb shell $AM $PKG/.MainActivity > /dev/null; sleep 12; again "main only" $PKG "$AM" $PKG/.MainActivity
three; again "three screens" $PKG "$AM" $PKG/.MainActivity
three; again "three screens, by the icon" $PKG "$ICON" $PKG/.MainActivity
three; adb shell input keyevent 3; sleep 3; again "three screens, home first" $PKG "$ICON" $PKG/.MainActivity
S=com.android.settings; adb shell $AM $S/.Settings > /dev/null; sleep 6; again "control: Settings" $S "$AM" $S/.Settings
exit 0
