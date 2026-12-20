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
if [[ "$release" == 19 && "$container" == native ]]; then
    # Exercise the actual operator loader on the disposable restored copy with synthetic labels.
    bank="$work/test-bank.csv"
    cup_query() { pg psql -XqAt -U rtiqa_test -d recovery -c "$1"; }
    load_bank() { pg psql -Xq -U rtiqa_test -d recovery -f load-logic-cup.sql; }
    count_query="SELECT count(*) FROM mobile.tournament_questions WHERE correct_option_index=2"
    (
        printf '%s\n' 'question_index,prompt_ar,prompt_en,options_ar,options_en,correct_option_index'
        for index in {1..10}; do
            printf '%s,اختبار %s,Fixture %s,"%s","%s",2\n' "$index" "$index" "$index" \
                '[""أ"",""ب"",""ج"",""د""]' '[""A"",""B"",""C"",""D""]'
        done
    ) >"$bank"
    if echo "UPDATE mobile.tournaments SET status='UPCOMING' WHERE slug='logic-cup'" | sql recovery 2>"$errors"; then
        echo 'Publication accepted without a question bank' >&2
        exit 1
    fi
    grep -Fq 'A complete private Logic Cup question bank is required' "$errors"
    if pg psql -Xq -U rtiqa_test -d recovery -c 'SET ROLE rtiqa_runtime' \
        -f load-logic-cup.sql <"$bank" 2>"$errors"; then
        echo 'Runtime role imported a private bank' >&2
        exit 1
    fi
    load_bank <"$bank"
    [[ $(cup_query "$count_query") == 10 ]]
    if head -n 10 "$bank" | load_bank 2>"$errors"; then
        echo 'Incomplete import accepted' >&2
        exit 1
    fi
    grep -Fq 'Invalid Logic Cup bank' "$errors"
    if sed '$s/,2$/,9/' "$bank" | load_bank 2>"$errors"; then
        echo 'Invalid answer index accepted' >&2
        exit 1
    fi
    [[ $(cup_query "$count_query") == 10 ]]
    [[ $(cup_query "SET ROLE rtiqa_runtime; SELECT mobile.logic_cup_state()->>'status'") == UNAVAILABLE ]]
    echo "UPDATE mobile.tournaments SET status='UPCOMING' WHERE slug='logic-cup'" | sql recovery
    if load_bank <"$bank" 2>"$errors"; then
        echo 'Import overwrote a published bank' >&2
        exit 1
    fi
    grep -Fq 'Only the unpublished Logic Cup can be loaded' "$errors"
    echo 'Private bank import, rollback and draft publication guard verified.'
fi
bash drill.sh "$container"
