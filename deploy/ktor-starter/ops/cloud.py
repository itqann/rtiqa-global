#!/usr/bin/env python3
"""Operator entry point. Default is offline. No trigger, traffic or platform mutation."""
import argparse
from contextlib import contextmanager
import base64
import getpass
import hashlib
import http.client
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import time
import warnings

HERE = Path(__file__).resolve().parent
PROJECT = "gen-lang-client-0307115404"
REF = "utihaatmnfqtlugrhpkj"
REGION = "asia-south1"
ROOT = f"projects/{PROJECT}/locations/{REGION}"
SERVICE = f"{ROOT}/services/rtiqa-ktor-api"
RUNTIME = f"rtiqa-android-runtime@{PROJECT}.iam.gserviceaccount.com"
PROJECT_NUMBER = "34871623051"
ROOTS = HERE.parent / "src/dist/certs/supabase-roots.crt"
ROOTS_SHA256 = "6ecd239038a7db063a6619b71742372ecfe06c0b0ec12a9993fee4445bf0d4d6"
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
    return request(service + ".googleapis.com", path, body, missing, {"Authorization": "Bearer " + TOKEN})


def unique_keys(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError("duplicate JSON key")
        result[key] = value
    return result


def invalid_number(_):
    raise ValueError("non-JSON number")


def cli_json(args, context):
    """Only non-secret arguments. Never print raw IAM policies, logs or diagnostics."""
    try:
        result = subprocess.run(["gcloud", *args, "--format=json", "--quiet"],
                                stdin=subprocess.DEVNULL, capture_output=True, timeout=90)
        require(result.returncode == 0, f"STOP {context} gcloud_exit={result.returncode}")
        require(not re.search(rb"(?im)^\s*(?:ERROR|CRITICAL|FATAL)\b", result.stderr),
                f"STOP {context} gcloud_error")
        return json.loads(result.stdout, object_pairs_hook=unique_keys, parse_constant=invalid_number)
    except (ValueError, OSError, subprocess.TimeoutExpired, RecursionError):
        raise SystemExit(f"STOP {context} missing, invalid or timed-out gcloud response") from None


# Also check binding, policy, group and condition explanations, not just the root.
DECISIONS = {
    "overallAccessState": {"CAN_ACCESS", "CANNOT_ACCESS"},
    "allowAccessState": {"ALLOW_ACCESS_STATE_GRANTED", "ALLOW_ACCESS_STATE_NOT_GRANTED"},
    "denyAccessState": {"DENY_ACCESS_STATE_DENIED", "DENY_ACCESS_STATE_NOT_DENIED"},
    "membership": {"MEMBERSHIP_MATCHED", "MEMBERSHIP_NOT_MATCHED"},
    "rolePermission": {"ROLE_PERMISSION_INCLUDED", "ROLE_PERMISSION_NOT_INCLUDED"},
    "permissionMatchingState": {"PERMISSION_PATTERN_MATCHED", "PERMISSION_PATTERN_NOT_MATCHED"},
}


def explanation_issue(node):
    if isinstance(node, list):
        for item in node:
            issue = explanation_issue(item)
            if issue:
                return issue
    elif isinstance(node, dict):
        for key, value in node.items():
            if key.lower() in ("error", "errors") and value != []:
                return "error_in_explanation"
            if key in DECISIONS and (not isinstance(value, str) or value not in DECISIONS[key]):
                return "incomplete_" + key
            if isinstance(value, str) and re.fullmatch(
                    r"(?:[A-Z0-9]+_)*(?:UNKNOWN|UNSPECIFIED|UNSUPPORTED|INDETERMINATE|ERROR)(?:_[A-Z0-9]+)*", value):
                return "indeterminate_explanation"
            issue = explanation_issue(value)
            if issue:
                return issue
    return None


def permission(email, resource, action):
    subject = "runtime" if email == RUNTIME else "builder"
    context = f"IAM_UNVERIFIED {subject} {action}"
    result = cli_json(["policy-intelligence", "troubleshoot-policy", "iam", resource,
                       "--principal-email=" + email, "--permission=" + action], context)
    require(isinstance(result, dict), "STOP " + context + " expected JSON object")
    echoed = result.get("accessTuple")
    if "accessTuple" in result:
        require(isinstance(echoed, dict) and echoed.get("principal") == email
                and echoed.get("permission") == action and echoed.get("fullResourceName") == resource,
                "STOP " + context + " request mismatch")
    overall = result.get("overallAccessState")
    allow_info = result.get("allowPolicyExplanation")
    deny_info = result.get("denyPolicyExplanation")
    allow = allow_info.get("allowAccessState") if isinstance(allow_info, dict) else None
    deny = deny_info.get("denyAccessState") if isinstance(deny_info, dict) else None
    issue = explanation_issue(result)
    # An explicit deny masking an excessive allow cannot certify least privilege.
    if not issue and deny == "DENY_ACCESS_STATE_NOT_DENIED":
        if overall == "CAN_ACCESS" and allow == "ALLOW_ACCESS_STATE_GRANTED":
            return True
        if overall == "CANNOT_ACCESS" and allow == "ALLOW_ACCESS_STATE_NOT_GRANTED":
            return False

    def label(value):
        return value if isinstance(value, str) and re.fullmatch("[A-Z_]{1,64}", value) else "MISSING_OR_INVALID"
    raise SystemExit(f"STOP {context} overall={label(overall)} allow={label(allow)} "
                     f"deny={label(deny)} reason={issue or 'inconsistent_or_incomplete'}")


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


def check_trigger_source(trigger):
    sources = [key for key in ("github", "repositoryEventConfig", "developerConnectEventConfig")
               if trigger.get(key)]
    require(len(sources) == 1, "STOP ambiguous trigger source")
    source = trigger[sources[0]]
    push = source.get("push", {})
    require(push.get("branch") == "^main$" and not push.get("invertRegex") and not push.get("tag"),
            "STOP expected an exact main push trigger")
    if sources[0] == "github":
        require(not source.get("enterpriseConfigResourceName")
                and (source.get("owner", "") + "/" + source.get("name", "")).lower() == "itqann/rtiqa-global",
                "STOP unexpected GitHub repository")
        return
    developer = sources[0] == "developerConnectEventConfig"
    link = source.get("gitRepositoryLink" if developer else "repository", "")
    collection = "gitRepositoryLinks" if developer else "repositories"
    require(re.fullmatch(rf"projects/(?:{PROJECT}|{PROJECT_NUMBER})/locations/[a-z0-9-]+/connections/[\w.-]+/{collection}/[\w.-]+", link),
            "STOP unexpected repository link")
    repo = google("developerconnect", "v1/" + link) if developer else google("cloudbuild", "v2/" + link)
    uri = repo.get("cloneUri" if developer else "remoteUri", "").lower().rstrip("/")
    require(re.fullmatch(r"(?:https://github\.com/|git@github\.com:|ssh://git@github\.com/)itqann/rtiqa-global(?:\.git)?", uri),
            "STOP unexpected connected repository")


def trigger_metadata(region):
    require(re.fullmatch(r"global|[a-z]+-[a-z]+[0-9]+", region), "Invalid trigger region")
    trigger = google("cloudbuild", f"v1/projects/{PROJECT}/locations/{region}/triggers/rtiqa-ktor-api-deploy")
    builder = trigger.get("serviceAccount", "").split("/")[-1]
    if not builder:
        builder = google("cloudbuild", f"v1/projects/{PROJECT}/locations/{region}/defaultServiceAccount").get("serviceAccountEmail","").split("/")[-1]
    require(re.fullmatch(r"[a-z0-9-]+@[a-z0-9.-]+gserviceaccount.com", builder) and builder != RUNTIME,
            "STOP missing or shared builder")
    require(trigger.get("approvalConfig", {}).get("approvalRequired") and not trigger.get("disabled")
            and trigger.get("filename") == "cloudbuild.yaml", "STOP trigger changed")
    check_trigger_source(trigger)
    return trigger, builder


def check_runtime(spec):
    containers = spec.get("containers", [])
    require(spec.get("serviceAccount") == RUNTIME and len(containers) == 1 and not spec.get("volumes"),
            "STOP unexpected runtime identity, sidecar or volume")
    container = containers[0]
    require([port.get("containerPort") for port in container.get("ports", [])] == [8080]
            and 0 < spec.get("scaling", {}).get("maxInstanceCount", 0) <= 3,
            "STOP unexpected port or instance limit")
    expected = set(FIELDS)
    production = False
    seen = set()
    for entry in container.get("env", []):
        key = entry.get("name")
        require(key and key not in seen, "STOP duplicate or missing environment key")
        seen.add(key)
        if key == "KTOR_ENV":
            production = entry.get("value") == "production"
        if key in FIELDS or "valueSource" in entry:
            ref = entry.get("valueSource", {}).get("secretKeyRef", {})
            name = PREFIX + key
            require(key in expected and "value" not in entry and ref.get("version") == "1"
                    and ref.get("secret") in (name, f"projects/{PROJECT}/secrets/{name}",
                                              f"projects/{PROJECT_NUMBER}/secrets/{name}"),
                    "STOP missing, foreign, unpinned or unexpected secret")
            expected.remove(key)
    require(production and not expected, "STOP incomplete production configuration")


def check_serving(service):
    require(service.get("terminalCondition", {}).get("state") == "CONDITION_SUCCEEDED"
            and not service.get("reconciling"), "STOP service readiness unconfirmed")
    check_runtime(service["template"])
    live = [t for t in service.get("trafficStatuses", []) if t.get("percent", 0) > 0]
    require(sum(t["percent"] for t in live) == 100, "STOP incomplete traffic status")
    for traffic in live:
        revision = traffic.get("revision", "")
        if not revision and traffic.get("type") == "TRAFFIC_TARGET_ALLOCATION_TYPE_LATEST":
            revision = service.get("latestReadyRevision", "")
        revision = revision.removeprefix(SERVICE + "/revisions/")
        require(re.fullmatch(r"rtiqa-ktor-api-[a-z0-9-]+", revision), "STOP unresolved serving revision")
        check_runtime(google("run", f"v2/{SERVICE}/revisions/{revision}"))
    print("Verified template and all serving revisions, five pinned Android secrets, port and scaling.")


def audit(region, metadata=None, serving=False):
    trigger, builder = metadata or trigger_metadata(region)
    service = google("run", "v2/" + SERVICE)
    spec = service["template"]
    require(spec.get("serviceAccount") == RUNTIME and len(spec["containers"]) == 1,
            "STOP unexpected service identity or sidecar")
    print("Runtime state", service.get("terminalCondition", {}).get("state", "UNKNOWN"),
          "revision limit", spec.get("scaling", {}).get("maxInstanceCount", "default"))
    number = google("cloudresourcemanager", f"v1/projects/{PROJECT}")["projectNumber"]
    require(number == PROJECT_NUMBER, "STOP unexpected project number")
    if serving:
        check_serving(service)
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


def secret_snapshot():
    """List only the five exact Android resources before making IAM calls. No payload access."""
    snapshot = {}
    for field in FIELDS:
        name = PREFIX + field
        path = f"v1/projects/{PROJECT}/secrets/{name}"
        info = google("secretmanager", path, missing=True)
        if info is None:
            print(name, "MISSING")
            snapshot[field] = (path, True, True)
            continue
        require(info.get("labels") == LABEL, f"STOP unowned name {name}. Check Android labels.")
        versions = google("secretmanager", path + "/versions")
        items = versions.get("versions", [])
        require(isinstance(items, list) and not versions.get("nextPageToken") and
                (not items or (len(items) == 1 and items[0]["name"].endswith("/versions/1")
                               and items[0]["state"] == "ENABLED")), "STOP review pinned version " + name)
        print(name, "V1_ENABLED" if items else "EMPTY")
        snapshot[field] = (path, False, not items)
    return snapshot


def inventory(builder, number, snapshot=None, new_grants=()):
    if snapshot is None:
        snapshot = secret_snapshot()
    pending = {}
    for field in FIELDS:
        path, missing, empty = snapshot[field]
        name = PREFIX + field
        if missing:
            pending[field] = (path, True, True, True)
            continue
        policy = google("secretmanager", path + ":getIamPolicy?options.requestedPolicyVersion=3")
        bindings = policy.get("bindings", [])
        require(bindings in ([], [{"role":"roles/secretmanager.secretAccessor",
                                  "members":["serviceAccount:" + RUNTIME]}]),
                "STOP unexpected secret grant " + name)
        resource = f"//secretmanager.googleapis.com/projects/{number}/secrets/{name}"
        require(not permission(builder, resource, ACCESS), "STOP builder can read runtime secret")
        for account in (builder, RUNTIME):
            for action in ("secretmanager.secrets.setIamPolicy", "secretmanager.versions.add"):
                require(not permission(account, resource, action), "STOP workload can mutate Android secrets")
        readable = permission(RUNTIME, resource, ACCESS)
        # Retry only a definitive absence immediately after our own direct grant.
        # Indeterminate or failed policy explanations always stop in permission().
        if field in new_grants and bindings and not readable:
            for seconds in (5, 15, 30, 60):
                print(name, "waiting for IAM propagation", seconds, flush=True)
                time.sleep(seconds)
                readable = permission(RUNTIME, resource, ACCESS)
                if readable:
                    break
        require(not readable or bindings, "STOP inherited secret access")
        require(not bindings or readable, "STOP runtime access not effective. Check propagation.")
        if not empty and readable:
            print(name, "pinned v1, runtime access verified")
            continue
        pending[field] = (path, False, empty, not bindings)
    return pending


@contextmanager
def pooler_roots():
    # Public Pooler chains and the two production Supabase roots. Never install globally.
    path = os.environ.get("POOLER_SSLROOTCERT", "system")
    public = Path("/etc/ssl/certs/ca-certificates.crt" if path == "system" else path)
    require(public.is_absolute() and public.is_file() and ROOTS.is_file(), "STOP missing Pooler roots")
    roots = ROOTS.read_bytes()
    require(hashlib.sha256(roots).hexdigest() == ROOTS_SHA256, "STOP Supabase CA integrity")
    with tempfile.NamedTemporaryFile(prefix="rtiqa-ca-") as bundle:
        bundle.write(public.read_bytes() + b"\n" + roots)
        bundle.flush()
        yield bundle.name


def check_pooler(host, password, schema_version=14):
    """Exercise the exact runtime endpoint before writing anything. Never use an admin credential."""
    require(re.fullmatch(r"aws-[0-9]+-ap-south-1\.pooler\.supabase\.com", host), "Invalid pooler endpoint")
    require(len(password) >= 24 and not any(c in password for c in "\r\n\x00"), "Invalid password format")
    require(schema_version in (14, 15, 16), "STOP unexpected schema baseline")
    user = "rtiqa_runtime." + REF
    env = {k:v for k,v in os.environ.items() if not k.startswith("PG")}
    env.update(PGSSLMODE="verify-full", PGGSSENCMODE="disable",
               PGCONNECT_TIMEOUT="8", PGHOST=host, PGPORT="6543", PGUSER=user, PGDATABASE="postgres")
    # libpq reads the password from an anonymous 0600 file. No password in argv, env or logs.
    fd = os.memfd_create("pgpass")
    try:
        os.fchmod(fd, 0o600)
        escaped = password.replace("\\","\\\\").replace(":", "\\:")
        os.write(fd, f"{host}:6543:postgres:{user}:{escaped}\n".encode())
        os.lseek(fd,0,0)
        env["PGPASSFILE"] = f"/proc/self/fd/{fd}"
        query = f"""BEGIN READ ONLY;
          SET LOCAL statement_timeout='5s';
          SELECT current_database(),current_user,session_user,
                 (SELECT array_agg(version ORDER BY version) FROM mobile.schema_history)
                     = ARRAY(SELECT generate_series(1,{schema_version})),
                 NOT (rolsuper OR rolbypassrls OR rolcreaterole OR rolcreatedb OR rolreplication)
                     AND NOT has_schema_privilege(current_user,'mobile','CREATE')
                     AND NOT EXISTS (SELECT FROM pg_class WHERE relnamespace='mobile'::regnamespace
                                     AND relkind IN ('r','p') AND NOT relrowsecurity)
                     AND mobile.actor() IS NULL AND mobile.tenant() IS NULL
          FROM pg_roles WHERE rolname=current_user;
          ROLLBACK;"""
        with pooler_roots() as bundle:
            env["PGSSLROOTCERT"] = bundle
            probe = subprocess.run(["psql","-XAtqw","-v","ON_ERROR_STOP=1","-c",query],
                                   env=env, capture_output=True, pass_fds=(fd,), timeout=15)
    finally:
        os.close(fd)
    require(probe.returncode == 0, "STOP Pooler connection/query failed. Check Connect, TLS, runtime role and migrations.")
    require(probe.stdout.strip() == b"postgres|rtiqa_runtime|rtiqa_runtime|t|t",
            "STOP unexpected Pooler database, role, migration history, RLS or tenant context")
    print("Pooler verified via TLS on 6543 using supplied Android credentials")
    return dict(DATABASE_URL=f"postgresql://{host}:6543/postgres", DATABASE_USER=user, DATABASE_PASSWORD=password)


def pooler_inputs(schema_version=14):
    require(sys.stdin.isatty(), "Interactive terminal required")
    warnings.simplefilter("error", getpass.GetPassWarning)
    host = input("Android ap-south-1 transaction pooler hostname from Connect: ").strip()
    password = getpass.getpass("Provisioned Android rtiqa_runtime password: ")
    return check_pooler(host, password, schema_version)


def initial_password(host):
    """Use the Session Pooler only for the interactive SCRAM change."""
    require(re.fullmatch(r"aws-[0-9]+-ap-south-1\.pooler\.supabase\.com", host), "Invalid session host")
    env = {k:v for k,v in os.environ.items() if not k.startswith("PG")}
    env.update(PGSSLMODE="verify-full", PGCONNECT_TIMEOUT="8",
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
    with pooler_roots() as bundle:
        env["PGSSLROOTCERT"] = bundle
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
    if initialize is not False:
        require(set(pending) == set(FIELDS) and all(row[2] for row in pending.values()),
                "STOP existing versions. Never reset a live credential.")
    if initialize is None:
        choice = input("Type INITIALIZE only for a never-set password, or RESUME to use the existing one: ")
        require(choice in ("INITIALIZE", "RESUME"), "STOP cancelled")
        initialize = choice == "INITIALIZE"
    elif initialize:
        require(input("Type INITIALIZE for first password only: ") == "INITIALIZE", "STOP cancelled")
    if initialize:
        initial_password(input("Android Session pooler hostname from Connect: ").strip())
        print("PASSWORD_STEP_COMPLETED. If interrupted, select RESUME.")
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
    new_grants = {field for field, row in pending.items() if row[3]}
    if new_grants:
        pending = inventory(builder, number, new_grants=new_grants)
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


IMAGE = f"{REGION}-docker.pkg.dev/{PROJECT}/rtiqa/rtiqa-ktor-api"
DIGEST = r"sha256:[a-f0-9]{64}"


def check_build(build, build_id, trigger, builder, commit):
    require(re.fullmatch(r"[0-9a-f]{40}", commit), "STOP expected reviewed full commit SHA")
    tag = IMAGE + ":" + commit
    subst = build.get("substitutions", {})
    approval = build.get("approval", {})
    require(build.get("projectId") == PROJECT and build.get("id") == build_id
            and trigger.get("id") and build.get("buildTriggerId") == trigger["id"]
            and build.get("serviceAccount", "").split("/")[-1] == builder
            and subst.get("COMMIT_SHA") == commit and subst.get("BRANCH_NAME") == "main",
            "STOP build does not match approved Android trigger, identity or commit")
    github = trigger.get("github", {})
    repo = subst.get("REPO_FULL_NAME")
    if not repo and github and not github.get("enterpriseConfigResourceName"):
        repo = github.get("owner", "") + "/" + github.get("name", "")
    if not repo:
        # A v2 trigger may omit REPO_FULL_NAME. Verify the connected repository itself.
        link = trigger.get("repositoryEventConfig", {}).get("repository", "")
        require(re.fullmatch(rf"projects/(?:{PROJECT}|[0-9]+)/locations/[a-z0-9-]+/connections/[\w.-]+/repositories/[\w.-]+",
                             link) and build.get("source", {}).get("connectedRepository", {}).get("repository") == link,
                "STOP unverified connected repository")
        uri = google("cloudbuild", "v2/" + link).get("remoteUri", "").lower().rstrip("/")
        require(uri in ("https://github.com/itqann/rtiqa-global", "https://github.com/itqann/rtiqa-global.git"),
                "STOP unexpected connected repository")
        repo = "itqann/rtiqa-global"
    require(repo.lower() == "itqann/rtiqa-global", "STOP unverified build repository")
    require(approval.get("state") == "APPROVED" and
            approval.get("result", {}).get("decision", "APPROVED") == "APPROVED",
            "STOP no approved build")
    steps = build.get("steps", [])
    status = build.get("status")
    require(status in ("SUCCESS", "FAILURE") and
            [step.get("status") for step in steps] == ["SUCCESS"] * 3 + [status]
            and not any(s.get("allowFailure") or s.get("allowExitCodes") for s in steps),
            "STOP expected a successful package, build and push and a completed deployment attempt")
    build_args, push_args, deploy_args = [
        [arg.replace("${COMMIT_SHA}", commit).replace("$COMMIT_SHA", commit)
         for arg in step.get("args", [])] for step in steps[1:]]
    require(steps[0].get("id") == "test-and-package"
            and steps[0].get("args") == ["gradlew", "-p", "deploy/ktor-starter", "test", "installDist", "--no-daemon"]
            and steps[1].get("name") == steps[2].get("name") == "gcr.io/cloud-builders/docker"
            and build_args == ["build", "-t", tag, "-f", "deploy/ktor-starter/Dockerfile",
                               "deploy/ktor-starter/build/install/ktor-starter"]
            and push_args == ["push", tag] and steps[3].get("entrypoint") == "gcloud"
            and steps[3].get("name") == "gcr.io/google.com/cloudsdktool/cloud-sdk"
            and len({arg.split("=", 1)[0] for arg in deploy_args}) == len(deploy_args)
            and "--max-instances=3" in deploy_args and "--port=8080" in deploy_args
            and deploy_args[:3] == ["run", "deploy", "rtiqa-ktor-api"]
            and "--image=" + tag in deploy_args and "--no-traffic" in deploy_args
            and "--service-account=" + RUNTIME in deploy_args and "--project=" + PROJECT in deploy_args
            and "--region=" + REGION in deploy_args
            and "--set-secrets=" + ",".join(f"{k}={PREFIX}{k}:1" for k in FIELDS) in deploy_args,
            "STOP unexpected image, push or deployment target")


def push_digest(build, commit):
    tag = IMAGE + ":" + commit
    images = build.get("results", {}).get("images", [])
    evidence = {item.get("digest") for item in images if item.get("name") == tag}
    if not evidence:
        # cloudbuild.yaml uses an explicit docker push, not a top-level images list.
        query = (f'resource.type="build" AND resource.labels.build_id="{build["id"]}" '
                 f'AND logName="projects/{PROJECT}/logs/cloudbuild" '
                 'AND (textPayload:"digest: sha256:" OR jsonPayload.message:"digest: sha256:")')
        rows = cli_json(["logging", "read", query, "--project=" + PROJECT, "--freshness=90d", "--limit=50"],
                        "PUSH_LOG_UNAVAILABLE")
        require(isinstance(rows, list) and len(rows) < 50, "STOP incomplete push log")
        for row in rows:
            if row.get("resource", {}).get("labels", {}).get("build_id") != build["id"]:
                continue
            line = row.get("textPayload") or row.get("jsonPayload", {}).get("message", "")
            match = re.fullmatch(r'(?:Step #2(?: - "[^"]+")?:\s*)?' + commit +
                                 r':\s+digest:\s+(' + DIGEST + r')\s+size:\s+\d+', line.strip())
            if match:
                evidence.add(match[1])
    require(len(evidence) == 1 and re.fullmatch(DIGEST, next(iter(evidence)) or ""),
            "STOP no unique approved push digest. Do not deploy by tag.")
    return evidence.pop()


def verify_image(region, build_id, trigger, builder, commit):
    tag = IMAGE + ":" + commit
    require(re.fullmatch(r"[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}", build_id),
            "STOP expected the approved Cloud Build UUID")
    build = google("cloudbuild", f"v1/projects/{PROJECT}/locations/{region}/builds/{build_id}")
    check_build(build, build_id, trigger, builder, commit)
    digest = push_digest(build, commit)
    report = cli_json(["artifacts", "docker", "images", "describe", tag, "--project=" + PROJECT],
                      "REGISTRY_LOOKUP_FAILED")
    summary = report.get("image_summary") or report.get("imageSummary") or {}
    pinned = IMAGE + "@" + digest
    require(summary.get("digest") == digest and
            summary.get("fully_qualified_digest", summary.get("fullyQualifiedDigest", pinned)) == pinned,
            "STOP artifact digest mismatch or unavailable")
    print("IMAGE_REUSE=VERIFIED", pinned)
    print("No build, deployment or traffic change requested.")


def prepare(snapshot, builder, number):
    pending = inventory(builder, number, snapshot)
    if not pending:
        print("All five secret grants already effective. Testing supplied runtime credentials.")
        pooler_inputs()
        print("ANDROID_SECRETS_VERIFIED=5")
        return
    fresh = all(row[2] for row in snapshot.values())
    if not fresh:
        print("Existing pinned versions are never read, replaced or rotated.")
        choice = input("Type RESUME only if you know these versions belong to this exact Android configuration: ")
        require(choice == "RESUME", "STOP review existing Android versions")
    provision(pending, builder, number, initialize=None if fresh else False)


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
    parser.add_argument("mode", nargs="?", choices=["plan","prepare","image","reviewer","audit","bootstrap","pooler","migrate","secrets","alerts","backup"], default="plan")
    parser.add_argument("--region", default="global", help="Existing trigger region")
    parser.add_argument("--build-id", default="", help="Approved Cloud Build UUID")
    parser.add_argument("--commit", default="", help="Independently reviewed full main SHA for image/prepare")
    parser.add_argument("--schema-version", type=int, choices=(14, 15, 16),
                        help="Expected Pooler baseline. Live V14; V15/V16 candidates only after separate migration approval.")
    parser.add_argument("--channel", default="")
    parser.add_argument("--approve", default="")
    args = parser.parse_args()
    require(args.schema_version is None or args.mode == "pooler", "STOP --schema-version is for pooler only")
    print(PROJECT, REF, args.mode)
    if args.mode == "plan":
        print("Offline. Existing deployment: audit, pooler, image. No provisioning or deployment.")
        return
    if args.mode == "pooler":
        pooler_inputs(args.schema_version or 14)
        return
    if args.mode not in ("audit", "reviewer", "image"):
        require(args.approve == args.mode + "-" + REF, "STOP explicit phase approval required")
    if args.mode == "backup":
        subprocess.run(["bash",HERE/"project-db.sh","backup"],check=True)
        return
    if args.mode in ("prepare", "image"):
        require(re.fullmatch(r"[0-9a-f]{40}", args.commit), "STOP supply independently reviewed --commit SHA")
    TOKEN = subprocess.run(["gcloud","auth","print-access-token","--quiet"],capture_output=True,
                           text=True,check=True).stdout.strip()
    if args.mode == "reviewer":
        reviewer()
        return
    if args.mode in ("prepare", "image"):
        snapshot = secret_snapshot() if args.mode == "prepare" else None
        metadata = trigger_metadata(args.region)
        if args.mode == "prepare":
            builder, number = audit(args.region, metadata)
            prepare(snapshot, builder, number)
        print("IMAGE_CHECK read-only")
        build_id = args.build_id or input("Approved Cloud Build ID (UUID): ").strip()
        try:
            verify_image(args.region, build_id, *metadata, args.commit)
        except (SystemExit, Exception):
            print("IMAGE_REUSE=UNVERIFIED. Do not deploy a tag. Retry only image mode.")
            raise
        return
    builder, number = audit(args.region, serving=args.mode == "audit")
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
    except Exception as exc:
        sys.exit("STOP " + type(exc).__name__ + " (details suppressed)")
