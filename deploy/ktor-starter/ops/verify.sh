#!/usr/bin/env bash
# Requires a disposable PostgreSQL 17 cluster, never a remote database.
set -euo pipefail
cd "$(dirname "$0")"
container=${1:?supply the disposable CI PostgreSQL container}
source ./ci-pg-command.sh
sql() { pg psql -Xq -v ON_ERROR_STOP=1 -U rtiqa_test -d "$1"; }
[[ $(pg psql -XAtU rtiqa_test -d rtiqa_integration -c 'select current_database()') == rtiqa_integration ]]
pg createdb -U rtiqa_test foundation
echo 'CREATE SCHEMA auth; CREATE TABLE auth.users(id uuid PRIMARY KEY,email_confirmed_at timestamptz DEFAULT now(),banned_until timestamptz); CREATE TABLE auth.sessions(id uuid PRIMARY KEY,user_id uuid,not_after timestamptz);' | sql foundation
release=$(awk 'END {print NR}' ../src/main/resources/db/release.txt)
[[ "$release" == 14 || "$release" == 15 || "$release" == 16 || "$release" == 17 || "$release" == 18 || "$release" == 19 ]]
work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT
if [[ "$release" == 16 || "$release" == 17 || "$release" == 18 || "$release" == 19 ]]; then
    # Exercise the operator's exact psql plan from the deployed baseline. The
    # synthetic V14 manifest exists only in this disposable, isolated fixture.
    mkdir -p "$work/ops" "$work/src/main/resources/db"
    cp migrate.py "$work/ops/"
    cp -R ../src/main/resources/db/migration "$work/src/main/resources/db/"
    head -n 14 ../src/main/resources/db/release.txt > "$work/src/main/resources/db/release.txt"
    python3 "$work/ops/migrate.py" | sql foundation
    pg psql -Xq -v ON_ERROR_STOP=1 -v release=14 -U rtiqa_test -d foundation <verify-local.sql
    # A late failure must roll back all pending game migrations together, including their grants.
    if python3 migrate.py | sed '/^COMMIT;$/i SELECT 1 / 0;' | sql foundation 2>"$work/rollback"; then
        echo 'Expected the simulated late failure to abort the upgrade' >&2
        exit 1
    fi
    grep -Fq 'division by zero' "$work/rollback"
    pg psql -Xq -v ON_ERROR_STOP=1 -v release=14 -U rtiqa_test -d foundation <verify-local.sql
    echo 'V14 isolation and transaction rollback after the full candidate upgrade verified.'
fi
python3 migrate.py | sql foundation
python3 migrate.py | sql foundation
pg psql -Xq -v ON_ERROR_STOP=1 -v release="$release" -U rtiqa_test -d foundation <verify-local.sql
errors="$work/history-error"
if python3 migrate.py | sed 's/initial_schema/tampered_schema/g' | sql foundation 2>"$errors"; then
    echo 'History change was accepted' >&2
    exit 1
fi
grep -q "Migration history mismatch" "$errors"
# Restore in a fresh database on this ephemeral cluster, including synthetic Auth fixtures only.
pg createdb -U rtiqa_test recovery
pg pg_dump -U rtiqa_test -Fc -d foundation | pg pg_restore -U rtiqa_test -d recovery --single-transaction --exit-on-error
python3 migrate.py | sql recovery
echo 'Verified initial migration, replay, isolation, history protection and restore.'
bash drill.sh "$container"
