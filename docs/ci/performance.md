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

## Post-Testcontainers baseline (#1098)

Five comparable runs of `gradle-build.yml` on merged `main` commit `be7b2d77` (run
`50457737662`, attempts 1-5, all green):

| Attempt | Workflow total (s) | Critical lane | Critical lane (s) |
|---|---:|---|---:|
| 1 | 357 | relix | 338 |
| 2 | 380 | relix | 354 |
| 3 | 381 | relix | 355 |
| 4 | 371 | relix | 348 |
| 5 | 342 | relix / synflux tied | 311 |
| **Median** | **371** | **relix** | **348** |
| **P90 (nearest-rank)** | **381** | **relix** | **355** |
| **Mean** | **366** | | |

Lane medians (seconds; jobs run concurrently, so do not sum these):
`relix` **348**, `synflux` 311, `synquest` 307, `storage-cassandra` 297,
`ingestion` 275, `core` 192, `ydb` 187; aggregate `Build All Modules` gate 6-8s;
`Replica Read Parity` 56-124s. The workflow total is critical-lane time plus
runner scheduling and gate overhead (roughly 20-31s).

### Updated breakdown

- **Critical path:** `:java:relix:test` remains the main workflow bottleneck in
  four of five runs (tied with `synflux` in run 5). Relix job time decomposes in
  attempt 5 as ~41s Gradle configuration + cached compile (~2s) + **240s test
  task** + cleanup/overhead.
- **Gradle configuration/execution:** configuration-cache restore artifacts were
  present, but Gradle still reported `Calculating task graph as no cached
  configuration is available` and stored a new entry in every lane/run. The
  relix configuration phase is ~41s; execution is dominated by the test task.
  Configuration-cache cold calculation remains a separate P3 optimization.
- **Test execution vs infrastructure:** relix test methods themselves run in
  ~25-40s, but a ~200s gap occurs when the first Cassandra-backed integration
  class initializes `RelixCassandraTestSupport`. Local container startup is ~35s;
  the dominant remaining cost is `SchemaInstaller` issuing 183 sequential DDL
  statements across 39 tables (max 53 statements on one table).
- **Cache restoration/task execution (attempt 5, all lanes):** 901 Gradle task
  invocations total: 437 executed, **200 from cache**, 138 up-to-date, 115
  no-source, 11 skipped, 0 failed. Build cache and dependency cache restoration
  remain healthy.
- **Runner/concurrency utilization:** seven lane jobs plus Replica Read Parity
  overlap at peak (peak 8 concurrent GitHub-hosted 4-vCPU/16GB runners; each lane
  has its own runner). Lanes use bounded `--max-workers=2` (`core` = 3), so the
  configured lane worker cap sums to 15 across the 7 build runners. GitHub does
  not expose per-runner CPU/RSS telemetry to workflows; job timings and lane
  concurrency are the reproducible utilization evidence.

## #1099 optimization: parallel Cassandra schema installation

The measured remaining bottleneck was Cassandra schema bootstrap, not container
count. `SchemaInstaller` now builds one ordered DDL chain per table and runs up to
eight table chains concurrently, longest chains first. Statements within a table
still execute in original migration order; migration files and all schema
checks/assertions are unchanged. This benefits every Cassandra-backed lane
(`relix`, `synflux`, `synquest`, `ingestion`, `storage-cassandra`) because they
all call the same `SchemaInstaller`.

Local verification (same image caches, sequential-class test execution):

| Suite | Before `SchemaInstaller` change | After |
|---|---:|---:|
| `:java:synflux:test` | 4m39s | **1m36s** |
| `:java:relix:test` | 4m53s | **1m50s** |
| `:java:ingestion-cache:test` (`SchemaInventoryTest`) | — | passed (81s incl. cold startup) |

`SchemaInventoryTest` verifies every migration table and expanded column remains
present; both full module suites executed all existing integration tests and
passed. CI lane measurements for this optimization should be collected after the
focused optimization PR merges rather than inferred from local timings.

### CI result for the schema-install optimization (PR #1100)

