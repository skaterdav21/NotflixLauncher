#!/bin/bash
# Drives Notflix Launcher in an emulator: install, open, skip sign-in, pick a profile, open Home.
# Leaves logcat.txt, ui*.xml and steps.txt in the current folder.
set +e
APK=${1:-Notflix-universal.apk}
MODE=${2:-phone}   # phone, or tv: a landscape 1920x1080 screen at TV density, driven with the D-pad

key() { adb shell input keyevent "$1"; sleep "${2:-0.9}"; }
gfx() { # $1 = label: frame-time stats since the last reset
  echo "== frames $1:" >> steps.txt
  adb shell dumpsys gfxinfo "$PKG" | grep -E "Total frames rendered|Janky frames|50th percentile|90th percentile|95th percentile|99th percentile|Slow UI thread|Slow bitmap|Slow issue draw|Frame deadline missed" >> steps.txt
  adb shell dumpsys gfxinfo "$PKG" reset >/dev/null
}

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
adb shell am start -W -n "$PKG/com.nuvio.tv.MainActivity" >> steps.txt 2>&1 \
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
if [ "$MODE" = tv ]; then
  # Compile with the app's baseline profile, as a box does after its first idle maintenance,
  # so frame and launch numbers reflect what people get rather than a cold JIT.
  adb shell am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE -n "$PKG/androidx.profileinstaller.ProfileInstallReceiver" >/dev/null 2>&1
  sleep 2
  echo "profile compile: $(adb shell cmd package compile -f -m speed-profile "$PKG" | tr '\n' ' ')" >> steps.txt
  adb shell am force-stop "$PKG"; sleep 2
  adb shell am start -n "$PKG/com.nuvio.tv.MainActivity" >/dev/null 2>&1; sleep 12
  # Signed in on the portrait screen (taps map wrongly on an overridden size); now switch to a TV-shaped screen.
  adb shell settings put system accelerometer_rotation 0
  adb shell wm size 1920x1080   # wider than tall, so the app picks the TV layout
  adb shell wm density 320
  sleep 3
  echo "tv mode: $(adb shell wm size | tr '\n' ' ') $(adb shell wm density | tr '\n' ' ')" >> steps.txt
  sleep 10
  dump 3b-tv
  # The launcher setup wizard may show in the TV layout: focus starts on the main button, Skip sits below it.
  for i in 1 2 3 4; do
    grep -qE 'text="(Skip this step|Skip)"' ui-3b-tv.xml || break
    key KEYCODE_DPAD_DOWN 1; key KEYCODE_DPAD_CENTER 4
    dump 3b-tv
  done
  adb shell dumpsys gfxinfo "$PKG" reset >/dev/null
  dump 4-home
  # Leaves with Home first: Safe Mode counts a kill in the first 90 seconds as a crash.
  fresh() { adb shell input keyevent KEYCODE_HOME; sleep 2; adb shell am force-stop "$PKG"; sleep 1; adb shell am start -n "$PKG/com.nuvio.tv.MainActivity" >/dev/null 2>&1; sleep 14; }
  for i in 1 2 3; do key KEYCODE_DPAD_DOWN 1.2; done
  for i in 1 2 3 4 5 6; do key KEYCODE_DPAD_RIGHT 0.8; done
  dump 5-browse
  gfx browse-single-presses
  # Rest on the card: it opens to 16:9 after 7 seconds, then its trailer plays.
  sleep 8
  dump 5b-card-open
  sleep 10
  dump 5c-card-trailer
  for i in $(seq 1 14); do key KEYCODE_DPAD_RIGHT 0.08; done
  sleep 2
  dump 6-held-right
  gfx held-key
  for i in $(seq 1 12); do key KEYCODE_DPAD_DOWN 0.1; done
  for i in $(seq 1 12); do key KEYCODE_DPAD_UP 0.1; done
  sleep 2
  dump 6b-held-down-up
  gfx held-down-up
  fresh
  key KEYCODE_DPAD_DOWN 1.5; key KEYCODE_DPAD_CENTER 8
  dump 7-detail
  gfx detail
  key KEYCODE_BACK 3
  dump 8-back-home
  # Side menu pages, each from a fresh start: the menu opens on Home, so count down from there.
  open_menu_item() { # $1 = steps down from Home, $2 = name
    fresh
    for i in $(seq 1 10); do key KEYCODE_DPAD_LEFT 0.4; done
    dump "$2-menu"
    for i in $(seq 1 "$1"); do key KEYCODE_DPAD_DOWN 0.6; done
    key KEYCODE_DPAD_CENTER 7
    dump "$2"
    key KEYCODE_DPAD_DOWN 1; key KEYCODE_DPAD_RIGHT 1; key KEYCODE_DPAD_DOWN 1
    dump "$2-moved"
    echo "front: $(adb shell dumpsys activity activities | grep -m1 -E 'topResumedActivity|mResumedActivity')" >> steps.txt
  }
  open_menu_item 1 11-search
  open_menu_item 2 12-library
  open_menu_item 3 13-apps
  open_menu_item 4 14-livetv
  open_menu_item 5 15-sports
  open_menu_item 6 16-onetube
  open_menu_item 7 17-music
  open_menu_item 8 18-settings
  # Warm start back from Home, then a cold start after a force stop: launch times in ms.
  echo "== launch times" >> steps.txt
  adb shell input keyevent KEYCODE_HOME; sleep 3
  adb shell am start -W -n "$PKG/com.nuvio.tv.MainActivity" | grep -E "LaunchState|TotalTime|WaitTime" | sed 's/^/warm: /' >> steps.txt
  sleep 5; adb shell am force-stop "$PKG"; sleep 3
  adb shell am start -W -n "$PKG/com.nuvio.tv.MainActivity" | grep -E "LaunchState|TotalTime|WaitTime" | sed 's/^/cold: /' >> steps.txt
  sleep 15
  dump 13-cold-start
else
  adb shell input keyevent KEYCODE_DPAD_CENTER
  sleep 10
  dump 4-after-ok
fi
echo "== app process: $(adb shell pidof "$PKG")" >> steps.txt
adb logcat -d -v threadtime > logcat.txt
echo "== intro log" >> steps.txt
grep -E "NotflixIntro|IntroDecoder" logcat.txt | tail -40 >> steps.txt || true
