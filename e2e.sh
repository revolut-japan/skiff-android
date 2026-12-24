#!/bin/bash
# Installs the release build on the running emulator and drives it against the local sshd.
set -u
mkdir -p out
PKG=dev.skiff.ssh
run() { # name, test method, extra args
  local name=$1 method=$2; shift 2
  timeout 600 adb shell am instrument -w -e pw "$E2E_PW" -e key "$E2E_KEY" "$@" -e class "$PKG.EndToEndTest#$method" $PKG.test/androidx.test.runner.AndroidJUnitRunner | tee "out/$name.txt"
  grep -q '^OK (' "out/$name.txt" || FAILED="$FAILED $name"
}
anim() { for k in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $k "$1"; done; }
FAILED=""
adb install -r app/build/outputs/apk/release/app-release.apk || exit 1
adb install -r app/build/outputs/apk/androidTest/release/app-release-androidTest.apk || exit 1
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
# a slow emulator launcher must not cover the app with its own "not responding" dialog
adb shell settings put global hide_error_dialogs 1
echo "$E2E_KEY" | base64 -d > /tmp/ci_key && adb push /tmp/ci_key /sdcard/Download/ci_key
adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Download/ci_key > /dev/null
adb logcat -c
anim 0
run everything everything
run form formInputMethodBackgroundAndLookups
run keys keysAndPrompts
adb shell settings put system font_scale 1.3; sleep 2
run large largeText
adb shell settings put system font_scale 1.0; sleep 2
anim 1
adb shell screenrecord --size 720x1600 --bit-rate 6000000 --time-limit 170 /sdcard/motion.mp4 &
run motion motionTour
adb shell pkill -INT screenrecord; sleep 3
adb pull /sdcard/motion.mp4 out/motion.mp4
adb pull "/sdcard/Android/data/$PKG/files/." out/
# the same tour on an unfolded foldable
adb shell rm -rf "/sdcard/Android/data/$PKG/files/*"
adb shell wm size 1890x1960; adb shell wm density 400; sleep 3
run foldable motionTour 
mkdir -p out/foldable; adb pull "/sdcard/Android/data/$PKG/files/." out/foldable/
adb exec-out screencap -p > out/last.png
adb logcat -d '*:W' | grep -E 'skiff|Skiff|AndroidRuntime' | tail -200 > out/logcat.txt
[ -z "$FAILED" ] || { echo "FAILED:$FAILED"; exit 1; }
