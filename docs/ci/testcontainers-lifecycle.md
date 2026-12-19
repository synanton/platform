# Synflux and Relix Testcontainers Lifecycle

**Follow-up to:** [performance.md](./performance.md) (PR #1097, CI median 982s -> 540s)
**Scope:** Test-infrastructure lifecycle only; integration assertions and live-service coverage are unchanged.

## Container-start baseline

| Module | Shared fixture baseline | Additional per-class starts | Total baseline starts | Image pulls |
|---|---|---|---:|---|
| Synflux | 1 Cassandra (`cassandra:4.1`) via `SynfluxCassandraTestSupport` | `TenantFilterRegistrationTest` started its own Cassandra (`cassandra:4.1`) | **2 Cassandra** | 1 tag |
| Relix | 1 Cassandra (`cassandra:4.1.12`) via `RelixCassandraTestSupport` | 8 Neo4j containers (6 x `neo4j:5.26`, 2 x `neo4j:5.26.32`) | **1 Cassandra + 8 Neo4j = 9** | 2 Neo4j tags |

Total baseline across both modules: **12 container starts** (3 Cassandra + 8 Neo4j).

Local baseline evidence before the change:

- `:java:synflux:test`: **7m15s** task time (`synflux` module 7m24s in the baseline profile).
- `:java:relix:test`: **5m25s** task time.
- Synflux `TenantFilterRegistrationTest` started a dedicated `CassandraContainer` in its
  static initializer before the Spring context loaded, while the other Synflux
  integration classes shared `SynfluxCassandraTestSupport`.
- Relix started a fresh `Neo4jContainer` in each of 8 test classes (`@BeforeAll`) and
  stopped it in `@AfterAll`; the module already shared one Cassandra container.
- JUnit XML method durations are seconds (for example Synflux ~6s of method time and
  Relix ~39s of class time), while tasks take minutes. Infrastructure startup and
  readiness, not test execution, dominate local and CI time.

## Change

- Synflux `TenantFilterRegistrationTest` now obtains the shared Cassandra contact
  point from `SynfluxCassandraTestSupport.contactPoint()`; the test still boots the
  full Spring context and exercises the filter wiring against the real service.
- Relix adds `RelixNeo4jTestSupport`: one lazily-started `neo4j:5.26.32` container,
  one driver per test JVM, and a `reset()` that deletes all graph data before each
  class. Existing `RelixCassandraTestSupport` remains shared.
- All 8 Relix test classes no longer create, start, or stop their own Neo4j
  containers; they use the shared driver/cypher executor and class-level reset.
  The existing sequential-class invariant (`maxParallelForks = 1`, JUnit parallel
  execution disabled) is preserved.
- Cleanup remains JVM-shutdown-hook based, matching the existing shared Cassandra
  fixtures; `scripts/ci/check-testcontainer-fixtures.sh` prevents new per-class
  container constructors from creeping back into these modules.

## After-change result

| Module | Starts after | Reduction |
|---|---:|---:|
| Synflux | **1 Cassandra** | 2 -> 1 (50%) |
| Relix | **1 Cassandra + 1 Neo4j = 2** | 9 -> 2 (78%) |
| Both | **3** | 12 -> 3 (75%) |

Local focused runs after the change (images already present locally; single run
each, sequential class execution unchanged):

- `:java:synflux:test`: **4m39s** (from 7m15s, **-2m36s / -36%**); all Synflux tests
  passed, including `TenantFilterRegistrationTest`.
- `:java:relix:test`: **4m53s** (from 5m25s, **-32s / -10%**); all Relix tests passed.
- The larger Synflux gain is from eliminating the second Cassandra startup/readiness
  wait. Relix's local gain is smaller because its Neo4j starts are fast with warm
  images; the fresh-runner gain additionally comes from no longer pulling both
  `neo4j:5.26` and `neo4j:5.26.32` and from 7 fewer container starts.
- Test execution excluding infrastructure remains responsible for only seconds of
  method time; startup/readiness still dominates the remaining lane duration.

### CI evidence (PR #1098 run `50454557278`)

All checks passed. The `Java CI with Gradle` workflow completed in **5m31s (331s)**,
compared with the PR #1097 post-CI-run samples of 508-619s and the main baseline
median of 982s.

| Lane | PR #1097 CI range | PR #1098 CI |
|---|---:|---:|
| `synflux` | 8m12-8m36 | **4m48s** |
| `relix` | 6m34-7m29 | **5m05s** |
| `synquest` | 5m12-5m47 | 5m08s |
| `storage-cassandra` | 4m30-4m55 | 5m02s |
| `ingestion` | 4m18-4m48 | 4m57s |
| `core` | 3m22-3m25 | 3m41s |
| `ydb` | 2m48-3m20 | 2m44s |
| `Build All Modules` gate | 6-8s | 7s |

The former critical-path lanes (`synflux`, `relix`) are no longer the sole
bottleneck; the remaining lanes are now clustered around ~5 minutes on fresh runners.

## Compatibility and cleanup

- No assertions were removed or weakened; live Cassandra/Neo4j integration tests
  continue to run and were executed in full for both modules.
- Class isolation is preserved by clearing Neo4j data before each class and
  truncating the shared Cassandra keyspace before migrated classes. All classes
  using the shared fixtures carry the same JUnit `@ResourceLock("shared-test-databases")`,
  so tests serialize on the shared containers even if JUnit parallel execution is
  enabled externally; test data is reset before each class, making class order
  independent. `maxParallelForks = 1` remains the existing task configuration.
- Shared containers are stopped by JVM shutdown hooks; startup failures close a
  partially-created session/driver and stop the container while preserving the
  original Testcontainers diagnostic. Failed startup still surfaces container logs.
- `scripts/ci/check-testcontainer-fixtures.sh` is verified to reject any new
  `new CassandraContainer`/`new Neo4jContainer` in Synflux or Relix outside the
  approved shared support classes.
