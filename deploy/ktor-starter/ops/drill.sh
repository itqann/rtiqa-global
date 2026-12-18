#!/usr/bin/env bash
# Self-contained CI round trip, never reads a production backup or a real key.
set -euo pipefail
cd "$(dirname "$0")"
container=${1:?disposable test container}
db=${2:-foundation}
user=${3:-rtiqa_test}
[[ "$db:$user" == foundation:rtiqa_test || "$db:$user" == authverify:postgres ]]
source ./ci-pg-command.sh
sql() { pg psql -XAtq -v ON_ERROR_STOP=1 -U "$user" -d "$1"; }
[[ $(echo 'select current_database()' | sql "$db") == "$db" ]]
export GNUPGHOME
GNUPGHOME=$(mktemp -d)
trap 'gpgconf --kill gpg-agent; rm -rf -- "$GNUPGHOME"' EXIT
gpg --batch --pinentry-mode loopback --passphrase '' --quick-generate-key 'CI <restore@example.invalid>' rsa2048 encr 1d
if [[ "$db" == foundation ]]; then
    fingerprint=$(gpg --batch --with-colons --fingerprint restore@example.invalid | awk -F: '/^fpr:/{print $10; exit}')
    [[ "$fingerprint" =~ ^[[:xdigit:]]{40}$ ]]
    RTIQA_DRILL_RECIPIENT="$fingerprint" python3 -B ../../../scripts/test-release-signing.py \
        SigningGatesTest.test_owner_backup_roundtrip_on_disposable_fixture
fi
snapshot="$GNUPGHOME/mobile.gpg"
pg pg_dump -U "$user" -Fc --schema=mobile --no-owner -d "$db" |
    gpg --batch --encrypt --recipient restore@example.invalid --output "$snapshot"
sha256sum "$snapshot" | sha256sum --check
pg createdb -U "$user" rtiqa_recovery
restore() { pg pg_restore --single-transaction --exit-on-error --no-owner -U "$user" -d rtiqa_recovery; }
pg pg_dump -U "$user" -Fc --schema=auth -d "$db" | restore
gpg --batch --decrypt "$snapshot" | restore
python3 migrate.py | sql rtiqa_recovery
for table in auth.users mobile.profiles mobile.organizations mobile.courses mobile.safety_reviews; do
    query="SELECT count(*) FROM $table"
    [[ $(echo "$query" | sql "$db") == $(echo "$query" | sql rtiqa_recovery) ]]
done
[[ $(echo "SET ROLE rtiqa_runtime; SELECT count(*) FROM mobile.profiles" | sql rtiqa_recovery) == 0 ]]
echo 'Encrypted application archive, Auth pairing, replay and isolation verified.'
