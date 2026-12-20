#!/usr/bin/env bash
# Run the specified test command against a fresh local cluster, then the SQL and recovery suites.
set -euo pipefail
ops=$(cd "$(dirname "$0")" && pwd)
bin=${PG17_BIN:-/usr/lib/postgresql/17/bin}
[[ "$bin" == /* && $# -gt 0 && $EUID -ne 0 ]]
export PATH="$bin:$PATH"
for tool in postgres initdb pg_ctl createdb psql pg_dump pg_restore; do
    [[ "$("$bin/$tool" --version)" == *" 17."* ]] || { echo "PostgreSQL 17 required: $tool" >&2; exit 1; }
done
for name in ${!PG@}; do unset "$name"; done
work=$(mktemp -d /tmp/rtiqa-ci.XXXXXXXX)
export PGHOST="$work" PGPORT=5432 PGUSER=rtiqa_test PGDATABASE=rtiqa_integration
cleanup() {
    if [[ -f "$work/data/postmaster.pid" ]]; then
        pg_ctl -D "$work/data" -m immediate -w stop || return 1
    fi
    rm -rf -- "$work"
}
trap cleanup EXIT
trap 'exit 130' INT TERM
# The existing JDBC integration suite targets only 127.0.0.1:5432/rtiqa_integration.
printf '%s\n' rtiqa_test >"$work/password"
initdb -D "$work/data" -U "$PGUSER" --auth-local=trust --auth-host=scram-sha-256 \
    --pwfile="$work/password" --encoding=UTF8 --locale=C >/dev/null
pg_ctl -D "$work/data" -l "$work/server.log" -o "-h 127.0.0.1 -p 5432 -k $work" -t 45 -w start ||
    { tail -20 "$work/server.log" >&2; exit 1; }
createdb "$PGDATABASE"
[[ $(psql -XAtw -c 'SHOW data_directory') == "$work/data" ]]
"$@"
bash "$ops/verify.sh" native
if [[ $(awk 'END {print NR}' "$ops/../src/main/resources/db/release.txt") -lt 18 && -f "$ops/verify-v18-candidate.sh" && -f "$ops/../src/main/resources/db/migration/V18__global_curriculum_hierarchy_and_authoring.sql" ]]; then
    bash "$ops/verify-v18-candidate.sh" native
fi
