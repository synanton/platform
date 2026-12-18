---
title: "Syntology Project Revision and Release Eligibility"
status: "implemented-prerequisite"
last_reviewed: "2026-12-18"
---

# Syntology Project Revision and Release Eligibility

**Baseline:** `299b2512d2f8ae5f5ef416145383e6cc95b6471c`

**Issue:** [#1088](https://github.com/synanton/platform/issues/1088)

**API source of truth:** [openapi-syntology.yaml](../../api/rest/openapi-syntology.yaml) (hand-maintained, not generated)

## Scope and non-goals

This slice establishes tenant-owned projects, immutable content-addressed artifact revisions, optimistic immutable project revisions, and revision-and-digest-bound validation evidence. It does not create ProjectReleases, change active/default bindings, or add project-aware processing-run provenance. #1087 remains a separate implementation task.

## Authoritative state

V7 adds `projects`, `project_artifacts`, `project_revisions`, and `project_validation_runs` under the existing `syntology` schema. `ProjectRepository` is the domain port and `JdbcProjectRepository` its existing-JDBC implementation.

- `projects` records tenant, project identity, owner actor, and current revision head.
- `project_artifacts` stores immutable exact bytes and their descriptor. The server computes `sha256:` over those bytes; conflicting writes to an existing revision fail.
- `project_revisions` stores the complete canonical manifest, including `manifest_digest`. The digest-input form that omits `manifest_digest` is never persisted as the snapshot.
- `project_validation_runs` binds an immutable outcome to tenant, project, revision, manifest digest, validator/profile/ruleset versions, input fingerprint, and result digest.

No existing ontology table, release identity, active/default pointer, or published release is changed.

## Revision and concurrency contract

Project mutation requires an authenticated subject and project ownership. Revision creation locks the project row, requires the expected current head, validates the exact manifest and every referenced artifact, then advances the head and inserts the immutable revision in one transaction. Stale expectations or concurrent mutation produce `409 RESOURCE_CONFLICT`; validation failure leaves no revision or head movement.

Every required manifest field and reference is validated with the existing `ProjectManifestValidator`. Artifact descriptors and digest values must also match immutable stored bytes. A manifest project ID/revision must match the requested next revision.

## Validation evidence and freshness

Validation is executed server-side, not accepted as a client-supplied success flag. The input fingerprint is SHA-256 over canonical JSON containing:

- sorted `artifact_id@revision` and content-digest inputs;
- sorted typed dependency edges;
- dependency contract version;
- ruleset version.

Eligibility recomputes the exact snapshot's validation result, result digest, and current input fingerprint. It requires a successful immutable run with the same project/revision/digest, validator/profile/ruleset versions, and result digest. Missing evidence returns `validation_required`, an exact failed run returns `validation_failed`, and a different input fingerprint returns `validation_stale`. A successful run on a previous revision is never inherited as eligibility for a new revision.

Validation-run identity and uniqueness include the result digest. Exact replay returns the stored immutable run, including under PostgreSQL concurrency via conflict-safe insertion. A failed outcome remains immutable history; restoring the required input and successfully validating again creates a new successful run without overwriting the failure. Eligibility is a deterministic evaluation of current inputs and matching successful evidence, never a mutable project-level success flag.

Historical manifest `validation_refs` may point to earlier immutable runs, but they must match the stored project, validator/profile versions, and result digest. Such references do not replace the required run for the current revision.

## API and authorization

`ProjectController` exposes project, artifact, revision, validation, and eligibility operations under `/api/v1`. `ProjectAuthorizationService` requires a verified subject for every operation and enforces project ownership in the domain service boundary. Cross-tenant resources and resources owned by another actor return the same `404 RESOURCE_NOT_FOUND`, preventing existence leakage during lookup or idempotent replay.

The controller uses camelCase envelopes while preserving the nested manifest's snake_case v1 contract. New domain errors use RFC 9457 problem responses. The existing tenant filter's unauthenticated response retains `{status,code,detail}` and additively includes `retryable` and `request_id`.

The OpenAPI document is the reviewed, hand-maintained contract source. There is no generated Syntology client or schema pipeline and none is claimed.

## Migration and rollback

V7 is additive: it creates only new `syntology` tables and indexes, with no updates or backfills to existing ontology rows, active pointers, releases, or generation tables. Flyway applies the migration forward. Production uses `db/syntology-migration`; the PostgreSQL integration test uses that location because the generic `db/migration` classpath also contains the eventing-outbox V1 migration.

There is no automatic downgrade migration. Rolling back by dropping the new project tables is **destructive** and permanently loses authoritative project artifacts, revisions, validation evidence, and eligibility history unless explicitly exported first. Existing ontology releases and active/default selection remain unaffected by either migration or dropping these project-only tables. Use backup/export and a reviewed forward-fix plan rather than treating rollback as a routine reversible operation.

## Evidence

`ProjectLifecycleIntegrationTest` exercises the real Spring/JDBC/API path with signed tenant tokens. `ProjectPostgresLifecycleIntegrationTest` verifies the production schema, row locking, uniqueness, CAS, identical validation replay, and concurrent distinct-snapshot evidence against PostgreSQL.

Focused verification passed 21 tests: 15 H2 lifecycle/API tests, three real-PostgreSQL tests, two deterministic identity tests, and one OpenAPI contract assertion. Full `:java:syntology:test` passed 113 tests, `:java:shared:common:test` passed 82 tests, extraction-compiler release/compiler regressions passed 5 tests, Synflux release/generation regressions passed 25 tests, and quarantine persistence passed 11 tests. `./gradlew compileJava` passed all 65 actionable tasks, and no labeled Testcontainers resources remained after the PostgreSQL run. OpenAPI lint is enforced by the updated CI workflow.
