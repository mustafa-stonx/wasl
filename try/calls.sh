#!/bin/bash
# Runs on an emulator in GitHub Actions. $1: the test class, $2: the role in AcrossTest, $3: the shared seed.
mkdir -p out
adb install -r app/build/outputs/apk/debug/app-x86_64-debug.apk
adb install -r $(ls app/build/outputs/apk/androidTest/debug/*.apk | head -1)
adb logcat -c
timeout 600 adb shell am instrument -w -e class com.stonx.wasl.$1 ${2:+-e role $2 -e seed $3} com.stonx.wasl.test/androidx.test.runner.AndroidJUnitRunner | tee out/tests.txt
adb logcat -d > out/log.txt
grep -E "wasl-test" out/log.txt | cut -c1-200
adb pull /sdcard/Android/data/com.stonx.wasl/files out/ > /dev/null 2>&1
grep -q "^OK (" out/tests.txt || { grep -E "AndroidRuntime|wasl|FATAL|libjingle" out/log.txt | tail -120; exit 1; }
