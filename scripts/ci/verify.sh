#!/usr/bin/env bash
# Independent verification for the public Rtiqa Global repository. No deployment.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/../.."

fail() { printf 'RTIQA CI: %s\n' "$*" >&2; exit 1; }
gradle() { bash ./gradlew --no-daemon --no-build-cache --no-configuration-cache --max-workers=2 --stacktrace "$@"; }

# CodeQL calls this mode in the same checkout so both Kotlin projects are traced.
if [[ ${1:-} == traced-build ]]; then
    gradle clean assembleDebug
    gradle -p deploy/ktor-starter clean assemble
    exit 0
fi
[[ $# == 0 ]] || fail 'Usage: bash scripts/ci/verify.sh'
[[ $(uname -s) == Linux && $(uname -m) == x86_64 ]] || fail 'Use Linux x86_64 or WSL2 x86_64.'
[[ ${RTIQA_CI_DISPOSABLE_POSTGRES:-} == 1 ]] || fail 'Explicitly confirm an isolated disposable PostgreSQL test service.'
for tool in git java curl sha256sum tar zstd jq pg_isready find sort; do
    command -v "$tool" >/dev/null || fail "Missing required tool: $tool"
done
[[ -n ${JAVA_HOME:-} && -x "$JAVA_HOME/bin/java" ]] || fail 'Set JAVA_HOME to JDK 17.'
"$JAVA_HOME/bin/java" -version 2>&1 | grep -q 'version "17\.' || fail 'JDK 17 is required.'
export PATH="$JAVA_HOME/bin:$PATH"
sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
[[ -n "$sdk" && -f "$sdk/platforms/android-36.1/android.jar" && -d "$sdk/build-tools" ]] || fail 'Install Android SDK 36.1 and build-tools.'
export ANDROID_HOME="$sdk" ANDROID_SDK_ROOT="$sdk"
apksigner="$sdk/build-tools/36.0.0/apksigner"
[[ -x "$apksigner" ]] || fail 'Install Android build-tools 36.0.0.'
commit=$(git rev-parse HEAD)
[[ -z ${CIRCLE_SHA1:-} || "$commit" == "$CIRCLE_SHA1" ]] || fail 'Checkout does not match the CI commit.'
git diff --quiet && git diff --cached --quiet || fail 'Use a clean checkout of the reviewed commit.'
# Avoid copying any developer/production secret into a verification APK.
[[ ! -f .env ]] || cmp -s .env .env.example || fail 'Use a fresh checkout without a real .env file.'
[[ -f .env ]] || cp .env.example .env
for ((attempt=1; attempt<=30; attempt++)); do
    if pg_isready -h 127.0.0.1 -p 5432 -U rtiqa_test -d rtiqa_integration >/dev/null; then break; fi
    [[ $attempt -lt 30 ]] || fail 'Disposable PostgreSQL did not become ready.'
    sleep 2
done

# The pinned Java/Kotlin bundle is identical to the version previously used in GitHub Actions.
# Check the official release asset digest before executing any downloaded binary.
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
report="$PWD/build/ci-evidence"
mkdir -p "$report"
rm -f -- "$report/codeql.sarif" "$report/app-debug.apk" "$report/app-debug.apk.sha256" "$report/commit.txt"
printf '%s\n' "$commit" > "$report/commit.txt"
codeql="${CODEQL_BIN:-}"
if [[ -z "$codeql" ]]; then
    asset=codeql-bundle-java-linux64.tar.zst
    url="https://github.com/github/codeql-action/releases/download/codeql-bundle-v2.27.6/$asset"
    curl --fail --silent --show-error --location --proto '=https' --tlsv1.2 --retry 2 "$url" -o "$work/$asset"
    printf '%s  %s\n' '8682d0809eb607a4f08bd2038bde129463908bb8465dda9ae3f790b45b84e599' "$work/$asset" | sha256sum -c -
    tar --zstd -xf "$work/$asset" -C "$work"
    codeql="$work/codeql/codeql"
fi
[[ -x "$codeql" ]] || fail 'CodeQL executable unavailable.'
"$codeql" version --format=json | jq -e '.version == "2.27.6"' >/dev/null || fail 'Expected CodeQL 2.27.6.'
"$codeql" database create "$work/database" --language=java-kotlin --source-root="$PWD" --threads=2 --ram=4096 --command='bash scripts/ci/verify.sh traced-build'
"$codeql" database analyze "$work/database" codeql/java-queries --format=sarif-latest --output="$report/codeql.sarif" --threads=2 --ram=4096
jq -e '(.runs | type == "array" and length > 0) and all(.runs[]; (.results | type) == "array")' "$report/codeql.sarif" >/dev/null
jq '[.runs[].results[]] | length' "$report/codeql.sarif"
# A successful scan does not imply zero alerts; the complete SARIF must be reviewed.
gradle testDebugUnitTest lintDebug
gradle -p deploy/ktor-starter build postgresIntegrationTest
apk=app/build/outputs/apk/debug/app-debug.apk
[[ -s "$apk" ]] || fail 'Debug APK missing or empty.'
"$apksigner" verify --verbose "$apk"
cp "$apk" "$report/app-debug.apk"
(cd "$report" && sha256sum app-debug.apk > app-debug.apk.sha256)
gradle :app:dependencies --configuration debugRuntimeClasspath > "$report/android-dependencies.txt"
gradle -p deploy/ktor-starter dependencies --configuration runtimeClasspath > "$report/backend-dependencies.txt"
if grep -E ' FAILED([[:space:]]|$)' "$report/"*-dependencies.txt; then fail 'Unresolved dependencies.'; fi
printf 'Verification completed for %s; review CodeQL SARIF before merge.\n' "$commit"
