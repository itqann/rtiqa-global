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
        if response.status == 403 and host == "policytroubleshooter.googleapis.com":
            raise SystemExit("STOP IAM_UNVERIFIED HTTP_403. Check the audit caller, Policy Troubleshooter API, "
                             "serviceusage.services.use on the quota project and policy visibility. "
                             "Use an authorized IAM reviewer. Do not grant the workload extra roles.")
        if missing and response.status == 404:
            return None
        require(200 <= response.status < 300, f"STOP {host} HTTP_{response.status}")
        return json.loads(response.read() or b"{}")
    finally:
        conn.close()


def google(service, path, body=None, missing=False):
    headers = {"Authorization": "Bearer " + TOKEN}
    if service == "policytroubleshooter":
        headers["X-Goog-User-Project"] = PROJECT
    return request(service + ".googleapis.com", path, body, missing, headers)


def explanation_error(node):
    if isinstance(node, list):
        return any(explanation_error(item) for item in node)
    if isinstance(node, dict):
        return any((key in ("error", "errors") and value != []) or explanation_error(value)
                   for key, value in node.items())
    return False


def permission(email, resource, action):
    result = google("policytroubleshooter", "v3/iam:troubleshoot", {
        "accessTuple": {"principal": email, "fullResourceName": resource, "permission": action}})
    overall = result.get("overallAccessState")
    allow = (result.get("allowPolicyExplanation") or {}).get("allowAccessState")
    deny = (result.get("denyPolicyExplanation") or {}).get("denyAccessState")
    failed = explanation_error(result)
    # A deny overriding an allow is effective denial, but still an excessive
    # allow binding for our isolation checks. Do not certify that as least privilege.
    if not failed and deny == "DENY_ACCESS_STATE_NOT_DENIED":
        if overall == "CAN_ACCESS" and allow == "ALLOW_ACCESS_STATE_GRANTED":
            return True
        if overall == "CANNOT_ACCESS" and allow == "ALLOW_ACCESS_STATE_NOT_GRANTED":
            return False
    def label(value):
        return value if isinstance(value, str) and re.fullmatch("[A-Z_]{1,64}", value) else "MISSING_OR_INVALID"
    subject = "runtime" if email == RUNTIME else "builder"
    raise SystemExit(f"STOP IAM_UNVERIFIED {subject} {action} overall={label(overall)} "
                     f"allow={label(allow)} deny={label(deny)} explanation_error={failed}")


def reviewer():
    """Inspect caller permissions only. Never substitute them for workload decisions."""
    crm = "cloudresourcemanager"
    chain = google(crm, f"v1/projects/{PROJECT}:getAncestry", {}).get("ancestor", [])
    require(chain and chain[0]["resourceId"]["type"] == "project", "STOP hierarchy unavailable")
    for depth, item in enumerate(chain):
        kind = item["resourceId"]["type"]
        ident = item["resourceId"]["id"]
        require(kind in ("project", "folder", "organization") and
                (ident == PROJECT or ident.isdigit()), "STOP invalid hierarchy")
        collection = kind + "s"
        checks = ["iam.denypolicies.get", "iam.denypolicies.list",
                  f"resourcemanager.{collection}.getIamPolicy"]
        if kind == "project":
            checks.append("serviceusage.services.use")
        result = google(crm, f"v3/{collection}/{ident}:testIamPermissions", {"permissions": checks})
        missing = sorted(set(checks) - set(result.get("permissions", [])))
        print("CALLER", depth, kind, ident, "missing:", ", ".join(missing) or "none tested")
    print("Caller diagnostics only. No permissions granted.")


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
    for account in (builder, RUNTIME):
        identity = google("iam", f"v1/projects/-/serviceAccounts/{account}")
        require(identity.get("projectId") == PROJECT and identity.get("email") == account
                and not identity.get("disabled"), "STOP foreign, unavailable or disabled service account")
    for action, target in (
        ("run.services.get", "//run.googleapis.com/" + SERVICE),
        ("run.services.update", "//run.googleapis.com/" + SERVICE),
        ("iam.serviceAccounts.actAs", f"//iam.googleapis.com/projects/{PROJECT}/serviceAccounts/{RUNTIME}"),
        ("logging.logEntries.create", f"//cloudresourcemanager.googleapis.com/projects/{number}"),
        *((f"artifactregistry.repositories.{op}Artifacts", f"//artifactregistry.googleapis.com/{ROOT}/repositories/rtiqa")
          for op in ("upload", "download"))):
        require(permission(builder, target, action), "STOP build missing " + action)
    # actAs is needed to deploy. Token minting and the reverse delegation are not.
    for caller, target in ((builder, RUNTIME), (RUNTIME, builder)):
        resource = f"//iam.googleapis.com/projects/{PROJECT}/serviceAccounts/{target}"
        for op in ("getAccessToken", "signJwt", "signBlob", "implicitDelegation"):
            require(not permission(caller, resource, "iam.serviceAccounts." + op),
                    "STOP cross-account token or signing privilege " + op)
        if caller == RUNTIME:
            require(not permission(caller, resource, "iam.serviceAccounts.actAs"),
                    "STOP runtime can act as builder")
    require(not permission(RUNTIME, "//run.googleapis.com/" + SERVICE, "run.services.update"),
            "STOP runtime can deploy revisions")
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
            for account in (builder, RUNTIME):
                for action in ("secretmanager.secrets.setIamPolicy", "secretmanager.versions.add"):
                    require(not permission(account, resource, action), "STOP workload can mutate Android secrets")
            readable = permission(RUNTIME, resource, ACCESS)
            require(not readable or policy.get("bindings"), "STOP inherited secret access")
            require(not policy.get("bindings") or readable, "STOP runtime access not effective. Check propagation.")
            if items and readable:
                print(name, "pinned v1, runtime access verified")
                continue
            pending[field] = (path, False, not items, not policy.get("bindings"))
        else:
            pending[field] = (path, True, True, True)
        print(name, "pending")
    return pending


