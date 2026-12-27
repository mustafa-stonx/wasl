#!/bin/bash
# Runs on the emulator in GitHub Actions: the call tests, then pictures of the first screens.
mkdir -p out
adb install -r -g app/build/outputs/apk/debug/app-x86_64-debug.apk
adb install -r -g $(ls app/build/outputs/apk/androidTest/debug/*.apk | head -1)
adb logcat -c
timeout 400 adb shell am instrument -w com.stonx.wasl.test/androidx.test.runner.AndroidJUnitRunner | tee out/tests.txt
adb logcat -d > out/log.txt
grep -E "wasl-test" out/log.txt | cut -c1-200
adb shell am start -W -n com.stonx.wasl/.ui.MainActivity > /dev/null; sleep 4
adb exec-out screencap -p > out/welcome.png
grep -q "^OK (" out/tests.txt || { grep -E "AndroidRuntime|wasl|FATAL|libjingle" out/log.txt | tail -120; exit 1; }
