#!/usr/bin/env bash
# Exercise the production package format without any production credentials.
# No output from this rehearsal is a distributable release.
set -euo pipefail
umask 077
work=$(mktemp -d "${RUNNER_TEMP:-/tmp}/rtiqa-rehearsal.XXXXXXXX")
trap 'rm -rf -- "$work"' EXIT
export KEYSTORE_PATH="$work/rehearsal.jks" KEY_ALIAS=rehearsal
STORE_PASSWORD=$(openssl rand -hex 24)
KEY_PASSWORD=$(openssl rand -hex 24)
export STORE_PASSWORD KEY_PASSWORD
keytool -genkeypair -storetype JKS -keystore "$KEYSTORE_PATH" -alias "$KEY_ALIAS" \
    -keyalg RSA -keysize 3072 -validity 1 -dname 'CN=Non-production package test' \
    -storepass:env STORE_PASSWORD -keypass:env KEY_PASSWORD
RTIQA_UPLOAD_CERT_SHA256=$(keytool -exportcert -alias "$KEY_ALIAS" -keystore "$KEYSTORE_PATH" \
    -storepass:env STORE_PASSWORD | sha256sum | cut -d' ' -f1)
export RTIQA_UPLOAD_CERT_SHA256 RTIQA_VERSION_CODE=1 RTIQA_VERSION_NAME=1.0.0
export RTIQA_API_ORIGIN
RTIQA_API_ORIGIN=$(cat core-network/api-origin.txt)
bash ./gradlew --no-daemon --no-configuration-cache --no-build-cache :app:assembleRelease :app:bundleRelease
unset STORE_PASSWORD KEY_PASSWORD
rm -f -- "$KEYSTORE_PATH"
bash scripts/verify-release.sh --rehearsal
echo "Non-production APK and AAB passed. No application signing credentials or public uploads used."
