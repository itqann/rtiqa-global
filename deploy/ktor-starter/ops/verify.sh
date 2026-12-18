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
python3 migrate.py | sql foundation
python3 migrate.py | sql foundation
release=$(awk 'END {print NR}' ../src/main/resources/db/release.txt)
[[ "$release" == 14 || "$release" == 15 || "$release" == 16 ]]
pg psql -Xq -v ON_ERROR_STOP=1 -v release="$release" -U rtiqa_test -d foundation <verify-local.sql
errors=$(mktemp)
trap 'rm -f "$errors"' EXIT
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
