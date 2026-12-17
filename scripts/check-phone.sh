#!/usr/bin/env bash
# Disposable GitHub-hosted runner only. Never install on an attached personal device.
set -euo pipefail
[[ ${GITHUB_ACTIONS:-} == true && ${CI_RUNNER_KIND:-} == github-hosted ]]
export PATH="$ANDROID_HOME/emulator:$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
export ANDROID_SERIAL=emulator-5554
image='system-images;android-35;google_apis;x86_64'
if [[ ! -w /dev/kvm ]]; then sudo chown "$(id -un)" /dev/kvm; fi
sdkmanager --install "$image" >/dev/null
avdmanager create avd -n global-phone -k "$image" --device pixel_6 <<<no
emulator -avd global-phone -port 5554 -no-window -no-snapshot -no-boot-anim -no-audio \
    -gpu swiftshader_indirect -no-metrics > "$RUNNER_TEMP/emulator.log" 2>&1 &
pid=$!
trap 'kill "$pid" 2>/dev/null || true' EXIT
for i in {1..100}; do
    kill -0 "$pid" || { tail -20 "$RUNNER_TEMP/emulator.log"; exit 1; }
    if [[ $(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r') == 1 ]]; then break; fi
    sleep 3
done
[[ $(adb shell getprop sys.boot_completed | tr -d '\r') == 1 ]]
package=com.aistudio.rtiqa.edu.staging
adb install app/build/outputs/apk/staging/app-staging.apk
adb install app/build/outputs/apk/androidTest/staging/app-staging-androidTest.apk
adb shell am instrument -w -e class com.rtiqa.mobile.CloudRunSmokeTest \
    "$package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$RUNNER_TEMP/instrumentation.txt"
grep -Fq 'OK (1 test)' "$RUNNER_TEMP/instrumentation.txt"
adb shell am start -W -n "$package/com.rtiqa.mobile.MainActivity" | tee "$RUNNER_TEMP/start.txt"
grep -q '^Status: ok' "$RUNNER_TEMP/start.txt"
sleep 6
adb shell pidof "$package"
