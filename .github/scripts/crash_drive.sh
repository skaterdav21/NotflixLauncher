#!/bin/bash
# Drives Notflix Launcher in an emulator: install, open, skip sign-in, pick a profile, open Home.
# Leaves logcat.txt, ui*.xml and steps.txt in the current folder.
set +e
APK=${1:-Notflix-universal.apk}

dump() { # $1 = name
  adb exec-out screencap -p > "shot-$1.png" 2>/dev/null
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb pull /sdcard/ui.xml "ui-$1.xml" >/dev/null 2>&1
  echo "== screen $1:" >> steps.txt
  grep -o 'text="[^"]*"\|content-desc="[^"]*"' "ui-$1.xml" 2>/dev/null | grep -v '=""' | head -40 >> steps.txt
}

tap_text() { # $1 = text (regex), $2 = screen file; taps the centre of the first match
  local b
  b=$(python3 - "$1" "$2" <<'EOF'
import re,sys
pat=re.compile(sys.argv[1]); s=open(sys.argv[2]).read() if __import__('os').path.exists(sys.argv[2]) else ''
for m in re.finditer(r'<node [^>]*>', s):
    n=m.group(0)
    t=re.search(r'text="([^"]*)"',n); d=re.search(r'content-desc="([^"]*)"',n)
    if (t and pat.search(t.group(1))) or (d and pat.search(d.group(1))):
        x1,y1,x2,y2=map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n).groups())
        print((x1+x2)//2,(y1+y2)//2); break
EOF
)
  if [ -n "$b" ]; then echo "tap '$1' at $b" >> steps.txt; adb shell input tap $b; return 0; fi
  echo "no '$1' on screen" >> steps.txt; return 1
}

: > steps.txt
adb install -r -g "$APK" >> steps.txt 2>&1 || adb install -r "$APK" >> steps.txt 2>&1
adb shell getprop ro.product.cpu.abilist >> steps.txt
PKG=$(adb shell pm list packages | grep -o 'com.nuvio.tv.notflixlauncher[a-z.]*' | head -1)
echo "package $PKG" >> steps.txt
adb logcat -c
adb shell am start -n "$PKG/com.nuvio.tv.MainActivity" >> steps.txt 2>&1 \
  || adb shell monkey -p "$PKG" -c android.intent.category.LEANBACK_LAUNCHER 1
sleep 30
dump 1-start
tap_text 'Continue without account' ui-1-start.xml
sleep 12
dump 2-after-signin
# Profile picker: try the usual labels, else press OK on whatever has focus.
tap_text 'Profile|Who.s watching|Main|Default|Guest|Kids' ui-2-after-signin.xml || adb shell input keyevent KEYCODE_DPAD_CENTER
sleep 25
dump 3-after-profile
adb shell input keyevent KEYCODE_DPAD_CENTER
sleep 10
dump 4-after-ok
echo "== app process: $(adb shell pidof "$PKG")" >> steps.txt
adb logcat -d -v threadtime > logcat.txt
