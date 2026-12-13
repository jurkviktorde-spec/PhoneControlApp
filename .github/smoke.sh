#!/usr/bin/env bash
# Runs inside the emulator job: drives every screen and prints small JPEG screenshots into the log
# (base64 between SHOT-BEGIN/SHOT-END markers) so they can be reviewed without downloading artifacts.
set -u
mkdir -p smoke
PKG=nav.ring.navigator
adb install -r -g Navigator.apk
adb emu geo fix 7.4340 52.0960 || true   # longitude latitude
sleep 2
adb logcat -c
adb shell am start -n $PKG/nav.app.MainActivity
sleep 25

shot() {
  adb exec-out screencap -p > "smoke/$1.png"
  python3 -c "from PIL import Image; im=Image.open('smoke/$1.png').convert('RGB'); im.thumbnail((540,1200)); im.save('smoke/$1.jpg', quality=70)"
  echo "SHOT-BEGIN $1"; base64 -w0 "smoke/$1.jpg"; echo; echo "SHOT-END $1"
}
# Tap the centre of the first view whose text or content-desc contains $1.
tap_text() {
  adb shell uiautomator dump /sdcard/ui.xml 2>&1 | tail -1
  adb pull /sdcard/ui.xml smoke/ui.xml > /dev/null 2>&1
  local b
  b=$(python3 - "$1" <<'PY'
import re, sys
x = open('smoke/ui.xml', encoding='utf-8').read()
for m in re.finditer(r'<node [^>]*?(?:text|content-desc)="([^"]*)"[^>]*?bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', x):
    if sys.argv[1] in m.group(1):
        a, b, c, d = map(int, m.groups()[1:])
        print((a + c) // 2, (b + d) // 2); break
PY
)
  if [ -n "$b" ]; then adb shell input tap $b; echo "tapped '$1' at $b"; else echo "not found: '$1'"; fi
}
crashed() { grep -q "FATAL EXCEPTION" <(adb logcat -d) ; }

shot 01-search
tap_text "Адрес или место"; sleep 1
adb shell input text "Steinfurt%sMarkt"; sleep 8
shot 02-results
tap_text "Steinfurt"; sleep 12
shot 03-preview
tap_text "Симуляция"; sleep 4
shot 04-nav-start
sleep 6
shot 05-nav-follow
tap_text "10×"; sleep 20
shot 06-nav-10x
tap_text "Пробка впереди"; sleep 2
shot 07-nav-jam-toast
for i in $(seq 1 30); do sleep 10; adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml smoke/ui.xml >/dev/null 2>&1; grep -q "Вы на месте" smoke/ui.xml && break; done
shot 08-arrived
tap_text "Смотреть запись"; sleep 6
shot 09-review
adb shell input swipe 540 2000 540 700 600; sleep 2
shot 10-review-scrolled
adb shell input keyevent 4; sleep 3
tap_text "Последняя"; sleep 1; adb shell input keyevent 4; sleep 2
shot 11-search-again
adb shell input tap 975 180; sleep 3
shot 12-settings

adb logcat -d > smoke/logcat.txt
if grep -E "FATAL EXCEPTION" smoke/logcat.txt; then
  grep -A 40 "FATAL EXCEPTION" smoke/logcat.txt | head -80
  exit 1
fi
adb shell pidof $PKG || { echo "app is not running"; exit 1; }
echo "smoke ok"
