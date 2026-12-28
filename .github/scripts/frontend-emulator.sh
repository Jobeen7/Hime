#!/usr/bin/env bash
# Boot an arm64-v8a Android emulator on a GitHub-hosted macOS (Apple
# Silicon) runner and capture Hime screenshots.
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
#
# TCG is slow: first boot keeps settling long after sys.boot_completed
# (BOOT_COMPLETED receivers, package scans), and the app process was
# killed by a startup ANR ("failed to complete startup", bg anr) when
# instrumentation ran during that window. Mitigations below, in order:
# smaller 720x1600 display, ro.hw_timeout_multiplier=10 via root adb
# plus a framework restart so system_server picks it up (the property
# exists for slow software emulators), a settle wait on guest load,
# AOT compile of the app package, instrumentation before any live-IME
# tapping, and one instrumentation retry.
set -uo pipefail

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
hw.lcd.density=320
hw.lcd.height=1600
hw.lcd.width=720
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
skin.name=720x1600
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

wait_boot() {
  # $1 = timeout seconds. Fails fast if the emulator process dies
  # (polling a dead device for the whole timeout wastes runner time).
  local deadline=$((SECONDS + $1))
  while [ "$SECONDS" -lt "$deadline" ]; do
    if ! kill -0 "$EMU_PID" 2>/dev/null; then
      echo "ERROR: emulator process exited before boot completed"
      return 1
    fi
    if [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; then
      return 0
    fi
    sleep 5
  done
  echo "ERROR: emulator did not finish booting within $1s"
  return 1
}

wait_boot 900 || { tail -n 80 "$EMU_LOG"; exit 1; }
echo "boot_ok=1 after ${SECONDS}s"
adb devices
adb shell getprop ro.build.version.sdk || true
adb shell getprop ro.product.cpu.abi || true

# Relax ANR/watchdog timeouts for software emulation, then restart the
# framework so system_server re-reads the property. Best effort: if
# root or the property is unavailable, continue without it.
echo "hw_timeout_multiplier before: $(adb shell getprop ro.hw_timeout_multiplier 2>/dev/null | tr -d '\r')"
adb root || true
adb wait-for-device || true
adb shell setprop ro.hw_timeout_multiplier 10 || true
MULT="$(adb shell getprop ro.hw_timeout_multiplier 2>/dev/null | tr -d '\r')"
echo "hw_timeout_multiplier after setprop: $MULT"
if [ "$MULT" = "10" ]; then
  adb shell stop || true
  sleep 10
  adb shell start || true
  # sys.boot_completed stays 1 across a framework restart; wait for
  # the package service to answer again instead.
  DEADLINE=$((SECONDS + 900))
  PKG_OK=0
  while [ "$SECONDS" -lt "$DEADLINE" ]; do
    if adb shell cmd package list packages android 2>/dev/null | grep -q '^package:android'; then
      PKG_OK=1
      break
    fi
    sleep 10
  done
  echo "framework restart package_service_ok=$PKG_OK after ${SECONDS}s"
fi

# Settle: wait until guest 1-minute load drops, up to 10 minutes.
DEADLINE=$((SECONDS + 600))
while [ "$SECONDS" -lt "$DEADLINE" ]; do
  LOAD="$(adb shell cat /proc/loadavg 2>/dev/null | awk '{print $1}')"
  echo "settle load1=$LOAD elapsed=${SECONDS}s"
  if [ -n "$LOAD" ] && awk "BEGIN{exit !($LOAD < 6)}"; then
    break
  fi
  sleep 20
done

# Deterministic screenshots: no animations.
adb shell settings put global window_animation_scale 0 || true
adb shell settings put global transition_animation_scale 0 || true
adb shell settings put global animator_duration_scale 0 || true
adb shell settings put global package_verifier_enable 0 || true

# ---- install (APKs must already be built) ----
APK_PATH="$(find app/build/outputs/apk/full/debug -name '*.apk' | head -n 1)"
TEST_APK="$(find app/build/outputs/apk/androidTest -name '*.apk' | head -n 1)"
if [ -z "$APK_PATH" ] || [ -z "$TEST_APK" ]; then
  echo "ERROR: APK not found (app='$APK_PATH' test='$TEST_APK')"
  exit 1
fi
echo "Installing $APK_PATH"
adb install -r "$APK_PATH"
echo "Installing $TEST_APK"
adb install -r "$TEST_APK"

# AOT-compile the app so instrumentation startup is not interpreter-
# bound under TCG. Best effort with a host-side cap.
echo "AOT compile com.jobeen.hime.debug"
adb shell cmd package compile -m speed -f com.jobeen.hime.debug &
COMPILE_PID=$!
DEADLINE=$((SECONDS + 600))
while kill -0 "$COMPILE_PID" 2>/dev/null && [ "$SECONDS" -lt "$DEADLINE" ]; do
  sleep 10
done
kill "$COMPILE_PID" >/dev/null 2>&1 || true
wait "$COMPILE_PID" 2>/dev/null
echo "compile done after ${SECONDS}s"

# ---- instrumented screenshot test first (the five screens) ----
run_instrument() {
  adb shell am instrument -w -e class com.jobeen.hime.skin.FrontendScreenshotTest \
    com.jobeen.hime.debug.test/androidx.test.runner.AndroidJUnitRunner \
    | tee -a emulator-screenshots/instrument.txt
  adb pull /sdcard/Download/hime-screenshots/. emulator-screenshots/ || true
}
run_instrument
if [ ! -s emulator-screenshots/01-pinyin-light.png ]; then
  echo "instrumentation produced no screenshots; retrying once"
  sleep 30
  run_instrument
fi

# ---- live IME shots (best effort) ----
ime_list=""
DEADLINE=$((SECONDS + 300))
while [ "$SECONDS" -lt "$DEADLINE" ]; do
  ime_list="$(adb shell ime list -a -s 2>/dev/null || true)"
  echo "$ime_list" | grep -q "com.jobeen.hime.debug" && break
  sleep 15
done
echo "Available IMEs: $ime_list"
if echo "$ime_list" | grep -q "com.jobeen.hime.debug"; then
  MATCHED_IME="$(echo "$ime_list" | grep "com.jobeen.hime.debug" | head -n 1 | tr -d '\r')"
  adb shell ime enable "$MATCHED_IME" || true
  adb shell ime set "$MATCHED_IME" || true
else
  echo "WARN: Hime IME service not found in ime list"
fi

adb shell monkey -p com.jobeen.hime.debug -c android.intent.category.LAUNCHER 1 || true
sleep 15
adb exec-out screencap -p > emulator-screenshots/00-app-home.png || true

adb shell am start -a android.settings.SETTINGS || true
sleep 10
adb shell input tap 360 200 || true
sleep 5
adb shell input text nihao || true
sleep 10
adb exec-out screencap -p > emulator-screenshots/06-ime-typing.png || true
adb shell input tap 80 1500 || true
sleep 5
adb exec-out screencap -p > emulator-screenshots/07-ime-numeric.png || true
adb shell input tap 80 1270 || true
sleep 5
adb exec-out screencap -p > emulator-screenshots/08-ime-menu.png || true
adb shell cmd uimode night yes || true
sleep 5
adb exec-out screencap -p > emulator-screenshots/09-ime-dark.png || true
adb shell cmd uimode night no || true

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
