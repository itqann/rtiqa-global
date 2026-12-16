# Shared by verify.sh and drill.sh. Native mode accepts only ci-postgres.sh's private socket.
pg() {
    if [[ "$container" == native ]]; then
        [[ ${PGHOST:-} =~ ^/tmp/rtiqa-ci\.[[:alnum:]]{8}$ && ${PGPORT:-} == 5432 &&
           -S "$PGHOST/.s.PGSQL.5432" && -O "$PGHOST" && -f "$PGHOST/data/postmaster.pid" ]] || return 1
        "$@"
    else
        docker exec -i "$container" "$@"
    fi
}
