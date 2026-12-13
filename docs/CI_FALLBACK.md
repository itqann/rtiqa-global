# Independent CI for Rtiqa Global

Use CircleCI on its Free plan for this public repository, or run the same verification script on a trusted Linux x86_64 / WSL2 checkout. Existing GitHub Actions and release workflows are unchanged. No production credentials, deployment, or release publishing are needed. Do not enable paid credits or automatic paid upgrades.

## CircleCI activation

In CircleCI, connect `rtiqaa/rtiqa-global`, select the existing `.circleci/config.yml` on `fix/android-ci-debug-signing` (or the current reviewed branch), and run the pipeline. Configure the GitHub integration to publish its own status. Keep the existing GitHub Actions checks visible. Review the CircleCI plan and open-source eligibility before enabling builds. If the pipeline is not linked, committing this configuration alone will not execute it.

The single isolated job builds both Kotlin projects under CodeQL 2.27.6, runs its default Java/Kotlin scan, all existing Android JVM tests and lint, Ktor build/tests, and the mandatory real PostgreSQL integration suite. The APK must pass Android signature verification before it is copied to evidence. Reports include the commit, APK checksum, SARIF, test XML and runtime dependency inventories. There is no emulator instrumentation or production-signed release build in the current GitHub Actions CI scope; these are separate release gates.

## Local fallback

Use a **fresh, trusted checkout** with JDK 17 (`JAVA_HOME`), Android platforms 36/36.1 and build-tools 36.0.0, Docker, PostgreSQL client tools, curl, jq, tar and zstd. Do not point this test at any existing or production database. The integration test expects port 5432, so stop if that port is occupied; do not reuse the occupant. Run from the repository root in Bash:

```sh
db=$(docker run --rm -d -p 127.0.0.1:5432:5432 \
  -e POSTGRES_DB=rtiqa_integration -e POSTGRES_USER=rtiqa_test \
  -e POSTGRES_PASSWORD=rtiqa_test postgres:16) || exit 1
trap 'docker stop "$db" >/dev/null' EXIT
RTIQA_CI_DISPOSABLE_POSTGRES=1 bash scripts/ci/verify.sh
```

The script downloads the official pinned Java/Kotlin CodeQL bundle and checks its SHA-256, or accepts an existing trusted CodeQL 2.27.6 executable via `CODEQL_BIN` for local use. This avoids repeated downloads on a trusted workstation. Output is in `build/ci-evidence/`. A successful scan is not a zero-alert claim: inspect the SARIF findings before merge. Dependency inventories are evidence, not a replacement for GitHub's dependency graph submission or vulnerability alerts. CircleCI does not erase failed GitHub Actions checks or automatically upload CodeQL results into GitHub Security. Treat an unexecuted or failed alternative pipeline as unverified.
