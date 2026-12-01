#!/bin/bash
# 设置页截图：手动装包 + am instrument 跑测试 + adb pull 取图。
#
# 不用 connectedFullDebugAndroidTest：它跑完会卸载 APK，卸载连同
# /sdcard/Android/data/<pkg>/ 一起删掉，图在 pull 之前就没了
#（run 46686972288：run-as 报 unknown package，证实包已卸载）。
# 手动装包跑 instrument，跑完包还在，pull 完再由 CI 丢弃模拟器。
#
# 用法：CI 模拟器内跑 `bash scripts/run-settings-screenshots.sh`。
# 产物：工作目录 screenshots/（PNG + shots.log + device-*.txt）。
set -e
ADB="${ANDROID_HOME:-/usr/local/lib/android/sdk}/platform-tools/adb"

./gradlew assembleFullDebug assembleFullDebugAndroidTest
APP_APK=$(ls app/build/outputs/apk/full/debug/*.apk | head -n 1)
TEST_APK=$(ls app/build/outputs/apk/androidTest/full/debug/*.apk | head -n 1)
"$ADB" install -r "$APP_APK"
"$ADB" install -r "$TEST_APK"
INSTRUMENT_STATUS=0
"$ADB" shell am instrument -w -e class com.jobeen.hime.ui.SettingsScreenshotTest com.jobeen.hime.debug.test/androidx.test.runner.AndroidJUnitRunner || INSTRUMENT_STATUS=$?
mkdir -p screenshots
"$ADB" pull /sdcard/Android/data/com.jobeen.hime.debug/files/settings-screenshots screenshots || true
"$ADB" logcat -d -s SettingsShots > screenshots/shots.log || true
"$ADB" shell ls -la /sdcard/Android/data/com.jobeen.hime.debug/files/ > screenshots/device-files.txt || true
"$ADB" shell ls /sdcard/Android/data/ > screenshots/device-data.txt || true
ls -la screenshots || true
exit "$INSTRUMENT_STATUS"
