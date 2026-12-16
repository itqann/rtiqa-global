#!/usr/bin/env python3
"""Operator entry point. Default is offline. No trigger, traffic or platform mutation."""
import argparse
import base64
import getpass
import http.client
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import warnings

HERE = Path(__file__).resolve().parent
PROJECT = "gen-lang-client-0307115404"
REF = "utihaatmnfqtlugrhpkj"
REGION = "asia-south1"
ROOT = f"projects/{PROJECT}/locations/{REGION}"
SERVICE = f"{ROOT}/services/rtiqa-ktor-api"
RUNTIME = f"rtiqa-cloud-run-runtime@{PROJECT}.iam.gserviceaccount.com"
FIELDS = ("SUPABASE_URL", "SUPABASE_PUBLISHABLE_KEY", "DATABASE_URL", "DATABASE_USER", "DATABASE_PASSWORD")
PREFIX = "RTIQA_ANDROID_"
ACCESS = "secretmanager.versions.access"
LABEL = {"application": "rtiqa-global-android", "supabase": REF}


def require(ok, message):
    if not ok:
        raise SystemExit(message)


def request(host, path, body=None, missing=False, headers=None):
    # No redirects, shell substitution, debug output or untrusted endpoint.
    conn = http.client.HTTPSConnection(host, timeout=20)
    try:
        conn.request("GET" if body is None else "POST", "/" + path,
                     None if body is None else json.dumps(body),
                     {"Content-Type": "application/json", **headers})
        response = conn.getresponse()
        if missing and response.status == 404:
            return None
        require(200 <= response.status < 300, f"STOP {host} HTTP_{response.status}")
        return json.loads(response.read() or b"{}")
    finally:
        conn.close()


def google(service, path, body=None, missing=False):
    return request(service + ".googleapis.com", path, body, missing,
                   {"Authorization": "Bearer " + TOKEN})


def permission(email, resource, action):
    result = google("policytroubleshooter", "v1/iam:troubleshoot", {
        "accessTuple": {"principal": email, "fullResourceName": resource, "permission": action}})
    state = result.get("access")
    require(state in ("GRANTED", "NOT_GRANTED"), "STOP unresolved IAM " + action)
    return state == "GRANTED"


def audit(region):
    require(re.fullmatch(r"global|[a-z]+-[a-z]+[0-9]+", region), "Invalid trigger region")
    trigger = google("cloudbuild", f"v1/projects/{PROJECT}/locations/{region}/triggers/rtiqa-ktor-api-deploy")
    builder = trigger.get("serviceAccount", "").split("/")[-1]
    if not builder:
        builder = google("cloudbuild", f"v1/projects/{PROJECT}/locations/{region}/defaultServiceAccount").get("serviceAccountEmail","").split("/")[-1]
    require(re.fullmatch(r"[a-z0-9-]+@[a-z0-9.-]+gserviceaccount.com", builder) and builder != RUNTIME,
            "STOP missing or shared builder")
    require(trigger.get("approvalConfig", {}).get("approvalRequired") and not trigger.get("disabled")
            and trigger.get("filename") == "cloudbuild.yaml", "STOP trigger changed")
    service = google("run", "v2/" + SERVICE)
    spec = service["template"]
    require(spec.get("serviceAccount") == RUNTIME and len(spec["containers"]) == 1,
            "STOP unexpected service identity or sidecar")
    print("Runtime state", service.get("terminalCondition", {}).get("state", "UNKNOWN"),
          "revision limit", spec.get("scaling", {}).get("maxInstanceCount", "default"))
    number = google("cloudresourcemanager", f"v1/projects/{PROJECT}")["projectNumber"]
    for action, target in (
        ("run.services.get", "//run.googleapis.com/" + SERVICE),
        ("run.services.update", "//run.googleapis.com/" + SERVICE),
        ("iam.serviceAccounts.actAs", f"//iam.googleapis.com/projects/{PROJECT}/serviceAccounts/{RUNTIME}"),
        ("logging.logEntries.create", f"//cloudresourcemanager.googleapis.com/projects/{number}"),
        *((f"artifactregistry.repositories.{op}Artifacts", f"//artifactregistry.googleapis.com/{ROOT}/repositories/rtiqa")
          for op in ("upload", "download"))):
        require(permission(builder, target, action), "STOP build missing " + action)
    old = set(FIELDS)
    for env in spec["containers"][0].get("env", []):
        ref = env.get("valueSource", {}).get("secretKeyRef", {}).get("secret")
        if ref:
            require(ref.split("/")[-1] == ref or ref.startswith((f"projects/{PROJECT}/secrets/", f"projects/{number}/secrets/")),
                    "STOP cross-project reference")
            if ref.split("/")[-1] not in [PREFIX + k for k in FIELDS]:
                old.add(ref.split("/")[-1])
    require(not spec.get("volumes"), "STOP review mounted volumes")
    for name in sorted(old):
        for account in (builder, RUNTIME):
            require(not permission(account, f"//secretmanager.googleapis.com/projects/{number}/secrets/{name}", ACCESS),
                    "STOP legacy access present. Isolate the Android identity without modifying platform grants.")
    print("Required build permissions confirmed. Checked legacy secret references denied.")
    return builder, number


