#!/bin/bash
# Installs the release build on the running emulator and drives it against the local sshd.
set -u
mkdir -p out
adb install -r app/build/outputs/apk/release/app-release.apk || exit 1
adb install -r app/build/outputs/apk/androidTest/release/app-release-androidTest.apk || exit 1
adb shell pm grant dev.skiff.ssh android.permission.POST_NOTIFICATIONS
# a slow emulator launcher must not cover the app with its own "not responding" dialog
adb shell settings put global hide_error_dialogs 1
adb logcat -c
timeout 720 adb shell am instrument -w -e pw "$E2E_PW" -e key "$E2E_KEY" dev.skiff.ssh.test/androidx.test.runner.AndroidJUnitRunner | tee out/result.txt
adb exec-out screencap -p > out/last.png
adb pull /sdcard/Android/data/dev.skiff.ssh/files/. out/
adb logcat -d '*:W' | grep -E 'skiff|Skiff|AndroidRuntime' | tail -150 > out/logcat.txt
grep -q '^OK (' out/result.txt
