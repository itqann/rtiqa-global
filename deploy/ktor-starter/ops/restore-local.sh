#!/usr/bin/env bash
# Target must be a fresh isolated recovery clone with matching Auth and runtime role.
set -euo pipefail
cd "${1:?backup directory}"
sha256sum --check SHA256SUMS
unset PGSERVICE PGSERVICEFILE PGHOSTADDR PGOPTIONS PGPASSWORD
export PGHOST=127.0.0.1 PGPORT="${RECOVERY_PORT:?local recovery port}" PGDATABASE=rtiqa_recovery PGUSER=postgres
[[ $PGPORT =~ ^[0-9]+$ ]]
export PGSSLMODE=disable
[[ $(psql -XAtw -c "SELECT current_database()='rtiqa_recovery' AND to_regnamespace('mobile') IS NULL
 AND to_regclass('auth.users') IS NOT NULL AND to_regrole('rtiqa_runtime') IS NOT NULL") == t ]]
gpg --decrypt mobile.dump.gpg | pg_restore -w -d rtiqa_recovery --no-owner --exit-on-error --single-transaction
psql -Xw -v ON_ERROR_STOP=1 -c 'SELECT version,sha256 FROM mobile.schema_history ORDER BY version'
