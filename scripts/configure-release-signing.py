#!/usr/bin/env python3
"""Owner-workstation setup for the existing Rtiqa signing workflow.

No secret values are printed, committed, or returned to a caller. Audit is the
default. Creation is permitted only after an explicit owner-side inventory of
Play Console, the existing credential vault and previous workstations.
"""
import argparse
import base64
import getpass
import hashlib
import hmac
import json
import os
from pathlib import Path
import re
import stat
import subprocess
import sys
import tempfile
import zipfile

REPO = "itqann/rtiqa-global"
APP = "com.aistudio.rtiqa.edu"
ROOT = Path(__file__).resolve().parents[1]
ORIGIN = "https://rtiqa-ktor-api-34871623051.asia-south1.run.app"
SECRETS = ("ANDROID_KEYSTORE_BASE64", "STORE_PASSWORD", "KEY_PASSWORD", "KEY_ALIAS")
VARIABLES = ("RTIQA_API_ORIGIN", "RTIQA_UPLOAD_CERT_SHA256")

def require(condition, message):
    if not condition:
        raise SystemExit("STOP: " + message)

def run(args, data=None, env=None):
    try:
        result = subprocess.run(args, input=data, stdout=subprocess.PIPE,
                                stderr=subprocess.PIPE, env=env, timeout=120, check=False)
    except (OSError, subprocess.TimeoutExpired):
        raise SystemExit("STOP: required local tool is unavailable: " + args[0])
    require(result.returncode == 0, "local operation failed: " + args[0] + "; inspect privately")
    return result.stdout

def gh(*args, data=None):
    return run(["gh", *args, "--repo", REPO], data=data)

def fingerprint(value):
    value = value.replace(":", "").strip().lower()
    require(re.fullmatch(r"[a-f0-9]{64}", value), "expected an independently verified SHA-256 certificate fingerprint")
    return value

def inventory():
    repo = json.loads(run(["gh", "repo", "view", REPO, "--json", "nameWithOwner,viewerPermission"]))
    require(repo["nameWithOwner"].lower() == REPO and repo["viewerPermission"] == "ADMIN",
            "use the repository owner's authorized GitHub session")
    secrets = {row["name"] for row in json.loads(gh("secret", "list", "--json", "name"))}
    variables = {row["name"] for row in json.loads(gh("variable", "list", "--json", "name"))}
    releases = json.loads(gh("release", "list", "--limit", "1", "--json", "tagName"))
    return secrets, variables, releases

def private_directory(path):
    require(path.is_absolute() and path.exists() and path.is_dir() and not path.is_symlink(),
            "use an existing absolute owner-controlled directory, not a symlink")
    resolved = path.resolve()
    require(not resolved.is_relative_to(ROOT), "private files must stay outside the Git checkout")
    mode = path.stat()
    require(mode.st_uid == os.getuid() and stat.S_IMODE(mode.st_mode) & 0o077 == 0,
            "directory must belong to the current owner and be private (0700)")
    return resolved

def password(label, confirm=False):
    first = getpass.getpass(label)
    require(bool(first), "empty password")
    if confirm:
        require(len(first) >= 16 and first == getpass.getpass("Confirm password: "),
                "new passwords must match and contain at least 16 characters")
    return first

def validate_play(state, cert, app_cert, upload_cert):
    if state == "unregistered":
        require(not app_cert and not upload_cert, "unregistered app must not have existing Play certificates")
    else:
        require(fingerprint(app_cert) == cert, "Play app signing certificate differs from the direct APK")
        require(fingerprint(upload_cert) == cert,
                "Play has a distinct upload certificate; the present single-key workflow cannot sign that AAB")

def verify_key(path, alias, env):
    cert = run(["keytool", "-exportcert", "-keystore", str(path), "-alias", alias,
                "-storepass:env", "STORE_PASSWORD"], env=env)
    require(bool(cert), "keystore certificate is missing")
    # An exported certificate alone does not prove the private key is accessible.
    with tempfile.TemporaryDirectory(prefix="rtiqa-signing-check-") as temp:
        jar = Path(temp) / "challenge.jar"
        with zipfile.ZipFile(jar, "w") as archive:
            archive.writestr("challenge.txt", os.urandom(32))
        run(["jarsigner", "-keystore", str(path), "-storepass:env", "STORE_PASSWORD",
             "-keypass:env", "KEY_PASSWORD", str(jar), alias], env=env)
        run(["jarsigner", "-verify", str(jar)], env=env)
    return hashlib.sha256(cert).hexdigest()

