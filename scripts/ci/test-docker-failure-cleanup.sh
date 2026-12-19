#!/usr/bin/env bash
# #842: verify real Docker Compose lifecycle teardown after forced child failure and timeout.
# Uses only project/run-scoped teardown; never prunes unrelated or unlabeled resources.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
CHECK="$ROOT/scripts/ci/check-docker-leaks.sh"
COMPOSE_FILE="$ROOT/deployments/docker/compose.docker-failure-test.yaml"
PROJECT="ogce-failure-$(date +%s)-$$"
RUN_ID="run-$PROJECT"
UNRELATED_RUN="other-$RUN_ID"
UNLABELED="ogce-unrelated-unlabeled-$PROJECT"
UNRELATED_LABELED="ogce-unrelated-labeled-$PROJECT"
OUTER_LIMIT_SECONDS="${OGCE_FAILURE_TEST_TIMEOUT_SECONDS:-120}"
export OGCE_RUN_ID="$RUN_ID"

if [ "${OGCE_FAILURE_TEST_INNER:-}" != "1" ]; then
  exec env OGCE_FAILURE_TEST_INNER=1 timeout --kill-after=5s "${OUTER_LIMIT_SECONDS}s" \
    "$0" "$@"
fi

cleanup() {
  timeout 30s docker compose --project-name "$PROJECT" -f "$COMPOSE_FILE" down \
    --remove-orphans --volumes >/dev/null 2>&1 || true
  docker rm -f "$UNLABELED" "$UNRELATED_LABELED" >/dev/null 2>&1 || true
}
trap cleanup EXIT

compose() {
  timeout 30s docker compose \
    --project-name "$PROJECT" -f "$COMPOSE_FILE" "$@"
}

wait_running() {
  local id state
  for _ in $(seq 1 30); do
    id="$(compose ps -q fixture 2>/dev/null | head -1 || true)"
    if [ -n "$id" ]; then
      state="$(docker inspect -f '{{.State.Running}}' "$id" 2>/dev/null || true)"
      if [ "$state" = "true" ]; then
        return 0
      fi
    fi
    sleep 1
  done
  echo "FAIL: fixture container did not start" >&2
  compose logs --tail=40 fixture >&2 || true
  exit 1
}

assert_unrelated_preserved() {
  local phase="$1"
  docker inspect "$UNLABELED" >/dev/null 2>&1 \
    || { echo "FAIL: unlabeled unrelated container removed during $phase" >&2; exit 1; }
  docker inspect "$UNRELATED_LABELED" >/dev/null 2>&1 \
    || { echo "FAIL: other-run labeled container removed during $phase" >&2; exit 1; }
}

teardown_and_verify() {
  local case_name="$1"
  timeout 30s docker compose --project-name "$PROJECT" -f "$COMPOSE_FILE" down \
    --remove-orphans --volumes >/dev/null
  "$CHECK" --run "$RUN_ID" --compose-project "$PROJECT" \
    --types containers,networks,volumes
  assert_unrelated_preserved "$case_name teardown"
  echo "PASS: $case_name teardown left no run/project-scoped resources"
}

run_case() {
  local case_name="$1" child_command="$2" expected_rc="$3" child_timeout="$4"
  echo "=== $case_name ==="
  compose up -d >/dev/null
  wait_running
  local running_ids
  running_ids="$(docker ps -q --filter "label=ogce.run=$RUN_ID")"
  if [ -z "$running_ids" ]; then
    echo "FAIL: fixture has no run label ogce.run=$RUN_ID" >&2
    exit 1
  fi
  compose exec -T fixture sh -c 'test -d /data' \
    || { echo "FAIL: fixture volume check failed" >&2; exit 1; }

  set +e
  timeout --kill-after=2s "${child_timeout}s" \
    docker compose --project-name "$PROJECT" -f "$COMPOSE_FILE" \
    exec -T fixture sh -c "$child_command" >/dev/null 2>&1
  local rc=$?
  set -e
  if [ "$rc" -ne "$expected_rc" ]; then
    echo "FAIL: $case_name expected rc=$expected_rc, got $rc" >&2
    exit 1
  fi
  echo "PASS: $case_name produced expected child result rc=$rc"
  teardown_and_verify "$case_name"
}

# Preserve unrelated resources for the full test duration. The unlabeled
# container must never be selected by run-label filtering; the other-run
# container must never be touched by this invocation's scoped teardown.
timeout 30s docker run -d --name "$UNLABELED" alpine:3.20 sleep 300 >/dev/null
timeout 30s docker run -d --name "$UNRELATED_LABELED" \
  --label ogce.dev=true --label "ogce.run=$UNRELATED_RUN" alpine:3.20 sleep 300 >/dev/null

run_case "forced-test-failure" "exit 23" 23 5
run_case "timeout-with-teardown" "sleep 30" 124 2

echo "PASS: Docker failure and timeout cleanup verified (run=$RUN_ID project=$PROJECT)"
