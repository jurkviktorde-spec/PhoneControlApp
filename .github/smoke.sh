#!/usr/bin/env bash
# Runs inside the emulator job: install, grant location, open the app, try the simulator flow, check for crashes.
set -u
mkdir -p smoke
adb install -r -g Navigator.apk
adb shell appops set nav.ring.navigator android:mock_location allow || true
adb logcat -c
adb shell am start -n nav.ring.navigator/nav.app.MainActivity
sleep 25
adb exec-out screencap -p > smoke/1-search.png
# Tap "Дом" (unset → asks for the address), type a query, then pick the first result.
W=$(adb shell wm size | grep -o '[0-9]*x[0-9]*' | head -1); WX=${W%x*}; WY=${W#*x}
adb shell input tap $((WX/2)) $((WY*130/844))
adb shell input text "Berlin%sAlexanderplatz"
sleep 8
adb exec-out screencap -p > smoke/2-results.png
adb shell input keyevent 4 || true
sleep 3
adb exec-out screencap -p > smoke/3-after.png
adb logcat -d > smoke/logcat.txt
if grep -E "FATAL EXCEPTION|AndroidRuntime: Process: nav.ring.navigator" smoke/logcat.txt; then
  grep -A 40 "FATAL EXCEPTION" smoke/logcat.txt | head -80
  exit 1
fi
adb shell pidof nav.ring.navigator || { echo "app is not running"; exit 1; }
echo "smoke ok"
