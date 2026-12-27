#!/usr/bin/env bash
# Boot an arm64-v8a Android emulator on a GitHub-hosted macOS (Apple
# Silicon) runner and either probe it or capture Hime screenshots.
#
# Why not the classic emulator: hosted macOS runners are themselves VMs
# without nested virtualization (kern.hv_support=0), so the classic
# emulator dies immediately with "HVF error: HV_UNSUPPORTED" /
# "qemu-system-aarch64-headless: failed to initialize HVF", and
# -accel off alone still passes -enable-hvf to QEMU. The next-generation
# emulator package (emulators;latest, QEMU 11) plus
# ANDROID_I_WANT_MY_TCG=yes and -accel off forces software TCG, which
# boots arm64 guests inside a macOS guest; -gpu lavapipe provides
# software graphics. Hime ships arm64-v8a only, so x86_64 is not an
# option.
set -uo pipefail

MODE="${1:-probe}"
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
export ANDROID_HOME="$SDK"
export ANDROID_SDK_ROOT="$SDK"
export ANDROID_AVD_HOME="${ANDROID_AVD_HOME:-$HOME/.android/avd}"
export PATH="$SDK/platform-tools:$PATH"
export ANDROID_I_WANT_MY_TCG=yes

mkdir -p emulator-screenshots "$ANDROID_AVD_HOME/test_avd.avd"

echo "== host =="
uname -m || true
sw_vers || true
sysctl kern.hv_support || true
echo "SDK=$SDK"
ls "$SDK/emulators/latest" || true
"$SDK/emulators/latest/bin/qemu-system-aarch64" --version || true

# Manual AVD: avdmanager may not read API 37 package metadata.
cat > "$ANDROID_AVD_HOME/test_avd.ini" <<EOF
avd.ini.encoding=UTF-8
path=$ANDROID_AVD_HOME/test_avd.avd
path.rel=avd/test_avd.avd
target=android-37
EOF
cat > "$ANDROID_AVD_HOME/test_avd.avd/config.ini" <<'EOF'
AvdId=test_avd
PlayStore.enabled=false
abi.type=arm64-v8a
avd.ini.displayname=test_avd
avd.ini.encoding=UTF-8
disk.dataPartition.size=6G
fastboot.forceColdBoot=yes
fastboot.forceFastBoot=no
hw.accelerometer=yes
hw.arc=false
hw.audioInput=yes
hw.battery=yes
hw.camera.back=none
hw.camera.front=none
hw.cpu.arch=arm64
hw.cpu.ncore=4
hw.dPad=no
hw.device.manufacturer=Google
hw.device.name=pixel_6
hw.gps=yes
hw.gpu.enabled=yes
hw.gpu.mode=auto
hw.initialOrientation=Portrait
hw.keyboard=no
hw.lcd.density=420
hw.lcd.height=2400
hw.lcd.width=1080
hw.mainKeys=no
hw.ramSize=4096
hw.sdCard=yes
hw.sensors.orientation=yes
hw.sensors.proximity=yes
hw.trackBall=no
image.sysdir.1=system-images/android-37.0/default/arm64-v8a/
runtime.network.latency=none
runtime.network.speed=full
sdcard.size=512M
showDeviceFrame=no
skin.dynamic=yes
skin.name=1080x2400
skin.path=_no_skin
tag.display=Default
tag.id=default
target=android-37
vm.heapSize=576
EOF

EMU_LOG="emulator-screenshots/emulator.log"
"$SDK/emulators/latest/emulator" \
  -avd test_avd \
  -accel off \
  -gpu lavapipe \
  -no-window \
  -no-audio \
  -no-boot-anim \
  -camera-back none \
  -no-snapshot \
  -cores 4 \
  -memory 4096 \
  -verbose > "$EMU_LOG" 2>&1 &
EMU_PID=$!
echo "emulator pid=$EMU_PID"

cleanup() {
  adb emu kill >/dev/null 2>&1 || true
  sleep 3
  kill "$EMU_PID" >/dev/null 2>&1 || true
}
trap cleanup EXIT

