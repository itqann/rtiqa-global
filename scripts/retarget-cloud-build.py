"""Preview an existing Ktor push trigger change. Pass --apply only after reviewing."""
import argparse
import json
import re
import subprocess
import urllib.request

PROJECT = "gen-lang-client-0307115404"
OLD = "rtiqaa/rtiqa-ai"
NEW = "itqann/rtiqa-global"


def require(condition, reason):
    if not condition:
        raise SystemExit(reason)


def api(path, patch=None):
    token = subprocess.check_output(["gcloud", "auth", "print-access-token"], text=True).strip()
    request = urllib.request.Request(
        "https://cloudbuild.googleapis.com/" + path,
        headers={"Authorization": "Bearer " + token, "Content-Type": "application/json"},
        data=json.dumps(patch).encode() if patch else None,
        method="PATCH" if patch else "GET",
    )
    with urllib.request.urlopen(request, timeout=30) as result:
        return json.load(result)


def repository(path):
    require(re.fullmatch(r"projects/[\w-]+/locations/[\w-]+/connections/[\w.-]+/repositories/[\w.-]+", path),
            "Expected a Cloud Build v2 repository resource name")
    return api("v2/" + path)["remoteUri"].removesuffix(".git")


def plan(trigger, target=None):
    require(trigger.get("filename") == "cloudbuild.yaml", "Unexpected build file")
    source = "github" if "github" in trigger else "repositoryEventConfig"
    event = trigger.get(source, {})
    require(event.get("push", {}).get("branch") and not event["push"].get("invertRegex"),
            "Expected a branch push trigger")
    if source == "github":
        require(not target and f"{event['owner']}/{event['name']}" in (OLD, NEW),
                "Expected the legacy or current GitHub repository")
        new_event = {"owner": "itqann", "name": "rtiqa-global"}
    else:
        require(target and target.startswith(f"projects/{PROJECT}/locations/"), "Supply --repository")
        require(repository(event["repository"]) in ("https://github.com/" + OLD, "https://github.com/" + NEW),
                "Unexpected source repository")
        require(repository(target) == "https://github.com/" + NEW, "Incorrect target repository")
        new_event = {"repository": target}
    return {source: {**new_event, "push": {"branch": "^main$"}},
            "includedFiles": ["deploy/ktor-starter/**", "cloudbuild.yaml", "gradlew", "gradle/wrapper/**"]}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("region")
    parser.add_argument("trigger_id")
    parser.add_argument("--repository", help="Existing connected v2 repository resource")
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    require(all(re.fullmatch(r"[\w-]+", part) for part in (args.region, args.trigger_id)), "Invalid trigger path")
    path = f"v1/projects/{PROJECT}/locations/{args.region}/triggers/{args.trigger_id}"
    current = api(path)
    patch = plan(current, args.repository)
    print(json.dumps({"name": current["name"], "disabled": current.get("disabled", False),
                      "ignoredFiles": current.get("ignoredFiles", []), "patch": patch}, indent=2))
    if args.apply:
        require(not current.get("ignoredFiles"), "Review existing exclusions before retargeting")
        api(path + "?updateMask=" + ",".join(patch), patch)
        updated = api(path)
        for key, value in patch.items():
            if isinstance(value, dict):
                require(all(updated[key].get(k) == v for k, v in value.items()), "Check updated repository")
            else:
                require(updated[key] == value, "Check trigger file filters")
        print("Verified source and filters. Enabled state and build identity unchanged.")


if __name__ == "__main__":
    main()
