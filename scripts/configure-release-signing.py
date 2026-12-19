#!/usr/bin/env python3
"""Owner-workstation setup for the existing Rtiqa signing workflow.

No secret values are printed, committed, or returned to a caller. Audit is the
default. Creation is permitted only after an explicit owner-side inventory of
owner-controlled storage and previous workstations. A Play account is optional.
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
from urllib.parse import quote

REPO = "itqann/rtiqa-global"
APP = "com.aistudio.rtiqa.edu"
ROOT = Path(__file__).resolve().parents[1]
ORIGIN = "https://rtiqa-ktor-api-34871623051.asia-south1.run.app"
SECRETS = ("ANDROID_KEYSTORE_BASE64", "STORE_PASSWORD", "KEY_PASSWORD", "KEY_ALIAS")
ENVIRONMENT = "android-production-release"
CERT = "RTIQA_APP_SIGNING_CERT_SHA256"
LEGACY_CERT = "RTIQA_UPLOAD_CERT_SHA256"
VARIABLES = ("RTIQA_API_ORIGIN", CERT)
REPO_ID = 1499048187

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
    require(args[0] in ("secret", "variable"), "invalid signing operation")
    return run(["gh", *args, "--env", ENVIRONMENT, "--repo", "github.com/" + REPO], data=data)

def api(route, select=None):
    args = ["gh", "api", "--hostname", "github.com", "repos/" + REPO + route]
    if select:
        return run([*args, "--paginate", "--jq", select]).decode().splitlines()
    return json.loads(run(args))

def owner_repo():
    repo = api("")
    require(repo["full_name"].lower() == REPO and repo["id"] == REPO_ID
            and repo["permissions"].get("admin") is True and repo["default_branch"] == "main",
            "use the repository owner's authorized GitHub session")
    return repo

def environment_names(name, kind):
    return set(api("/environments/" + quote(name, safe="") + "/" + kind + "?per_page=100",
                   "." + kind + "[].name"))

def read_variable(name):
    return api("/environments/" + ENVIRONMENT + "/variables/" + name)["value"].strip()

def protected_environment():
    require(owner_repo()["private"] is True, "restore repository privacy before provisioning signing material")
    path = "/environments/" + ENVIRONMENT
    rules = api(path).get("deployment_branch_policy") or {}
    require(rules.get("custom_branch_policies") is True and rules.get("protected_branches") is False,
            "restrict the release environment to the main branch")
    policies = api(path + "/deployment-branch-policies?per_page=100")
    branches = policies["branch_policies"]
    require(policies["total_count"] == len(branches) == 1 and branches[0]["name"] == "main"
            and branches[0].get("type") == "branch", "only main may access the release environment")
    variables = environment_names(ENVIRONMENT, "variables")
    if "RTIQA_RELEASE_ENABLED" in variables:
        require(read_variable("RTIQA_RELEASE_ENABLED") == "false", "disable publication during setup")
    return environment_names(ENVIRONMENT, "secrets"), variables

def fingerprint(value):
    value = value.replace(":", "").strip().lower()
    require(re.fullmatch(r"[a-f0-9]{64}", value), "expected an independently verified SHA-256 certificate fingerprint")
    return value

def inventory(exclude_release=False):
    owner_repo()
    # List names only across all scopes, including inherited organization
    # settings. A failed or incomplete inventory must stop key creation.
    environments = api("/environments?per_page=100", ".environments[].name")
    def names(kind):
        result = set()
        for source in (kind, "organization-" + kind):
            result.update(api("/actions/" + source + "?per_page=100", "." + kind + "[].name"))
        for name in environments:
            if not (exclude_release and name == ENVIRONMENT):
                result.update(environment_names(name, kind))
        return result
    releases = api("/releases?per_page=1")
    return names("secrets"), names("variables"), releases

def previous_identity(secrets, variables, releases):
    markers = set(SECRETS) | {CERT, LEGACY_CERT}
    return bool(releases or (secrets | variables) & markers or
                any(re.search(r"KEYSTORE|SIGNING_KEY|SIGNING_CERT|UPLOAD_CERT", name) for name in secrets | variables))

def private_directory(path):
    require(path.is_absolute() and path.exists() and path.is_dir() and not path.is_symlink(),
            "use an existing absolute owner-controlled directory, not a symlink")
    resolved = path.resolve()
    require(not resolved.is_relative_to(ROOT) and
            not any((ancestor / ".git").exists() for ancestor in (resolved, *resolved.parents)),
            "private files must stay outside any Git checkout")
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
        existing = read_variable(name)
        match = fingerprint(existing) == value if name.endswith("SHA256") else existing.rstrip("/") == value
        require(match, "existing release variable conflicts: " + name)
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
    print("Signing configuration across repository, inherited organization and environment scopes")
    for name in (*SECRETS, *VARIABLES, LEGACY_CERT):
        print(name, "present" if name in secrets or name in variables else "absent")
    print("Prior signing or release markers:", "found" if previous_identity(secrets, variables, releases) else "none")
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
    require(not args.alias.startswith("-"), "invalid key alias")
    primary = private_directory(args.keystore.parent)
    backup = private_directory(args.backup_dir)
    require(primary != backup and not primary.is_relative_to(backup) and not backup.is_relative_to(primary),
            "use an independent private backup location")
    path = primary / args.keystore.name
    require(not path.is_symlink(), "keystore must not be a symlink")
    if args.mode == "create":
        require(not previous_identity(secrets, variables, releases),
                "possible previous signing identity; recover it instead")
        require(args.play_state == "unregistered" and not args.expected_cert and not path.exists(),
                "creation requires no previous key, no Play enrollment and a new path")
        require(not args.play_app_cert and not args.play_upload_cert, "unexpected existing Play certificate")
        require(not any(p.name.lower().endswith((".jks", ".p12", ".keystore", ".pfx"))
                        or p.name.startswith("rtiqa-app-signing-") for folder in (primary, backup) for p in folder.iterdir()),
                "possible previous signing material in owner storage")
        require(input("After checking the owner vault, backups and old workstations, type NO PRIOR KEY: ") == "NO PRIOR KEY",
                "absence of a prior official key was not confirmed")
    else:
        require(path.is_file() and path.stat().st_uid == os.getuid() and
                stat.S_IMODE(path.stat().st_mode) & 0o077 == 0, "existing keystore must be owner-private")
        fingerprint(args.expected_cert)

    require(not any(parent in {Path("/tmp"), Path("/var/tmp"), Path("/dev/shm")} for parent in
                    (primary, *primary.parents, backup, *backup.parents)) or args.mode != "create",
            "create the production key only on durable owner storage")
    verify_backup_recipient(args.backup_recipient)
    target_secrets, target_variables = protected_environment()
    if args.mode == "existing" or "RTIQA_RELEASE_ENABLED" in variables:
        other_secrets, other_vars, _ = inventory(exclude_release=True)
        require(not previous_identity(other_secrets, other_vars, []) and
                "RTIQA_RELEASE_ENABLED" not in other_vars,
                "review signing settings outside the protected release environment")
    if "RTIQA_API_ORIGIN" in target_variables:
        require(read_variable("RTIQA_API_ORIGIN").rstrip("/") == ORIGIN, "unexpected environment API origin")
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

    for name in (CERT, LEGACY_CERT):
        if name in target_variables:
            require(fingerprint(read_variable(name)) == cert, "conflicting pinned certificate")
    require(path.stat().st_size <= 36 * 1024, "keystore exceeds the encoded GitHub secret size limit")
    encrypted_backup(path, backup, args.backup_recipient, cert)
    require(input("Confirm the two passwords are saved in the owner-controlled password vault; type VAULT VERIFIED: ") == "VAULT VERIFIED",
            "password recovery not confirmed")

    # Do not overwrite existing write-only secrets. The signed-build preflight
    # verifies their actual compatibility. Partial setup can resume in existing mode.
    require(protected_environment() == (target_secrets, target_variables)
            and inventory() == (secrets, variables, releases), "configuration changed during setup")
    ensure_variable(CERT, cert, target_variables)
    ensure_variable("RTIQA_API_ORIGIN", ORIGIN, target_variables)
    ensure_variable("RTIQA_RELEASE_ENABLED", "false", target_variables)
    values = {"ANDROID_KEYSTORE_BASE64": base64.b64encode(path.read_bytes()),
              "STORE_PASSWORD": env["STORE_PASSWORD"].encode(),
              "KEY_PASSWORD": env["KEY_PASSWORD"].encode(),
              "KEY_ALIAS": args.alias.encode()}
    for name, value in values.items():
        if name not in target_secrets:
            gh("secret", "set", name, data=value)
            print(name, "configured")
        else:
            print(name, "preserved")
    saved_secrets, saved_variables = protected_environment()
    require(set(SECRETS) <= saved_secrets and {*VARIABLES, "RTIQA_RELEASE_ENABLED"} <= saved_variables and
            fingerprint(read_variable(CERT)) == cert and read_variable("RTIQA_API_ORIGIN").rstrip("/") == ORIGIN,
            "protected release configuration incomplete")
    print("Application:", APP)
    print("Public app signing certificate SHA-256:", cert)
    print("Protected signing settings saved. Publication remains disabled.")

if __name__ == "__main__":
    main()
