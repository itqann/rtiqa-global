#!/usr/bin/env bash
# GitHub-hosted Ubuntu only. Prefer the runner toolchain, otherwise use signed PGDG packages.
set -euo pipefail
if [[ -x /usr/lib/postgresql/17/bin/postgres && -x /usr/lib/postgresql/17/bin/pg_dump ]]; then exit 0; fi
source /etc/os-release
[[ ${GITHUB_ACTIONS:-} == true && ${CI_RUNNER_KIND:-} == github-hosted && "$ID" == ubuntu && "$VERSION_CODENAME" == noble ]]
key=/usr/share/postgresql-common/pgdg/apt.postgresql.org.asc
if [[ ! -r "$key" ]]; then
    tmp=$(mktemp)
    trap 'rm -f "$tmp"' EXIT
    curl --fail --silent --show-error --location --retry 4 --max-time 30 \
        https://www.postgresql.org/media/keys/ACCC4CF8.asc -o "$tmp"
    [[ $(gpg --batch --show-keys --with-colons "$tmp" | awk -F: '/^pub:/{p=1} /^fpr:/ && p{print $10;p=0}') == B97B0AFCAA1A47F044F244A07FCC7D46ACCC4CF8 ]]
    sudo install -D -m 0644 "$tmp" "$key"
fi
if ! grep -Eqs '^[[:space:]]*(deb[[:space:]]|URIs:).*apt[.]postgresql[.]org/pub/repos/apt' /etc/apt/sources.list.d/*.{list,sources} /etc/apt/sources.list; then
    echo "deb [signed-by=$key] https://apt.postgresql.org/pub/repos/apt noble-pgdg main" |
        sudo tee /etc/apt/sources.list.d/rtiqa-pgdg.list >/dev/null
fi
sudo apt-get -o Acquire::Retries=4 update -qq
# Avoid auto-creating a second cluster on port 5432.
sudo install -d /etc/postgresql-common/createcluster.d
echo 'create_main_cluster = false' | sudo tee /etc/postgresql-common/createcluster.d/99-rtiqa.conf >/dev/null
sudo env DEBIAN_FRONTEND=noninteractive apt-get -o Acquire::Retries=4 install -y --no-install-recommends postgresql-17 postgresql-client-17