def check_pooler(host, password):
    """Exercise the exact runtime endpoint before writing anything. Never use an admin credential."""
    require(re.fullmatch(r"aws-[0-9]+-ap-south-1\.pooler\.supabase\.com", host), "Invalid pooler endpoint")
    require(len(password) >= 24 and not any(c in password for c in "\r\n\x00"), "Invalid password format")
    user = "rtiqa_runtime." + REF
    cert = os.environ.get("POOLER_SSLROOTCERT", "system")
    require(cert == "system" or (Path(cert).is_absolute() and Path(cert).is_file()), "Invalid Pooler trust store")
    env = {k:v for k,v in os.environ.items() if not k.startswith("PG")}
    env.update(PGSSLMODE="verify-full", PGSSLROOTCERT=cert, PGGSSENCMODE="disable",
               PGCONNECT_TIMEOUT="8", PGHOST=host, PGPORT="6543", PGUSER=user, PGDATABASE="postgres")
    # libpq reads the password from an anonymous 0600 file. No password in argv, env or logs.
    fd = os.memfd_create("pgpass")
    try:
        os.fchmod(fd, 0o600)
        escaped = password.replace("\\","\\\\").replace(":", "\\:")
        os.write(fd, f"{host}:6543:postgres:{user}:{escaped}\n".encode())
        os.lseek(fd,0,0)
        env["PGPASSFILE"] = f"/proc/self/fd/{fd}"
        query = """BEGIN READ ONLY;
          SET LOCAL statement_timeout='5s';
          SELECT current_database(),current_user,session_user,
                 (SELECT array_agg(version ORDER BY version) FROM mobile.schema_history)
                     = ARRAY(SELECT generate_series(1,14)),
                 NOT (rolsuper OR rolbypassrls OR rolcreaterole OR rolcreatedb OR rolreplication)
                     AND NOT has_schema_privilege(current_user,'mobile','CREATE')
                     AND NOT EXISTS (SELECT FROM pg_class WHERE relnamespace='mobile'::regnamespace
                                     AND relkind IN ('r','p') AND NOT relrowsecurity)
                     AND mobile.actor() IS NULL AND mobile.tenant() IS NULL
          FROM pg_roles WHERE rolname=current_user;
          ROLLBACK;"""
        probe = subprocess.run(["psql","-XAtqw","-v","ON_ERROR_STOP=1","-c",query],
                               env=env, capture_output=True, pass_fds=(fd,), timeout=15)
    finally:
        os.close(fd)
    require(probe.returncode == 0, "STOP Pooler connection/query failed. Check Connect, TLS, runtime role and migrations.")
    require(probe.stdout.strip() == b"postgres|rtiqa_runtime|rtiqa_runtime|t|t",
            "STOP unexpected Pooler database, role, migration history, RLS or tenant context")
    print("Pooler verified via TLS on 6543 using supplied Android credentials")
    return dict(DATABASE_URL=f"postgresql://{host}:6543/postgres", DATABASE_USER=user, DATABASE_PASSWORD=password)


def pooler_inputs():
    require(sys.stdin.isatty(), "Interactive terminal required")
    warnings.simplefilter("error", getpass.GetPassWarning)
    host = input("Android ap-south-1 transaction pooler hostname from Connect: ").strip()
    password = getpass.getpass("Provisioned Android rtiqa_runtime password: ")
    return check_pooler(host, password)


def initial_password(host):
    """Use the Session Pooler only for the interactive SCRAM change."""
    require(re.fullmatch(r"aws-[0-9]+-ap-south-1\.pooler\.supabase\.com", host), "Invalid session host")
    cert = os.environ.get("POOLER_SSLROOTCERT", "system")
    require(cert == "system" or (Path(cert).is_absolute() and Path(cert).is_file()), "Invalid trust store")
    env = {k:v for k,v in os.environ.items() if not k.startswith("PG")}
    env.update(PGSSLMODE="verify-full", PGSSLROOTCERT=cert, PGCONNECT_TIMEOUT="8",
               PGGSSENCMODE="disable", PSQL_HISTORY="/dev/null")
    guard = """SET password_encryption='scram-sha-256';
        DO $$ BEGIN
          IF current_database()<>'postgres' OR current_user<>'postgres'
             OR (SELECT array_agg(version ORDER BY version) FROM mobile.schema_history)
                IS DISTINCT FROM ARRAY(SELECT generate_series(1,14))
             OR NOT EXISTS (SELECT FROM pg_roles WHERE rolname='rtiqa_runtime' AND rolcanlogin
                 AND NOT (rolsuper OR rolbypassrls OR rolcreaterole OR rolcreatedb OR rolreplication))
          THEN RAISE EXCEPTION 'Unexpected Android database state'; END IF;
        END $$;"""
    print("Enter the Android database admin password, then a NEW random runtime password twice.")
    subprocess.run(["psql","-X","-W","-v","ON_ERROR_STOP=1","-h",host,"-p","5432",
                    "-U","postgres."+REF,"-d","postgres","-c",guard,
                    "-c",r"\password rtiqa_runtime"], env=env, check=True)


