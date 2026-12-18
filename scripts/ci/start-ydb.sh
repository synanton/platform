#!/usr/bin/env bash
# Start the pinned local YDB fixture with all required CI flags enabled before launch.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
NAME="${1:-ydb-poc}"
IMAGE="ydbplatform/local-ydb:26.3.1.16"
CONFIG="$ROOT/deployments/ci/ydb-local-config.yaml"

if [ ! -f "$CONFIG" ]; then
  echo "Missing pinned YDB config: $CONFIG" >&2
  exit 1
fi
docker rm -f "$NAME" >/dev/null 2>&1 || true
started=$(date +%s)
docker run -d --name "$NAME" -h localhost \
  -p 2135:2135 -p 2136:2136 -p 8765:8765 \
  -v "$CONFIG:/ydb-config.yaml:ro" \
  "$IMAGE" --config-path /ydb-config.yaml >/dev/null

for _ in $(seq 1 60); do
  status="$(docker inspect --format '{{.State.Health.Status}}' "$NAME" 2>/dev/null || echo starting)"
  if [ "$status" = "healthy" ]; then
    docker cp "$NAME:/ydb_certs/ca.pem" /tmp/ydb-ca.pem >/dev/null
    chmod 644 /tmp/ydb-ca.pem
    echo "YDB healthy in $(( $(date +%s) - started ))s (container=$NAME)"
    exit 0
  fi
  if [ "$status" = "unhealthy" ] || [ "$status" = "exited" ]; then
    echo "YDB failed to start (status=$status)" >&2
    docker logs "$NAME" 2>&1 | tail -40 >&2 || true
    exit 1
  fi
  sleep 2
done
echo "YDB did not become healthy in 120s" >&2
docker logs "$NAME" 2>&1 | tail -40 >&2 || true
exit 1