PR #1100 run `50461877681` passed all checks with workflow time **233s (3m53s)**,
down from the post-#1098 five-run median of 371s (single verification run; collect
a new five-run median after merge). Lane times: `relix` 3m30s, `core` 3m04s,
`synflux` 2m57s, `synquest` 2m31s, `storage-cassandra` 2m29s, `ydb` 2m24s,
`ingestion` 2m14s; aggregate gate 8s; `Replica Read Parity` 59s. Relix remains the
longest lane, but the lanes are now clustered within roughly 2m14s-3m30s.

## Post-schema-install baseline (#1101)

Five comparable runs of `gradle-build.yml` on merged `main` commit
`2b0ffa00dc5fea263b774ae99392bb1e12affddb` (run `50462971419`, attempts 1-5, all
green):

| Attempt | Workflow total (s) | Critical lane | Critical lane (s) |
|---|---:|---|---:|
| [1](https://github.com/synanton/platform/actions/runs/50462971419/attempts/1) | 268 | relix | 246 |
| [2](https://github.com/synanton/platform/actions/runs/50462971419/attempts/2) | 213 | synquest / relix tied | 193 |
| [3](https://github.com/synanton/platform/actions/runs/50462971419/attempts/3) | 247 | relix | 226 |
| [4](https://github.com/synanton/platform/actions/runs/50462971419/attempts/4) | 240 | relix | 219 |
| [5](https://github.com/synanton/platform/actions/runs/50462971419/attempts/5) | 242 | core | 212 |
| **Median** | **242** | **distributed** | — |
| **P90 (nearest-rank)** | **268** | — | — |
| **Mean** | **242** | — | — |

Workflow median improved from **371s to 242s (-34.8%)** versus the post-#1098
baseline; P90 improved from **381s to 268s (-29.7%)**.

Lane durations (seconds, overlapping jobs):

| Lane | Median | P90 | Runs at critical path |
|---|---:|---:|---:|
| `relix` | 219 | 246 | 3 |
| `ydb` | 192 | 204 | 0 |
| `core` | 189 | 234 | 1 |
| `synquest` | 189 | 213 | 1 |
| `synflux` | 183 | 224 | 0 |
| `storage-cassandra` | 158 | 172 | 0 |
| `ingestion` | 149 | 166 | 0 |

The critical path is now distributed across `relix`, `synquest`, and `core`,
with a 22-30s gap between the longest lane and workflow completion (runner
scheduling + aggregate gate). All five runs passed every lane and every
live-service integration test; schema-inventory and full module suites from the
optimization verification remain green. Attempt 5 task totals: 900 invocations,
436 executed, 200 from build cache, 138 up-to-date, 115 no-source, 11 skipped,
0 failed.

### Scheduler verification

The `SchemaInstaller` change was reviewed against the operational failure modes
requested by #1101:

- **Cross-table dependencies:** the migration set has one non-table prerequisite,
  `CREATE KEYSPACE` (executed synchronously before table chains). Every remaining
  statement touches exactly one table; `CREATE TABLE`/`ALTER TABLE` order is
  preserved within that table's chain, and independent tables have no ordering
  dependency. No cross-table dependency defect was found.
- **DDL warnings/failures:** per-statement failures retain the prior
  `executeLogged` warn-and-continue behavior; unexpected runtime failures are
  propagated after worker join. On the five fresh CI runs, the inspected Relix
  job emitted **0** `CQL statement failed` warnings, all schema-inventory
  assertions passed, and no missing tables/columns were found.
- **Worker shutdown and hangs:** the executor is shut down in `finally`
  (`shutdownNow()`), an interrupted caller restores the interrupt flag and
  throws, and all five CI runs completed without hung schema workers or failed
  tasks.
- **Coverage:** all five runs executed the existing live Cassandra/Neo4j/YDB
  integration suites; no tests, assertions, or service dependencies were removed.

### Recommendation

No single lane dominates enough to justify another immediate speculative
optimization. The common remaining overhead is configuration-cache cold
calculation (~41s observed per lane, with cache entries stored but not reused by
Gradle in CI); that is the next candidate to investigate only with a focused
reproducible experiment. Keep the distributed ~2.5-4.5 minute baseline and all
live-service tests intact until that experiment has evidence.