def verify_backup_recipient(recipient):
    require(re.fullmatch(r"[A-Fa-f0-9]{40}|[A-Fa-f0-9]{64}", recipient),
            "use the independently verified owner backup GPG fingerprint")
    rows = run(["gpg", "--batch", "--with-colons", "--fingerprint", "--list-secret-keys", recipient])
    require(any(line.startswith("fpr:") and line.split(":")[9].upper() == recipient.upper()
                for line in rows.decode().splitlines()), "owner backup key not available for recovery verification")

def encrypted_backup(path, backup_dir, recipient, cert):
    verify_backup_recipient(recipient)
    target = backup_dir / ("rtiqa-app-signing-" + cert[:16] + ".gpg")
    require(not target.is_symlink(), "backup target must not be a symlink")
    if not target.exists():
        with tempfile.TemporaryDirectory(dir=backup_dir) as temp:
            encrypted = Path(temp) / "signing.gpg"
            run(["gpg", "--batch", "--recipient", recipient, "--encrypt",
                 "--output", str(encrypted), str(path)])
            encrypted.chmod(0o600)
            restored = run(["gpg", "--batch", "--decrypt", str(encrypted)])
            require(hmac.compare_digest(hashlib.sha256(restored).digest(), hashlib.sha256(path.read_bytes()).digest()),
                    "encrypted backup failed recovery verification")
            # Never overwrite a previously saved key backup.
            os.link(encrypted, target)
    require(target.is_file() and stat.S_IMODE(target.stat().st_mode) & 0o077 == 0,
            "backup is not a private regular file")
    restored = run(["gpg", "--batch", "--decrypt", str(target)])
    require(hmac.compare_digest(hashlib.sha256(restored).digest(), hashlib.sha256(path.read_bytes()).digest()),
            "existing encrypted backup does not match the signing key")
    print("Owner encrypted backup: recovery verified")