def inventory(builder, number):
    pending = {}
    for field in FIELDS:
        name = PREFIX + field
        path = f"v1/projects/{PROJECT}/secrets/{name}"
        info = google("secretmanager", path, missing=True)
        if info is not None:
            require(info.get("labels") == LABEL, "STOP unowned name " + name)
            versions = google("secretmanager", path + "/versions")
            require(not versions.get("nextPageToken"), "STOP unexpected versions")
            items = versions.get("versions", [])
            require(not items or (len(items) == 1 and items[0]["name"].endswith("/versions/1")
                                  and items[0]["state"] == "ENABLED"), "STOP review pinned version " + name)
            policy = google("secretmanager", path + ":getIamPolicy?options.requestedPolicyVersion=3")
            for binding in policy.get("bindings", []):
                require(binding == {"role":"roles/secretmanager.secretAccessor",
                                    "members":["serviceAccount:" + RUNTIME]}, "STOP unexpected secret grant " + name)
            resource = f"//secretmanager.googleapis.com/projects/{number}/secrets/{name}"
            require(not permission(builder, resource, ACCESS), "STOP builder can read runtime secret")
            readable = permission(RUNTIME, resource, ACCESS)
            require(not readable or policy.get("bindings"), "STOP inherited secret access")
            if items and readable:
                print(name, "pinned v1, runtime access verified")
                continue
            pending[field] = (path, False, not items, not policy.get("bindings"))
        else:
            pending[field] = (path, True, True, True)
        print(name, "pending")
    return pending


def provision(pending, builder, number):
    if not pending:
        return
    require(sys.stdin.isatty(), "Interactive terminal required")
    warnings.simplefilter("error", getpass.GetPassWarning)
    values = {}
    if any(entry[2] for entry in pending.values()):
        key = getpass.getpass("Android Supabase publishable key: ")
        require(re.fullmatch(r"sb_publishable_[A-Za-z0-9_-]{12,}", key), "Invalid key format")
        settings = request(REF + ".supabase.co", "auth/v1/settings", headers={"apikey":key})
        require(settings.get("mailer_autoconfirm") is False and settings.get("external", {}).get("email")
                and not settings.get("external", {}).get("anonymous_users_enabled"), "STOP review Auth settings")
        password = getpass.getpass("Provisioned rtiqa_runtime password: ")
        require(len(password) >= 24 and password == getpass.getpass("Repeat password: "), "Invalid password")
        host = input("Verified ap-south-1 pooler hostname from Connect: ").strip()
        require(re.fullmatch(r"aws-[0-9]+-ap-south-1\.pooler\.supabase\.com", host), "Invalid endpoint")
        user = "rtiqa_runtime." + REF
        # Verify the credential against the pinned direct host before storing it.
        cert = os.environ.get("PGSSLROOTCERT","")
        require(Path(cert).is_absolute() and Path(cert).is_file(), "Missing pinned root")
        env = {k:v for k,v in os.environ.items() if not k.startswith("PG")}
        env.update(PGSSLMODE="verify-full", PGSSLROOTCERT=cert, PGCONNECT_TIMEOUT="8",
                   PGHOST=f"db.{REF}.supabase.co", PGUSER="rtiqa_runtime",
                   PGDATABASE="postgres")
        require(not any(c in password for c in "\r\n\x00"), "Invalid password format")
        fd = os.memfd_create("pgpass")
        try:
            os.fchmod(fd, 0o600)
            escaped = password.replace("\\","\\\\").replace(":", "\\:")
            os.write(fd, f"{env['PGHOST']}:5432:postgres:rtiqa_runtime:{escaped}\n".encode())
            os.lseek(fd,0,0)
            env["PGPASSFILE"] = f"/proc/self/fd/{fd}"
            probe = subprocess.run(["psql","-XAtw","-c","SELECT current_user,count(*) FROM mobile.schema_history"],
                                   env=env, capture_output=True, pass_fds=(fd,), timeout=15)
        finally:
            os.close(fd)
        require(probe.returncode == 0 and probe.stdout.strip() == b"rtiqa_runtime|13", "STOP credential or schema check failed")
        values = dict(zip(FIELDS, (f"https://{REF}.supabase.co", key,
                                     f"postgresql://{host}:6543/postgres", user, password)))
    for field, (path, create, populate, grant) in pending.items():
        if create:
            google("secretmanager", f"v1/projects/{PROJECT}/secrets?secretId={PREFIX}{field}",
                   {"labels":LABEL,"replication":{"automatic":{}}})
    # Recheck effective permissions on all newly created empty containers before storing any value.
    pending = inventory(builder, number)
    for field, (path, create, populate, grant) in pending.items():
        require(not create, "STOP metadata unavailable")
        if grant:
            policy = google("secretmanager", path + ":getIamPolicy?options.requestedPolicyVersion=3")
            require(not policy.get("bindings") and policy.get("etag"), "STOP concurrent policy change")
            policy["bindings"] = [{"role":"roles/secretmanager.secretAccessor","members":["serviceAccount:"+RUNTIME]}]
            google("secretmanager", path + ":setIamPolicy", {"policy":policy})
        if populate:
            require(not google("secretmanager", path + "/versions").get("versions"), "STOP concurrent version")
            encoded = base64.b64encode(values[field].encode()).decode()
            result = google("secretmanager", path + ":addVersion", {"payload":{"data":encoded}})
            require(result["name"].endswith("/versions/1"), "STOP version conflict")
    require(not inventory(builder, number), "STOP verify propagation using audit")


