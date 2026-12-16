#!/usr/bin/env bash
set -euo pipefail
expected=${RTIQA_UPLOAD_CERT_SHA256:?Missing upload certificate fingerprint}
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
echo 'APK signer and ZIP alignment verified'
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
