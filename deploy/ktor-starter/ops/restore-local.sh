#!/usr/bin/env bash
# Target must be a fresh isolated recovery clone with matching Auth and runtime role.
set -euo pipefail
cd "${1:?backup directory}"
[[ $(sha256sum mobile.dump.gpg) == "$(cat SHA256SUMS)" ]]
: "${TRUSTED_SHA256:?supply the digest from the independent backup register}"
[[ $(sha256sum mobile.dump.gpg | cut -d ' ' -f1) == "$TRUSTED_SHA256" ]]
gpg --batch --decrypt mobile.dump.gpg >/dev/null
unset PGSERVICE PGSERVICEFILE PGHOSTADDR PGOPTIONS PGPASSWORD
export PGHOST=127.0.0.1 PGPORT="${RECOVERY_PORT:?local recovery port}" PGDATABASE=rtiqa_recovery PGUSER=postgres
[[ -f mobile.dump.gpg && ! -L mobile.dump.gpg ]]
[[ $PGPORT =~ ^[0-9]+$ ]]
export PGSSLMODE=disable
[[ $(psql -XAtw -c "SELECT current_database()='rtiqa_recovery' AND to_regnamespace('mobile') IS NULL
 AND to_regclass('auth.users') IS NOT NULL AND to_regclass('auth.sessions') IS NOT NULL
 AND EXISTS(SELECT FROM pg_roles WHERE rolname='rtiqa_runtime' AND NOT
 (rolsuper OR rolcreaterole OR rolcreatedb OR rolbypassrls OR rolreplication))") == t ]]
gpg --decrypt mobile.dump.gpg | pg_restore -w -d rtiqa_recovery --no-owner --exit-on-error --single-transaction
psql -Xw -v ON_ERROR_STOP=1 -c 'SELECT version,sha256 FROM mobile.schema_history ORDER BY version'
