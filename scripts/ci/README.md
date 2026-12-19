# CI scripts

## Gradle CI acceleration

- `build-lanes.txt` is the source of truth for the seven module lanes; all 51 modules
  must appear exactly once.
- `verify-build-lanes.sh` validates coverage/uniqueness.
- `run-build-lane.sh <lane>` runs one lane with bounded workers, configuration cache,
  and logging; `summarize-gradle-log.sh` reports executed/from-cache/up-to-date counts.
- `start-ydb.sh` / `stop-ydb.sh` launch the pinned `ydb-local-config.yaml` fixture for
  YDB-backed lanes without a post-start restart.
- `check-no-platform-document-extraction.sh` is the configuration-cache-safe production
  parser boundary check: it rejects Tika/PDFBox/OpenDataLoader dependencies, legacy source
  adapter/parser classes, and production `document/adapter` implementations. The legacy
  parser allowlist is empty after #948; test/evaluation compatibility code stays outside
  `src/main`.
- Measurements and dominant-cost analysis: [docs/ci/performance.md](../../docs/ci/performance.md).
- Testcontainers lifecycle reuse evidence and the fixture guard:
  [docs/ci/testcontainers-lifecycle.md](../../docs/ci/testcontainers-lifecycle.md) and
  `check-testcontainer-fixtures.sh`.

## Docker leak check

- **Workflow/job:** `Docker Leak Check` → `Run-scoped Docker leak detection` (`.github/workflows/docker-leak-check.yml`).
- **Local synthetic test:** `./scripts/ci/test-check-docker-leaks.sh` (creates a labeled container/network/volume, proves detection, proves an unlabeled resource is ignored, and removes only its own resources).
- **Real failure/timeout cleanup test:** `./scripts/ci/test-docker-failure-cleanup.sh` (starts a labeled Compose fixture, forces child failure and timeout, exercises `compose down`, verifies no run/project resources remain, and preserves unrelated/unlabeled containers; outer timeout 120s by default).
- **Verify a run/project:** `./scripts/ci/check-docker-leaks.sh --run <id> [--compose-project <name>] [--types containers,networks,volumes]`.
- The checker is read-only: it reports resources and exits non-zero; it never prunes, deletes, or stops containers.
- `Local Real Demo v1` runs the checker after teardown for its Compose project and run label.