def provision(pending, builder, number, initialize=False):
    if not pending:
        print("No changes. Run pooler separately to verify supplied credentials.")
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
        values.update(SUPABASE_URL=f"https://{REF}.supabase.co", SUPABASE_PUBLISHABLE_KEY=key)
    if initialize:
        require(set(pending) == set(FIELDS) and all(row[2] for row in pending.values()),
                "STOP existing versions. Never reset a live credential.")
        require(input("Type INITIALIZE for first password only: ") == "INITIALIZE", "STOP cancelled")
        initial_password(input("Android Session pooler hostname from Connect: ").strip())
    # Check even when a previous attempt has created all versions but grants are still pending.
    values.update(pooler_inputs())
    for field, (path, create, populate, grant) in pending.items():
        if create:
            google("secretmanager", f"v1/projects/{PROJECT}/secrets?secretId={PREFIX}{field}",
                   {"labels":LABEL,"replication":{"automatic":{}}})
    # Recheck effective permissions on all newly created empty containers before storing any value.
    expected = {field for field, row in pending.items() if row[2]}
    pending = inventory(builder, number)
    require(expected == {field for field, row in pending.items() if row[2]}, "STOP concurrent version change")
    for field, (path, create, populate, grant) in pending.items():
        require(not create, "STOP metadata unavailable")
        if grant:
            policy = google("secretmanager", path + ":getIamPolicy?options.requestedPolicyVersion=3")
            require(not policy.get("bindings") and policy.get("etag"), "STOP concurrent policy change")
            policy["bindings"] = [{"role":"roles/secretmanager.secretAccessor","members":["serviceAccount:"+RUNTIME]}]
            google("secretmanager", path + ":setIamPolicy", {"policy":policy})
    if any(row[3] for row in pending.values()):
        pending = inventory(builder, number)
    require(expected == {field for field, row in pending.items() if row[2]} and
            not any(row[1] or row[3] for row in pending.values()), "STOP verify secret policies and versions")
    for field, (path, create, populate, grant) in pending.items():
        if populate:
            require(not google("secretmanager", path + "/versions").get("versions"), "STOP concurrent version")
            encoded = base64.b64encode(values[field].encode()).decode()
            result = google("secretmanager", path + ":addVersion", {"payload":{"data":encoded}})
            require(result["name"].endswith("/versions/1"), "STOP version conflict")
    require(not inventory(builder, number), "STOP verify propagation using audit")
    print("ANDROID_SECRETS_VERIFIED=5")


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
    parser.add_argument("mode", nargs="?", choices=["plan","reviewer","audit","bootstrap","pooler","migrate","secrets","alerts","backup"], default="plan")
    parser.add_argument("--region", default="global", help="Existing trigger region")
    parser.add_argument("--channel", default="")
    parser.add_argument("--approve", default="")
    args = parser.parse_args()
    print(PROJECT, REF, args.mode)
    if args.mode == "plan":
        print("Offline. audit -> migrate -> assign runtime password -> pooler -> secrets -> alerts -> backup. No deployment.")
        return
    if args.mode == "pooler":
        pooler_inputs()
        return
    if args.mode not in ("audit", "reviewer"):
        require(args.approve == args.mode + "-" + REF, "STOP explicit phase approval required")
    if args.mode == "backup":
        subprocess.run(["bash",HERE/"project-db.sh","backup"],check=True)
        return
    TOKEN = subprocess.run(["gcloud","auth","print-access-token","--quiet"],capture_output=True,
                           text=True,check=True).stdout.strip()
    if args.mode == "reviewer":
        reviewer()
        return
    builder, number = audit(args.region)
    pending = inventory(builder, number)
    if args.mode == "migrate":
        subprocess.run(["bash",HERE/"project-db.sh","apply"],check=True,
                       env=dict(os.environ, APPROVED_PROJECT_REF=REF))
    elif args.mode == "bootstrap":
        provision(pending,builder,number,initialize=True)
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
    except SystemExit as exc:
        if "IAM_UNVERIFIED" in str(exc):
            try:
                reviewer()
            except (Exception, SystemExit):
                print("CALLER hierarchy diagnostics incomplete. Ask an authorized reviewer.")
        raise
    except Exception as exc:
        sys.exit("STOP " + type(exc).__name__ + " (details suppressed)")
