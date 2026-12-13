#!/usr/bin/env bash
# Runs inside the emulator job: drives every screen through test intents and prints small JPEG screenshots
# into the log (base64 between SHOT-BEGIN/SHOT-END) so they can be reviewed without downloading artifacts.
set -u
mkdir -p smoke
PKG=nav.ring.navigator
ACT=$PKG/nav.app.MainActivity
adb install -r -g Navigator.apk
adb emu geo fix 7.6080 52.1320 || true   # Greven: longitude latitude
sleep 2
adb logcat -c; adb logcat -b crash -c
adb shell am start -n $ACT
sleep 25

shot() {
  adb exec-out screencap -p > "smoke/$1.png"
  python3 -c "from PIL import Image; im=Image.open('smoke/$1.png').convert('RGB'); im.thumbnail((540,1200)); im.save('smoke/$1.jpg', quality=72)"
  echo "SHOT-BEGIN $1"; base64 -w0 "smoke/$1.jpg"; echo; echo "SHOT-END $1"
  crashlog "$1"
}
go() { adb shell am broadcast -a android.intent.action.CLOSE_SYSTEM_DIALOGS > /dev/null 2>&1; adb shell am start -n $ACT "$@" > /dev/null; }
# Print any crash of our app (Java or native) as soon as it happens.
crashlog() {
  adb logcat -d -b crash > smoke/crash.txt 2>/dev/null
  if [ -s smoke/crash.txt ]; then echo "CRASH-LOG after $1:"; head -120 smoke/crash.txt; adb logcat -b crash -c; fi
}

shot 01-search
go --es q "Steinfurt"; sleep 8
shot 02-results
go --es dest "52.1505,7.3364,Steinfurt Markt"; sleep 14
shot 03-preview
go --ez sim true; sleep 4
shot 04-nav-start
sleep 8
shot 05-nav-follow
go --ei mult 10; sleep 25
shot 06-nav-10x
go --ez jam true; sleep 2
shot 07-nav-jam-toast
sleep 150
shot 08-arrived-or-late
go --es screen review; sleep 8
shot 09-review
adb shell input swipe 540 2000 540 600 700; sleep 2
shot 10-review-scrolled
adb shell input swipe 540 2000 540 600 700; sleep 2
shot 11-review-bottom
go --es screen settings; sleep 3
shot 12-settings
go --es screen search; sleep 4
shot 13-search-with-trip

# If navigation crashed, find which map feature triggers it: restart and try with one feature off at a time.
for dbg in hide-road-label hide-road-label,hide-place-minor,hide-place-city hide-building hide-pin,hide-car,hide-car-halo hide-casing,hide-segs,hide-passed hide-traffic; do
  adb shell am force-stop $PKG; adb logcat -b crash -c; sleep 1
  adb shell am start -n $ACT --es dbg $dbg > /dev/null; sleep 12
  go --es dest "52.1505,7.3364,Steinfurt Markt"; sleep 12
  go --ez sim true; sleep 15
  if adb logcat -d -b crash | grep -q "Fatal signal"; then echo "BISECT $dbg: still crashes"; else echo "BISECT $dbg: no crash"; fi
done

adb logcat -d > smoke/logcat.txt
grep -E "Navigator|nav\.app" smoke/logcat.txt | grep -iE "error|exception" | head -20
if grep -E "FATAL EXCEPTION" smoke/logcat.txt; then
  grep -A 40 "FATAL EXCEPTION" smoke/logcat.txt | head -80
  exit 1
fi
adb shell pidof $PKG || { echo "app is not running"; exit 1; }
echo "smoke ok"
