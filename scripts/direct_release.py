#!/usr/bin/env python3
"""Publish a verified production APK. Never upload source, AAB, credentials or debug builds."""
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile

BUCKET = "rtiqa-global-downloads"
HOST = "https://download.rtiqa.com"
LATEST = "rtiqa-global.apk"
PACKAGE = "com.aistudio.rtiqa.edu"
APK_TYPE = "application/vnd.android.package-archive"
IMMUTABLE = "public, max-age=31536000, immutable"
MUTABLE = "no-store, max-age=0"


def require(condition, message):
    if not condition:
        raise RuntimeError(message)


def digest(path):
    with Path(path).open("rb") as file:
        return hashlib.file_digest(file, "sha256").hexdigest()


def release_metadata(apk, version_name, version_code, certificate):
    require(bool(re.fullmatch(r"(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)", version_name))
            and len(version_name) <= 40, "Invalid stable version name")
    require(bool(re.fullmatch(r"[1-9][0-9]{0,9}", version_code))
            and int(version_code) <= 2100000000, "Invalid version code")
    cert = certificate.replace(":", "").lower()
    require(bool(re.fullmatch(r"[0-9a-f]{64}", cert)), "Invalid pinned signing certificate")
    require(apk.is_file() and apk.stat().st_size > 0, "Missing APK")
    return {"version-name": version_name, "version-code": version_code,
            "sha256": digest(apk), "signing-cert-sha256": cert,
            "application-id": PACKAGE}


class R2:
    def __init__(self, account):
        require(bool(re.fullmatch(r"[0-9a-f]{32}", account)), "Invalid R2 account ID")
        self.endpoint = f"https://{account}.r2.cloudflarestorage.com"
        require(bool(os.getenv("AWS_ACCESS_KEY_ID") and os.getenv("AWS_SECRET_ACCESS_KEY")),
                "Missing dedicated R2 write credentials")

    def call(self, command, *args, absent_ok=False):
        env = dict(os.environ, AWS_DEFAULT_REGION="auto", AWS_PAGER="",
                   AWS_REQUEST_CHECKSUM_CALCULATION="when_required",
                   AWS_RESPONSE_CHECKSUM_VALIDATION="when_required")
        result = subprocess.run(
            ["aws", "--endpoint-url", self.endpoint, "--region", "auto", "--no-cli-pager",
             "s3api", command, "--bucket", BUCKET, *args],
            env=env, text=True, capture_output=True, timeout=300)
        if result.returncode:
            if absent_ok and re.search(r"\((404|NotFound|NoSuchKey)\)", result.stderr):
                return None
            # Do not print credential-bearing diagnostics.
            raise RuntimeError(f"R2 {command} failed (exit {result.returncode})")
        return json.loads(result.stdout or "{}")

    def head(self, key):
        return self.call("head-object", "--key", key, absent_ok=True)

    def put(self, key, apk, metadata, cache, previous):
        condition = ["--if-match", previous["ETag"]] if previous else ["--if-none-match", "*"]
        self.call("put-object", "--key", key, "--body", str(apk),
                  "--metadata", json.dumps(metadata), "--content-type", APK_TYPE,
                  "--content-disposition", 'attachment; filename="rtiqa-global.apk"',
                  "--cache-control", cache, *condition)

    def download(self, key, path):
        self.call("get-object", "--key", key, str(path))


def verify_object(store, key, apk, metadata, cache):
    obj = store.head(key)
    require(obj is not None and obj.get("Metadata") == metadata
            and obj.get("ContentLength") == apk.stat().st_size
            and obj.get("ContentType") == APK_TYPE
            and obj.get("CacheControl") == cache, f"Object metadata mismatch: {key}")
    with tempfile.TemporaryDirectory() as tmp:
        downloaded = Path(tmp) / "check.apk"
        store.download(key, downloaded)
        require(digest(downloaded) == metadata["sha256"], f"Object content mismatch: {key}")


def publish(store, apk, metadata):
    """Immutable version first, then one conditional atomic update of the permanent link."""
    latest = store.head(LATEST)
    code = int(metadata["version-code"])
    versioned = f"releases/{code}/rtiqa-global.apk"
    if latest is not None:
        old = latest.get("Metadata", {})
        require(old.get("application-id") == PACKAGE
                and old.get("signing-cert-sha256") == metadata["signing-cert-sha256"]
                and bool(re.fullmatch(r"[1-9][0-9]{0,9}", old.get("version-code", "")))
                and bool(latest.get("ETag")), "Unexpected previous release identity")
        old_code = int(old["version-code"])
        require(code >= old_code, "Version downgrade rejected")
        if code == old_code:
            require(old == metadata, "Version code already used for different bytes")
    if store.head(versioned) is None:
        store.put(versioned, apk, metadata, IMMUTABLE, None)
    verify_object(store, versioned, apk, metadata, IMMUTABLE)
    if latest is None or int(latest["Metadata"]["version-code"]) < code:
        store.put(LATEST, apk, metadata, MUTABLE, latest)
    verify_object(store, LATEST, apk, metadata, MUTABLE)
    return versioned


def verify_root():
    result = subprocess.run(
        ["curl", "--proto", "=https", "--silent", "--show-error", "--head",
         "--max-time", "30", "--output", os.devnull, "--write-out",
         "%{http_code}\n%{redirect_url}", HOST + "/"],
        text=True, capture_output=True, check=True, timeout=40)
    status, _, destination = result.stdout.partition("\n")
    require(status in ("302", "307") and destination == HOST + "/" + LATEST,
            "Official HTTPS root must redirect to the stable APK path before publishing")


def verify_public(metadata):
    with tempfile.TemporaryDirectory() as tmp:
        target = Path(tmp) / "public.apk"
        headers = Path(tmp) / "headers"
        result = subprocess.run(
            ["curl", "--proto", "=https", "--silent", "--show-error", "--fail",
             "--max-time", "180", "--output", str(target), "--dump-header", str(headers),
             "--write-out", "%{http_code}", HOST + "/" + LATEST],
            capture_output=True, text=True, check=True, timeout=190)
        require(result.stdout == "200", "Public APK did not return HTTP 200")
        require(digest(target) == metadata["sha256"], "Public APK hash mismatch; check CDN cache")
        response = headers.read_text().lower()
        require(bool(re.search(r"(?m)^cache-control: [^\r\n]*no-store", response)),
                "Stable APK URL must not be cached")


def main():
    apk = Path(sys.argv[1])
    metadata = release_metadata(apk, os.environ["RTIQA_VERSION_NAME"],
                                os.environ["RTIQA_VERSION_CODE"],
                                os.environ["RTIQA_APP_SIGNING_CERT_SHA256"])
    verify_root()  # Fail before any storage write if the official domain is not ready.
    store = R2(os.environ["RTIQA_R2_ACCOUNT_ID"])
    versioned = publish(store, apk, metadata)
    verify_public(metadata)
    summary = (f"Official APK: {HOST}/\n"
               f"Version: {metadata['version-name']} ({metadata['version-code']})\n"
               f"SHA-256: {metadata['sha256']}\n"
               f"Versioned APK: {HOST}/{versioned}\n")
    print(summary)
    if os.getenv("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as file:
            file.write(summary)


if __name__ == "__main__":
    main()
