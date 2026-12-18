#!/usr/bin/env bash
set -euo pipefail
# Only the manually dispatched main workflow can authorize an official package.
# The legacy tag workflow must never publish, even if older secrets still exist.
if [[ ${1:-} == --rehearsal ]]; then
    [[ $# == 1 && ${KEY_ALIAS:-} == rehearsal && ${GITHUB_REF_TYPE:-} != tag ]]
elif [[ ${GITHUB_ACTIONS:-} == true ]]; then
    [[ $# == 0 && "$GITHUB_EVENT_NAME" == workflow_dispatch && "$GITHUB_REF" == refs/heads/main &&
       "$GITHUB_REPOSITORY" == itqann/rtiqa-global &&
       "$GITHUB_WORKFLOW_REF" == itqann/rtiqa-global/.github/workflows/release.yml@refs/heads/main ]]
fi
# The direct channel passes the application certificate under the historical
# verifier input name. A future Play upload key is not an APK identity.
expected=${RTIQA_APP_SIGNING_CERT_SHA256:-${RTIQA_UPLOAD_CERT_SHA256:?Missing application certificate fingerprint}}
expected=${expected//:/}
expected=${expected,,}
[[ $expected =~ ^[0-9a-f]{64}$ ]]
tools="${ANDROID_HOME:?}/build-tools/36.0.0"
apk=app/build/outputs/apk/release/app-release.apk
bundle=app/build/outputs/bundle/release/app-release.aab
java scripts/VerifyBundle.java "$bundle" "$expected"
certs=$("$tools/apksigner" verify --print-certs "$apk")
actual=$(sed -nE 's/^Signer #[0-9]+ certificate SHA-256 digest: //p' <<<"$certs")
[[ $actual == "$expected" ]] || { echo 'Unexpected APK signer' >&2; exit 1; }
"$tools/zipalign" -c -P 16 4 "$apk"
# Keep the production application identity, increasing version code, and the one reviewed HTTPS origin.
: "${RTIQA_VERSION_CODE:?Missing release version code}"
: "${RTIQA_VERSION_NAME:?Missing release version name}"
export RTIQA_API_ORIGIN="${RTIQA_API_ORIGIN:-$(cat core-network/api-origin.txt)}"
badging=$("$tools/aapt" dump badging "$apk")
[[ "$RTIQA_VERSION_CODE" =~ ^[1-9][0-9]{0,9}$ && "$RTIQA_VERSION_CODE" -le 2100000000 ]]
[[ "${RTIQA_VERSION_NAME#v}" =~ ^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)$ ]]
expected_package="package: name='com.aistudio.rtiqa.edu' versionCode='$RTIQA_VERSION_CODE' versionName='${RTIQA_VERSION_NAME#v}'"
[[ "$badging" == "$expected_package"* ]] || { echo 'Unexpected Android package or version' >&2; exit 1; }
if grep -q '^application-debuggable' <<<"$badging"; then
    echo 'STOP release APK is debuggable' >&2; exit 1
fi
grep -F "uses-permission: name='android.permission.INTERNET'" <<<"$badging"
python3 - "$apk" "$bundle" <<'PY'
import os
import pathlib
import sys
import zipfile

origin = pathlib.Path("core-network/api-origin.txt").read_bytes().strip()
if os.environ["RTIQA_API_ORIGIN"].rstrip("/").encode() != origin:
    raise SystemExit("STOP unexpected production origin")
for filename in sys.argv[1:]:
    with zipfile.ZipFile(filename) as archive:
        dex = [archive.read(n) for n in archive.namelist() if n.endswith(".dex")]
        if not any(origin + b"/" in d for d in dex) or any(b"unconfigured.invalid" in d for d in dex):
            raise SystemExit("STOP missing production API origin in release package")
print("Release APK identity, version, origin, signer and ZIP alignment verified")
PY
# ZIP alignment alone does not check the ELF load segments used on 16 KB devices.
python3 - "$apk" "$bundle" <<'PY'
import re
import subprocess
import sys
import tempfile
import zipfile

for path in sys.argv[1:]:
    with zipfile.ZipFile(path) as archive:
        for name in archive.namelist():
            if not re.fullmatch(r'(?:[^/]+/)?lib/(?:arm64-v8a|x86_64)/[^/]+\.so', name):
                continue
            with tempfile.NamedTemporaryFile() as lib:
                lib.write(archive.read(name))
                lib.flush()
                headers = subprocess.check_output(['readelf', '-lW', lib.name], text=True)
                loads = [line.split() for line in headers.splitlines() if line.strip().startswith('LOAD ')]
                if not loads or any(int(row[-1], 16) < 16384 or
                                    (int(row[1], 16) - int(row[2], 16)) % 16384 for row in loads):
                    raise SystemExit(f'Invalid 16 KB ELF alignment in {name}')
print('64-bit ELF alignment verified')
PY
