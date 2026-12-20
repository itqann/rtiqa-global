#!/usr/bin/env bash
# Disposable CI PostgreSQL 17 verification for candidate V18 global curriculum migration.
# Does NOT modify release.txt, V1-V17 migrations, or any remote database.
set -euo pipefail
cd "$(dirname "$0")"
container=${1:?supply the disposable CI PostgreSQL container}
source ./ci-pg-command.sh

db="foundation_v18"
recovery="recovery_v18"
sql() { pg psql -Xq -v ON_ERROR_STOP=1 -U rtiqa_test -d "$1"; }

[[ $(pg psql -XAtU rtiqa_test -d rtiqa_integration -c 'select current_database()') == rtiqa_integration ]]
candidate="../src/main/resources/db/migration/V18__global_curriculum_hierarchy_and_authoring.sql"
[[ -f "$candidate" ]] || { echo "Missing candidate migration: $candidate" >&2; exit 1; }

work=$(mktemp -d)
trap 'rm -rf -- "$work"' EXIT

mkdir -p "$work/ops" "$work/src/main/resources/db"
cp migrate.py "$work/ops/"
cp -R ../src/main/resources/db/migration "$work/src/main/resources/db/"
head -n 17 ../src/main/resources/db/release.txt > "$work/src/main/resources/db/release.txt"
printf '%s\n' 'V18__global_curriculum_hierarchy_and_authoring.sql' >> "$work/src/main/resources/db/release.txt"

pg createdb -U rtiqa_test "$db"
echo 'CREATE SCHEMA auth; CREATE TABLE auth.users(id uuid PRIMARY KEY,email_confirmed_at timestamptz DEFAULT now(),banned_until timestamptz); CREATE TABLE auth.sessions(id uuid PRIMARY KEY,user_id uuid,not_after timestamptz);' | sql "$db"

# 1. Start from approved V1-V17 baseline
python3 migrate.py | sql "$db"
sed "s/current_database() <> 'foundation'/current_database() <> '$db'/" verify-local.sql | \
    pg psql -Xq -v ON_ERROR_STOP=1 -v release=17 -U rtiqa_test -d "$db"

# 2. Simulated late failure during V18 upgrade must roll back cleanly
if python3 "$work/ops/migrate.py" | sed '/^COMMIT;$/i SELECT 1 / 0;' | sql "$db" 2>"$work/rollback"; then
    echo 'Expected simulated late failure to abort V18 upgrade' >&2
    exit 1
fi
grep -Fq 'division by zero' "$work/rollback"
sed "s/current_database() <> 'foundation'/current_database() <> '$db'/" verify-local.sql | \
    pg psql -Xq -v ON_ERROR_STOP=1 -v release=17 -U rtiqa_test -d "$db"

# 3. Apply V1-V18, replay idempotently, and run full V18 isolation & composite-FK assertions
python3 "$work/ops/migrate.py" | sql "$db"
python3 "$work/ops/migrate.py" | sql "$db"
sed "s/current_database() <> 'foundation'/current_database() <> '$db'/" verify-local.sql | \
    pg psql -Xq -v ON_ERROR_STOP=1 -v release=18 -U rtiqa_test -d "$db"

# 4. Dump/restore round-trip and replay against fresh database
pg createdb -U rtiqa_test "$recovery"
pg pg_dump -U rtiqa_test -Fc -d "$db" | pg pg_restore -U rtiqa_test -d "$recovery" --single-transaction --exit-on-error
python3 "$work/ops/migrate.py" | sql "$recovery"
echo 'Candidate V18 upgrade, rollback, replay, RLS, composite FK, and restore verified.'
