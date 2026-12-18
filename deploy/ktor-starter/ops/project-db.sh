#!/usr/bin/env bash
# Use only from an approved operator workstation. No automatic deployments.
set -euo pipefail
umask 077
cd "$(dirname "$0")"
ref=utihaatmnfqtlugrhpkj
if [[ ${1:-} == plan ]]; then exec python3 migrate.py; fi
root=$(realpath ../../..)
unset PGSERVICE PGSERVICEFILE PGHOSTADDR PGOPTIONS PGDATABASE PGUSER PGPORT PGPASSWORD
export PGHOST="db.$ref.supabase.co" PGPORT=5432 PGDATABASE=postgres PGUSER=postgres
export PGSSLMODE=verify-full PGCONNECT_TIMEOUT=10 PGGSSENCMODE=disable
if [[ -z ${PGSSLROOTCERT:-} ]]; then
    export PGSSLROOTCERT="$root/deploy/ktor-starter/src/dist/certs/supabase-roots.crt"
    printf '%s  %s\n' 6ecd239038a7db063a6619b71742372ecfe06c0b0ec12a9993fee4445bf0d4d6 "$PGSSLROOTCERT" | sha256sum -c - >/dev/null
fi
: "${PGPASSFILE:?use an external, mode 0600 pgpass file}"
[[ $PGPASSFILE == /* && -f $PGPASSFILE && -O $PGPASSFILE && ! -L $PGPASSFILE ]]
[[ $(stat -c %a "$PGPASSFILE") == 600 && $(realpath "$PGPASSFILE") != "$root"/* ]]
[[ $PGSSLROOTCERT == /* && -r $PGSSLROOTCERT ]]
case "${1:-}" in
  apply)
    [[ ${APPROVED_PROJECT_REF:-} == "$ref" ]] || exit 2
    python3 migrate.py | psql -X -w -v ON_ERROR_STOP=1
    ;;
  google-auth-apply)
    [[ ${APPROVED_PROJECT_REF:-} == "$ref" ]] || exit 2
    psql -X -w -v ON_ERROR_STOP=1 --single-transaction \
        --file=../src/main/resources/db/google-auth/V1__google_auth_boundary.sql
    ;;
  google-auth-configure)
    [[ ${APPROVED_PROJECT_REF:-} == "$ref" ]] || exit 2
    : "${GOOGLE_WEB_CLIENT_ID:?approved Web OAuth client ID required}"
    : "${GOOGLE_ANDROID_CLIENT_IDS:?comma-separated certificate-approved Android OAuth client IDs required}"
    psql -X -w -v ON_ERROR_STOP=1 --single-transaction \
        --set=web_client_id="$GOOGLE_WEB_CLIENT_ID" --set=android_client_ids="$GOOGLE_ANDROID_CLIENT_IDS" \
        --file=google-auth-configure.sql
    ;;
  backup)
    : "${BACKUP_RECIPIENT:?set a verified GPG fingerprint}"
    : "${BACKUP_DIR:?set a protected directory outside the checkout}"
    [[ $BACKUP_RECIPIENT =~ ^[0-9A-Fa-f]{40}$ && $BACKUP_DIR == /* && -d $BACKUP_DIR ]]
    [[ $(realpath "$BACKUP_DIR") != "$root" && $(realpath "$BACKUP_DIR") != "$root"/* ]]
    out=$(mktemp -d "$BACKUP_DIR/global-$(date -u +%Y%m%dT%H%M%SZ)-XXXXXX")
    pg_dump -w --format=custom --schema=mobile --no-owner |
        gpg --batch --encrypt --recipient "$BACKUP_RECIPIENT" --output "$out/mobile.partial"
    mv "$out/mobile.partial" "$out/mobile.dump.gpg"
    (cd "$out" && sha256sum mobile.dump.gpg > SHA256SUMS)
    printf 'Encrypted application snapshot %s\n' "$out"
    ;;
  *) echo 'Usage: project-db.sh plan|apply|google-auth-apply|google-auth-configure|backup' >&2; exit 2 ;;
esac