def ensure_variable(name, value, present):
    if name in present:
        existing = gh("variable", "get", name).decode().strip()
        match = fingerprint(existing) == value if name.endswith("SHA256") else existing.rstrip("/") == value
        require(match, "existing repository variable conflicts: " + name)
    else:
        gh("variable", "set", name, data=value.encode())

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mode", choices=("audit", "existing", "create"), default="audit", nargs="?")
    parser.add_argument("--keystore", type=Path)
    parser.add_argument("--backup-dir", type=Path)
    parser.add_argument("--backup-recipient")
    parser.add_argument("--alias", default="upload")
    parser.add_argument("--expected-cert", default="")
    parser.add_argument("--play-state", choices=("unregistered", "same-key"))
    parser.add_argument("--play-app-cert", default="")
    parser.add_argument("--play-upload-cert", default="")
    args = parser.parse_args()
    secrets, variables, releases = inventory()
    print("Signing configuration (names only):")
    for name in (*SECRETS, *VARIABLES):
        print(name, "present" if name in secrets or name in variables else "not configured at repository level")
    print("GitHub release history:", "present" if releases else "none")
    if args.mode == "audit":
        return
    require(sys.stdin.isatty() and sys.stderr.isatty(), "use a trusted interactive owner workstation, never CI")
    require(not os.environ.get("GITHUB_ACTIONS"), "never create or import an owner key in CI")
    require(os.name == "posix", "use a trusted POSIX owner workstation")
    require(args.keystore and args.backup_dir and args.backup_recipient and args.play_state,
            "keystore, encrypted backup recipient and verified Play enrollment state are required")
    require(re.fullmatch(r"[A-Za-z0-9_.-]{1,64}", args.alias), "invalid key alias")
    require((ROOT / "core-network/api-origin.txt").read_text().strip() == ORIGIN, "unexpected API origin")
    os.umask(0o077)
    primary = private_directory(args.keystore.parent)
    backup = private_directory(args.backup_dir)
    require(primary != backup and not primary.is_relative_to(backup) and not backup.is_relative_to(primary),
            "use an independent private backup location")
    path = primary / args.keystore.name
    require(not path.is_symlink(), "keystore must not be a symlink")
    verify_backup_recipient(args.backup_recipient)
    if args.mode == "create":
        require(not releases and not (set(SECRETS) & secrets) and "RTIQA_UPLOAD_CERT_SHA256" not in variables,
                "possible previous signing identity; recover it instead")
        require(args.play_state == "unregistered" and not args.expected_cert and not path.exists(),
                "creation requires no previous key, no Play enrollment and a new path")
        require(not args.play_app_cert and not args.play_upload_cert, "unexpected existing Play certificate")
        require(input("After checking Play Console, the credential vault and all prior workstations, type NO PRIOR KEY: ") == "NO PRIOR KEY",
                "absence of a prior official key was not confirmed")
    else:
        require(path.is_file() and path.stat().st_uid == os.getuid() and
                stat.S_IMODE(path.stat().st_mode) & 0o077 == 0, "existing keystore must be owner-private")
        fingerprint(args.expected_cert)

    env = dict(os.environ, STORE_PASSWORD=password("Keystore password: ", args.mode == "create"),
               KEY_PASSWORD=password("Private key password: ", args.mode == "create"))
    if args.mode == "create":
        require(env["STORE_PASSWORD"] != env["KEY_PASSWORD"], "use distinct strong passwords")
        run(["keytool", "-genkeypair", "-storetype", "JKS", "-keystore", str(path), "-alias", args.alias,
             "-keyalg", "RSA", "-keysize", "4096", "-validity", "12000",
             "-dname", "CN=Rtiqa Global,O=Rtiqa", "-storepass:env", "STORE_PASSWORD",
             "-keypass:env", "KEY_PASSWORD"], env=env)
        path.chmod(0o600)
    cert = verify_key(path, args.alias, env)
    if args.mode == "existing":
        require(cert == fingerprint(args.expected_cert), "existing key differs from the trusted app certificate")
    validate_play(args.play_state, cert, args.play_app_cert, args.play_upload_cert)

    # Verify conflicting public identity before writing any repository setting.
    if "RTIQA_UPLOAD_CERT_SHA256" in variables:
        require(fingerprint(gh("variable", "get", "RTIQA_UPLOAD_CERT_SHA256").decode()) == cert,
                "repository certificate is already pinned to a different key")
    if "RTIQA_API_ORIGIN" in variables:
        require(gh("variable", "get", "RTIQA_API_ORIGIN").decode().strip().rstrip("/") == ORIGIN,
                "repository API origin conflicts")
    encrypted_backup(path, backup, args.backup_recipient, cert)
    require(input("Confirm the two passwords are saved in the owner-controlled password vault; type VAULT VERIFIED: ") == "VAULT VERIFIED",
            "password recovery not confirmed")

    # Do not overwrite existing write-only secrets. The signed-build preflight
    # verifies their actual compatibility. Partial setup can resume in existing mode.
    ensure_variable("RTIQA_UPLOAD_CERT_SHA256", cert, variables)
    ensure_variable("RTIQA_API_ORIGIN", ORIGIN, variables)
    values = {"ANDROID_KEYSTORE_BASE64": base64.b64encode(path.read_bytes()),
              "STORE_PASSWORD": env["STORE_PASSWORD"].encode(),
              "KEY_PASSWORD": env["KEY_PASSWORD"].encode(),
              "KEY_ALIAS": args.alias.encode()}
    for name, value in values.items():
        if name not in secrets:
            gh("secret", "set", name, data=value)
            print(name, "configured")
        else:
            print(name, "preserved")
    print("Application:", APP)
    print("Public app signing certificate SHA-256:", cert)
    print("Setup saved; run the existing signed release preflight. No tag, release or deployment was created.")

if __name__ == "__main__":
    main()
