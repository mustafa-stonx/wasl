#!/bin/bash
# Runs on an emulator in GitHub Actions. $1: a seed both machines share, $2: the test class, $3: the role in AcrossTest.
mkdir -p out
adb install -r app/build/outputs/apk/debug/app-x86_64-debug.apk
adb install -r $(ls app/build/outputs/apk/androidTest/debug/*.apk | head -1)
adb logcat -c
timeout 600 adb shell am instrument -w -e class com.stonx.wasl.$2 ${3:+-e role $3 -e seed $1} com.stonx.wasl.test/androidx.test.runner.AndroidJUnitRunner | tee out/tests.txt
adb logcat -d > out/log.txt
grep -E "wasl-test" out/log.txt | cut -c1-200
adb pull /sdcard/Android/data/com.stonx.wasl/files out/ > /dev/null 2>&1
grep -q "^OK (" out/tests.txt || { grep -E "AndroidRuntime|wasl|FATAL|libjingle" out/log.txt | tail -120; exit 1; }
