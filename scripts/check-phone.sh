#!/usr/bin/env bash
# Only a fresh GitHub-hosted Linux runner. Never install on an attached personal device.
set -euo pipefail
[[ ${GITHUB_ACTIONS:-} == true && ${CI_RUNNER_KIND:-} == github-hosted ]]
export JAVA_HOME="${JAVA_HOME_21_X64:-$JAVA_HOME}"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
# avdmanager uses the JVM user.home, while emulator also consults the SDK
# variables. Use a private, identical root for both and keep the SDK itself in place.
HOME=$(mktemp -d "${RUNNER_TEMP:?}/rtiqa-phone.XXXXXXXX")
export HOME
unset ANDROID_SDK_HOME
export XDG_CONFIG_HOME="$HOME/.config"
export ANDROID_USER_HOME="$HOME/.android"
export ANDROID_EMULATOR_HOME="$ANDROID_USER_HOME"
export ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
export AVDMANAGER_OPTS="-Duser.home=$HOME"
mkdir -p "$ANDROID_AVD_HOME"
avd=global-phone
avd_dir="$ANDROID_AVD_HOME/$avd.avd"
image='system-images;android-35;google_apis;x86_64'
image_dir="$ANDROID_HOME/system-images/android-35/google_apis/x86_64"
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
if [[ ! -s "$image_dir/system.img" ]]; then
    # Retry a truncated SDK archive once, keeping the signed APKs and the
    # original SDK source. Never retry a license or instrumentation failure.
    sdk_log="$HOME/sdk-install.log"
    if ! sdkmanager --sdk_root="$ANDROID_HOME" --install "$image" 2>&1 | tee "$sdk_log"; then
        if ! grep -Eqi 'Error reading Zip content|Unexpected end of (file|stream)|timed out|Connection reset|HTTP (429|50[0234])' "$sdk_log"; then
            failure "$LINENO"
            exit 1
        fi
        echo '::notice::Incomplete Android SDK download. Retrying the SDK install once.'
        retry_dir=$(mktemp -d "$HOME/sdk-retry.XXXXXXXX")
        sleep 10
        SDKMANAGER_OPTS="-Duser.home=$retry_dir -Djava.io.tmpdir=$retry_dir" \
            sdkmanager --sdk_root="$ANDROID_HOME" --install "$image"
    fi
fi
test -s "$image_dir/system.img"
stage=AVD-create
avdmanager --verbose create avd --name "$avd" --package "$image" \
    --path "$avd_dir" --device pixel_6 --force <<<no
test -s "$avd_dir/config.ini"
stage=AVD-registration
# Some cmdline-tools releases register in the XDG config directory on Linux.
# Only accept the actual descriptor created under this runner's new home.
if [[ ! -s "$ANDROID_AVD_HOME/$avd.ini" ]]; then
    mapfile -t descriptors < <(find "$HOME" -type f -name "$avd.ini")
    [[ ${#descriptors[@]} -eq 1 ]]
    grep -Fx "path=$avd_dir" "${descriptors[0]}"
    cp "${descriptors[0]}" "$ANDROID_AVD_HOME/$avd.ini"
fi
grep -Fx "path=$avd_dir" "$ANDROID_AVD_HOME/$avd.ini"
emulator -list-avds > "$RUNNER_TEMP/avds.txt"
grep -Fx "$avd" "$RUNNER_TEMP/avds.txt"
echo '::notice::AVD config, absolute path and emulator registration verified'
stage=emulator
adb start-server
adb devices | grep -q '^emulator-5554' && { echo 'Unexpected existing emulator'; exit 1; }
export ANDROID_SERIAL=emulator-5554
emulator -avd "$avd" -port 5554 -no-window -no-snapshot -no-boot-anim -no-audio \
    -gpu swiftshader -no-metrics > "$RUNNER_TEMP/emulator.log" 2>&1 &
pid=$!
trap 'kill "$pid" 2>/dev/null || true' EXIT
for i in {1..100}; do
    if ! kill -0 "$pid" 2>/dev/null; then
        grep -E 'ERROR|PANIC|FATAL' "$RUNNER_TEMP/emulator.log" | tail -10 || true
        failure "$LINENO"
        exit 1
    fi
    if [[ $(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r') == 1 ]]; then break; fi
    sleep 3
done
[[ $(adb shell getprop sys.boot_completed | tr -d '\r') == 1 ]]
[[ $(adb shell getprop ro.build.version.sdk | tr -d '\r') == 35 ]]
echo '::notice::API 35 booted'
stage=install
package=com.aistudio.rtiqa.edu.staging
adb shell input keyevent 82
adb install app/build/outputs/apk/staging/app-staging.apk 2>&1 | tee "$RUNNER_TEMP/install.log"
adb install -t app/build/outputs/apk/androidTest/staging/app-staging-androidTest.apk 2>&1 | tee -a "$RUNNER_TEMP/install.log"
echo '::notice::App and instrumentation APKs installed'
stage=memory-instrumentation
adb shell am instrument -w -e class com.rtiqa.mobile.MemoryGameplaySmokeTest \
    "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$RUNNER_TEMP/instrumentation.log"
grep -Fq 'OK (1 test)' "$RUNNER_TEMP/instrumentation.log"
echo '::notice::Offline memory gameplay, result and replay passed on Android'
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
