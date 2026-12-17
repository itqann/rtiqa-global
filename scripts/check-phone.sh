#!/usr/bin/env bash
# Only a fresh GitHub-hosted Linux runner. Never install on an attached personal device.
set -euo pipefail
[[ ${GITHUB_ACTIONS:-} == true && ${CI_RUNNER_KIND:-} == github-hosted ]]
export PATH="$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
export ANDROID_SERIAL=emulator-5554
image='system-images;android-35;google_apis;x86_64'
adb devices | grep -q '^emulator-5554' && { echo 'Unexpected existing emulator'; exit 1; }
stage=SDK
# Expose the failing phase and exception classes, never logcat contents or HTTP payloads.
failure() {
    local reason
    reason=$(grep -Eoh '[a-zA-Z0-9_.]+(Exception|Error)|INSTALL_FAILED_[A-Z_]+|INSTALL_PARSE_FAILED_[A-Z_]+|Unknown option|PANIC|ERROR|FATAL|INSTRUMENTATION_FAILED|expected:<[0-9]+> but was:<[0-9]+>' \
        "$RUNNER_TEMP"/{instrumentation,emulator,install,crash}.log 2>/dev/null | sort -u | head -8 | paste -sd ' ' || true)
    echo "::error title=Android phone test::$stage failed at line $1. $reason"
}
trap 'failure "$LINENO"' ERR
if [[ ! -w /dev/kvm ]]; then sudo chown "$(id -un)" /dev/kvm; fi
sdkmanager --install "$image" >/dev/null
stage=AVD
avdmanager create avd -n global-phone -k "$image" --device pixel_6 <<<no
stage=emulator
adb start-server
emulator -avd global-phone -port 5554 -no-window -no-snapshot -no-boot-anim -no-audio \
    -gpu swiftshader -no-metrics > "$RUNNER_TEMP/emulator.log" 2>&1 &
pid=$!
trap 'kill "$pid" 2>/dev/null || true' EXIT
for i in {1..100}; do
    kill -0 "$pid"
    if [[ $(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r') == 1 ]]; then break; fi
    sleep 3
done
[[ $(adb shell getprop sys.boot_completed | tr -d '\r') == 1 ]]
echo '::notice::API 35 booted'
stage=install
package=com.aistudio.rtiqa.edu.staging
adb shell input keyevent 82
adb install app/build/outputs/apk/staging/app-staging.apk 2>&1 | tee "$RUNNER_TEMP/install.log"
adb install -t app/build/outputs/apk/androidTest/staging/app-staging-androidTest.apk 2>&1 | tee -a "$RUNNER_TEMP/install.log"
echo '::notice::App and instrumentation APKs installed'
stage=network
for i in {1..40}; do
    if adb shell dumpsys connectivity | grep -w VALIDATED >/dev/null; then break; fi
    sleep 2
done
stage=instrumentation
adb shell am instrument -w -e class com.rtiqa.mobile.CloudRunSmokeTest \
    "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$RUNNER_TEMP/instrumentation.log"
adb logcat -d -b crash > "$RUNNER_TEMP/crash.log"
grep -Fq 'OK (1 test)' "$RUNNER_TEMP/instrumentation.log"
echo '::notice::Android health, database and anonymous Retrofit checks passed'
stage=launch
adb shell am start -W -n "$package/com.rtiqa.mobile.MainActivity" | tee "$RUNNER_TEMP/start.txt"
grep -q '^Status: ok' "$RUNNER_TEMP/start.txt"
sleep 6
adb logcat -d -b crash > "$RUNNER_TEMP/crash.log"
adb shell pidof "$package"
echo '::notice::MainActivity started and app process is alive'
