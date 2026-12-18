#!/usr/bin/env bash
# Stop and remove the local YDB fixture container.
set -euo pipefail
NAME="${1:-ydb-poc}"
docker rm -f "$NAME" >/dev/null 2>&1 || true
