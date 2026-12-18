#!/usr/bin/env bash
# Run one independently partitionable Gradle CI build lane.
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
LANE="${1:?usage: run-build-lane.sh <lane>}"
LANES="$ROOT/scripts/ci/build-lanes.txt"

entry="$(awk -F'|' -v lane="$LANE" '$1 == lane { print; found=1; exit } END { if (!found) exit 1 }' "$LANES")" || {
  echo "Unknown CI build lane: $LANE" >&2
  exit 2
}
IFS='|' read -r name workers tasks <<< "$entry"
LOG="${RUNNER_TEMP:-/tmp}/gradle-${LANE}.log"
cd "$ROOT"

set +e
./gradlew clean $tasks \
  -PskipUi \
  --configuration-cache \
  --max-workers="$workers" \
  -x :java:content-cache-postgres:test \
  -x :java:synvault-postgres:test \
  -x :java:synquest-postgres:test \
  --console=plain 2>&1 | tee "$LOG"
rc=${PIPESTATUS[0]}
set -e

bash "$ROOT/scripts/ci/summarize-gradle-log.sh" "$LOG"
exit "$rc"