# Wait for boot, failing fast if the emulator process dies (the classic
# emulator exits in seconds on HVF failure; polling a dead device for
# the whole timeout only wastes runner minutes).
BOOT_OK=0
DEADLINE=$((SECONDS + 900))
while [ "$SECONDS" -lt "$DEADLINE" ]; do
  if ! kill -0 "$EMU_PID" 2>/dev/null; then
    echo "ERROR: emulator process exited before boot completed"
    break
  fi
  BOOTED="$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)"
  if [ "$BOOTED" = "1" ]; then
    BOOT_OK=1
    break
  fi
  sleep 5
done
echo "boot_ok=$BOOT_OK after ${SECONDS}s"
tail -n 80 "$EMU_LOG" || true
if [ "$BOOT_OK" != "1" ]; then
  echo "ERROR: emulator did not finish booting"
  exit 1
fi

adb devices
adb shell getprop ro.build.version.sdk || true
adb shell getprop ro.product.cpu.abi || true
# Deterministic screenshots: no animations.
adb shell settings put global window_animation_scale 0 || true
adb shell settings put global transition_animation_scale 0 || true
adb shell settings put global animator_duration_scale 0 || true

if [ "$MODE" = "probe" ]; then
  adb exec-out screencap -p > emulator-screenshots/00-probe.png
  ls -la emulator-screenshots
  test -s emulator-screenshots/00-probe.png
  echo "PROBE OK"
  exit 0
fi

# ---- capture mode: APKs must already be built ----
APK_PATH="$(find app/build/outputs/apk/full/debug -name '*.apk' | head -n 1)"
if [ -z "$APK_PATH" ]; then
  echo "ERROR: APK not found"
  exit 1
fi
echo "Installing $APK_PATH"
adb install -r "$APK_PATH"

ime_list="$(adb shell ime list -a -s || true)"
echo "Available IMEs: $ime_list"
if echo "$ime_list" | grep -q "com.jobeen.hime.debug"; then
  MATCHED_IME="$(echo "$ime_list" | grep "com.jobeen.hime.debug" | head -n 1 | tr -d '\r')"
  adb shell ime enable "$MATCHED_IME" || true
  adb shell ime set "$MATCHED_IME" || true
else
  echo "WARN: Hime IME service not found in ime list"
fi

adb shell monkey -p com.jobeen.hime.debug -c android.intent.category.LAUNCHER 1 || true
sleep 5
adb exec-out screencap -p > emulator-screenshots/00-app-home.png || true

adb shell am start -a android.settings.SETTINGS || true
sleep 3
adb shell input tap 540 300 || true
sleep 2
adb shell input text nihao || true
sleep 2
adb exec-out screencap -p > emulator-screenshots/06-ime-typing.png || true
adb shell input tap 120 2250 || true
sleep 2
adb exec-out screencap -p > emulator-screenshots/07-ime-numeric.png || true
adb shell input tap 120 1900 || true
sleep 2
adb exec-out screencap -p > emulator-screenshots/08-ime-menu.png || true
adb shell cmd uimode night yes || true
sleep 2
adb exec-out screencap -p > emulator-screenshots/09-ime-dark.png || true
adb shell cmd uimode night no || true

# Instrumented screenshot test: 01-pinyin-light, 02-pinyin-dark,
# 03-numeric, 04-panel, 05-typing-preedit.
TEST_APK="$(find app/build/outputs/apk/androidTest -name '*.apk' | head -n 1)"
if [ -z "$TEST_APK" ]; then
  echo "ERROR: androidTest APK not found"
  exit 1
fi
adb install -r "$TEST_APK"
adb shell am instrument -w -e class com.jobeen.hime.skin.CskinScreenshotTest \
  com.jobeen.hime.debug.test/androidx.test.runner.AndroidJUnitRunner \
  | tee emulator-screenshots/instrument.txt
adb pull /sdcard/Download/hime-screenshots/. emulator-screenshots/ || true
adb logcat -d -v time > emulator-screenshots/logcat-dump.txt || true
ls -la emulator-screenshots

# Hard gate: the five screens must exist and be non-empty.
FAIL=0
for f in 01-pinyin-light.png 02-pinyin-dark.png 03-numeric.png \
         04-panel.png 05-typing-preedit.png; do
  if [ ! -s "emulator-screenshots/$f" ]; then
    echo "ERROR: missing or empty emulator-screenshots/$f"
    FAIL=1
  fi
done
exit "$FAIL"
