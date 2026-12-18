# Java CI Performance Report

**Baseline:** `f208896d` (PR #1096)
**Performance branch:** `perf/ci-build-acceleration` (PR #1097)
**Scope:** CI build orchestration only; no application runtime behavior or test assertions changed.

## Summary

Five completed CI runs on the optimized branch reduced the `Java CI with Gradle` workflow
wall time from a main-branch median of **982s** to **540s** (**45.0% faster**), and
reduced the aggregate `Build All Modules` gate from **973s** to **540s** (**44.5%
faster**). The 90th-percentile workflow time dropped from **1029s** to **619s**
(**39.8% faster**, nearest-rank percentile over five samples).

The biggest remaining and original time consumer is **live-service integration test
startup**, especially the `synflux` lane (`:java:synflux:test`), not compilation.

## Measurements

Method: workflow durations are from GitHub Actions `startedAt` to `updatedAt`; all
samples are successful workflow runs. Percentiles are nearest-rank over five samples
(P50 is the median; P90 is the 5th sorted sample). Baseline samples are the five most
recent completed `main` runs before PR #1097. Optimized samples are five runs of PR
#1097 run `50356526156` (attempts 1-5; reruns keep the same commit and restore cache).

| Sample | Baseline main run total (s) | Baseline Build All Modules (s) | Optimized run total (s) | Optimized Build All Modules (s) |
|---|---:|---:|---:|---:|
| 1 | 922 | 914 | 540 | 540 |
| 2 | 990 | 981 | 538 | 538 |
| 3 | 810 | 802 | 619 | 619 |
| 4 | 982 | 973 | 553 | 553 |
| 5 | 1029 | 1020 | 508 | 508 |
| **P50** | **982** | **973** | **540** | **540** |
| **P90** | **1029** | **1020** | **619** | **619** |
| **Mean** | **947** | **938** | **552** | **552** |

Baseline run IDs: `50345064557`, `50339376970`, `50319385635`, `50293007906`,
`50281506828`. Optimized run: `50356526156`.

Optimized run 5 lane durations (seconds):

| Lane | Duration | Modules |
|---|---:|---|
| `synflux` | 486 | 1 |
| `relix` | 466 | 1 |
| `synquest` | 315 | 4 |
| `storage-cassandra` | 277 | 6 |
| `ingestion` | 265 | 1 |
| `core` | 202 | 34 |
| `ydb` | 145 | 4 |
| `Build All Modules` gate | 6 | 51 (coverage verified) |
| `Replica Read Parity` | 58 | separate check |

The first optimized run was cold for the new lane build-cache keys. Run 3 was a
transient outlier (`synquest` 581s vs 301-343s in the other samples); all runs passed.

## Stage results

### Stage 1 — Build-cache experiment

- Removed `--no-build-cache`; `clean` was retained through the first comparison and
  removed only after configuration-cache reuse was validated (fresh CI checkouts have
  no build outputs).
- Live-service test tasks are explicitly **not** cacheable/up-to-date (`outputs.cacheIf
  false`, `outputs.upToDateWhen false`) so Testcontainers/YDB coverage always executes.
- Cold run 1: **0** `FROM-CACHE`, **783** executed task invocations across lanes.
- Warm run 2: **200** `FROM-CACHE`, **436** executed; warm run 5: **200** `FROM-CACHE`,
  **435** executed (31.5% of cache-eligible invoked+restored tasks).
- Warm-cache per-lane improvement from run 1 to run 2: `core` 277s -> 181s,
  `ydb` 200s -> 160s, `synquest` 343s -> 292s, `relix` 439s -> 396s,
  `ingestion` 280s -> 248s; `synflux` remained ~512s because its live tests always run.
- The workflow wall time barely changed on warm reruns (540s -> 538s) because the
  `synflux` critical path dominates; build cache reduces compile/package work, not
  live-service test duration.

### Stage 2 — Configuration cache

- Enabled `org.gradle.configuration-cache=true`.
- Fixed the only configuration-cache blocker found by dry-run: the root
  `checkNoPlatformDocumentExtraction` task captured the Gradle project inside its task
  action. It now calls `scripts/ci/check-no-platform-document-extraction.sh` via a
  config-cache-safe `Exec` task with equivalent checks.
- Validated configuration-cache dry run for `buildAll`, actual `:java:syntology:test`,
  and the live YDB lane. Local reuse reports `Configuration cache entry reused`.
- CI finding: the first matrix runs restored a configuration cache key that did not
  vary by commit and had been populated with the old `clean` task graph; `clean`
  also invalidated reuse because it mutates the filesystem state captured by the
  cache. The final workflow change removes `clean` from lanes and versions the
  config-cache key by commit SHA plus lane. On cold configuration calculation, CI
  observed `Calculating task graph` taking about **2m23s** per lane before task
  execution; this is the largest avoidable per-lane overhead and should disappear on
  warm runs once the post-fix commit populates the new keys.
- This final key-only change was not included in the five-run table above because CI
  rerun benchmarking was intentionally stopped after identifying the cause.

### Stage 3 — Parallel full-build partitioning

- All 51 Gradle modules are assigned exactly once across seven lanes in
  `scripts/ci/build-lanes.txt`; `scripts/ci/verify-build-lanes.sh` fails if a module
  is missing, duplicated, or unknown.
- Workers are bounded per lane (`--max-workers=2` for live-service lanes, `3` for
  `core`) to avoid oversubscription on 4-core/16GB GitHub runners.
- The aggregate `Build All Modules` job preserves the existing required check name
  and only passes if every lane succeeds.
- `.github/workflows/gradle-full.yml` retains a scheduled/manual full-repository
  `buildAll` verification path as rollback/acceptance fallback.
- Kept the existing three Postgres Testcontainers exclusions and all other module
  build/test tasks; `Replica Read Parity` remains its own check.

### Stage 4 — YDB startup optimization

- Replaced `docker cp` + `docker exec sed` + `docker restart` with a pinned
  preconfigured `deployments/ci/ydb-local-config.yaml` mounted read-only and passed
  via `--config-path` at container launch.
- The config enables the four fulltext/unique feature flags and
  `table_service_config.enable_hybrid_search` before YDB starts.
- Local healthy startup: **6-7s** (previous workflow setup/config/restart was ~31s).
  On fresh GitHub runners observed healthy startup is **15-22s**, including image
  pull/startup; the restart is eliminated and `synquest-ydb`/`synvault-ydb` tests pass.
- `scripts/ci/start-ydb.sh` fails fast on unhealthy state and copies the CA to
  `/tmp/ydb-ca.pem`; `scripts/ci/stop-ydb.sh` cleans up in `always()` steps.

## Largest time consumers and priorities

From the local baseline profile and CI lane timings:

1. **`synflux` live-service tests (`:java:synflux:test`) — critical path.**
   Local profile: task **7m15s** (module 7m24s); CI lane **8m20-8m36s**.
   JUnit XML method times sum to only ~6s while the task takes minutes because
   Testcontainers/static Cassandra setup dominates. `TenantFilterRegistrationTest`
   starts a dedicated `CassandraContainer` for one test, leaving a multi-minute gap
   before the remaining classes. This lane alone determines most CI wall time.
2. **`relix` live-service tests (`:java:relix:test`) — second largest.**
   Local task **5m25s**; CI lane **6m34-7m20s**. Multiple test classes each instantiate
   their own Neo4j/Cassandra containers (`neo4j:5.26`, `neo4j:5.26.32`,
   `cassandra:4.1.12`).
3. **`synquest` and `ingestion` live-service tests** — local tasks **4m05s** and
   **4m02s**; CI lanes ~4-5m and ~4m respectively. Same Testcontainers startup pattern.
4. **Configuration-cache cold calculation** — observed **~2m23s** per lane on CI
   before the final key/no-clean fix. Warm reuse should remove this overhead; verify
   on the next PR run rather than looping reruns.
5. **YDB startup** — now 15-22s on fresh runners (6-7s locally), no longer a major
   critical-path item.

The highest-value follow-up is therefore reducing Testcontainers startup/duplication
in `synflux` and `relix` (shared module-level containers or moving single-test
containers to existing shared support), not further Gradle cache tuning. That requires
test-infrastructure work and should be a separate, focused change outside this
CI-only PR.

## Rollback

- Revert `.github/workflows/gradle-build.yml` to the single `buildAll` job and run
  `.github/workflows/gradle-full.yml` as the full verification path.
- Remove `org.gradle.configuration-cache=true` from `gradle.properties` (or run with
  `--no-configuration-cache`) if a new Gradle task becomes incompatible.
- Lane assignments are data-only in `scripts/ci/build-lanes.txt`; workers are bounded
  per lane for reproducible memory behavior.
