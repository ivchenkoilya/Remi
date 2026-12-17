#!/usr/bin/env bash
set -euo pipefail
adb wait-for-device
adb install -r -t REMI_v1.0.0_BLUE_NEBULA.apk
adb install -r -t app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -e class 'app.remi.PhoneTest#persistenceAndAlerts' app.remi.nebula.test/androidx.test.runner.AndroidJUnitRunner | tee results.log
grep -q 'OK (1 test)' results.log
adb shell am start -W -n app.remi.nebula/app.remi.MainActivity
sleep 5
adb shell pidof app.remi.nebula
adb shell dumpsys window | grep -E 'mCurrentFocus=.*app.remi.nebula'
