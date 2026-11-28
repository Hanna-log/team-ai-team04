#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 1 ]]; then
    printf 'Usage: %s {baseline@v1|empty-activity@v1|busy-activity@v1}\n' "$0" >&2
    exit 2
fi

root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
case "$1" in
    baseline@v1) dataset="$root/v1/baseline.sql" ;;
    empty-activity@v1) dataset="$root/v1/empty-activity.sql" ;;
    busy-activity@v1) dataset="$root/v1/busy-activity.sql" ;;
    *) printf 'Unknown dataset: %s\n' "$1" >&2; exit 2 ;;
esac

# Use the selected local Docker daemon throughout this run.
unset DOCKER_HOST DOCKER_CONTEXT DOCKER_TLS_VERIFY DOCKER_CERT_PATH
context="$(docker context show)"
endpoint="$(docker context inspect "$context" --format '{{.Endpoints.docker.Host}}')"
if [[ "$endpoint" != unix:///* ]]; then
    printf 'Select a Docker context with a local Unix socket.\n' >&2
    exit 1
fi
docker_cli=(docker --context "$context")
container=''
cleanup() {
    local status=$?
    if [[ -n "$container" ]] && ! "${docker_cli[@]}" rm -fv "$container" >/dev/null; then
        printf 'Could not remove fixture container %s (Docker context %s).\n' "$container" "$context" >&2
        if [[ "$status" -eq 0 ]]; then
            status=1
        fi
    fi
    exit "$status"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

container="$("${docker_cli[@]}" create --pull=never --network none \
    -e POSTGRES_DB=fixtures -e POSTGRES_HOST_AUTH_METHOD=trust \
    postgres:17.6 -c listen_addresses=127.0.0.1 -c timezone=UTC)"
"${docker_cli[@]}" start "$container" >/dev/null

# TCP loopback is available only after the image finishes its socket-only initialization.
for ((attempt = 0; attempt < 60; attempt++)); do
    if "${docker_cli[@]}" exec "$container" pg_isready -q -h 127.0.0.1 -U postgres -d fixtures; then
        break
    fi
    sleep 1
done
if [[ "$attempt" -eq 60 ]]; then
    printf 'Fixture PostgreSQL did not become ready.\n' >&2
    exit 1
fi

psql=("${docker_cli[@]}" exec -i "$container" psql -X -qAt -v ON_ERROR_STOP=1 -U postgres -d fixtures)
# One transaction covers schema and data; the snapshot is emitted only after commit.
cat "$root/v1/schema.sql" "$dataset" | "${psql[@]}" --single-transaction -f -
"${psql[@]}" -f - < "$root/v1/snapshot.sql"