def alerts(channel):
    require(re.fullmatch(r"[0-9]+", channel), "Existing notification channel ID required")
    target = f"projects/{PROJECT}/notificationChannels/{channel}"
    root = f"v3/projects/{PROJECT}/alertPolicies"
    info = google("monitoring", "v3/" + target)
    require(info.get("enabled") and info.get("verificationStatus") != "UNVERIFIED", "Invalid notification channel")
    current = google("monitoring", root)
    require(not current.get("nextPageToken"), "STOP review paginated alert inventory")
    for file in sorted(HERE.glob("alert-*.json")):
        doc = json.loads(file.read_text())
        matches = [p for p in current.get("alertPolicies",[]) if p["displayName"] == doc["displayName"]]
        if matches:
            require(len(matches) == 1 and matches[0].get("enabled") and
                    matches[0].get("notificationChannels") == [target] and
                    [c["conditionThreshold"] for c in matches[0]["conditions"]] ==
                    [c["conditionThreshold"] for c in doc["conditions"]], "STOP conflicting existing alert")
            continue
        doc.update(notificationChannels=[target], enabled=True)
        google("monitoring",root,doc)


def main():
    global TOKEN
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", nargs="?", choices=["plan","audit","migrate","secrets","alerts","backup"], default="plan")
    parser.add_argument("--region", default="global", help="Existing trigger region")
    parser.add_argument("--channel", default="")
    parser.add_argument("--approve", default="")
    args = parser.parse_args()
    print(PROJECT, REF, args.mode)
    if args.mode == "plan":
        print("Offline. audit -> migrate -> assign runtime password -> secrets -> alerts -> backup. No deployment.")
        return
    if args.mode != "audit":
        require(args.approve == args.mode + "-" + REF, "STOP explicit phase approval required")
    if args.mode == "backup":
        subprocess.run(["bash",HERE/"project-db.sh","backup"],check=True)
        return
    TOKEN = subprocess.run(["gcloud","auth","print-access-token","--quiet"],capture_output=True,
                           text=True,check=True).stdout.strip()
    builder, number = audit(args.region)
    pending = inventory(builder, number)
    if args.mode == "migrate":
        subprocess.run(["bash",HERE/"project-db.sh","apply"],check=True,
                       env=dict(os.environ, APPROVED_PROJECT_REF=REF))
    elif args.mode == "secrets":
        provision(pending,builder,number)
    elif args.mode == "alerts":
        require(not pending, "STOP incomplete secret provisioning")
        alerts(args.channel)
    elif args.mode == "audit":
        require(not pending, "Preflight complete, secrets pending")


if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        sys.exit("STOP " + type(exc).__name__ + " (details suppressed)")
