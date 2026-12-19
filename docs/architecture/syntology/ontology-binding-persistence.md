---
title: "Syntology Ontology Binding Persistence and Transactional Audit"
status: "implemented"
last_reviewed: "2026-12-19"
issue: "#896"
---

# Syntology Ontology Binding Persistence and Transactional Audit

**Issue:** [#896](https://github.com/synanton/platform/issues/896)
**Contract:** [ontology-binding-management-contract.md](./ontology-binding-management-contract.md) (frozen v1)
**Scope:** first implementation increment only — persistent binding model, immutable revisions, head CAS, revoke/reactivate lifecycle, ownership/authorization, exact target validation, and transactional audit.

## Boundaries

This slice does not add the deterministic resolver, resolution API, management REST routes/OpenAPI, or Synflux runtime use. It does not activate a project release, change active/default ontology selection, modify historical processing provenance, or touch #832/frozen evaluation baselines. No existing ontology release or project release identity/digest is changed.

## Persistence (V12)

Three additive tables exist in production, PostgreSQL integration, and H2 test migration paths:

- `syntology.ontology_bindings` — tenant-scoped head (`binding_id`, single `WORKSPACE_DEFAULT` scope, owner actor, current revision, state, timestamps). Unique `(tenant_id, scope_type, scope_key)` enforces one head per scope.
- `syntology.ontology_binding_revisions` — immutable revisions (`revision`, state, exact `project_release_id`/digest, `ontology_id`/release ID/digest, optional `profile_id`, owner, changed-by, reason, timestamp). Revocation revisions retain their prior target identity/digests; revisions are never updated or deleted through normal APIs.
- `syntology.ontology_binding_audit` — append-only committed mutation history (`event_id`, binding/revision, operation, actor, previous/new revision/state, outcome `COMMITTED`, exact target IDs/digests, reason, timestamp), with foreign key to the revision and unique `(tenant_id, binding_id, revision)`.

## Domain service

`OntologyBindingService` provides internal create/update/revoke/reactivate and owner-scoped inspect/history/audit operations using verified tenant/actor context:

- v1 `WORKSPACE_DEFAULT` scope keyed to the authenticated tenant; owner-only management and zero-leak not-found responses for foreign owners/tenants.
- Target validation calls `ProjectReleaseService.resolveModule` for the exact immutable `ProjectRelease` and contained `ontology_id`, then requires exact match of expected project-release digest, ontology-release ID, and ontology-release digest; failures map to stable `BINDING_TARGET_INVALID`, `BINDING_PROJECT_RELEASE_NOT_FOUND`, `BINDING_ONTOLOGY_MODULE_NOT_FOUND`, and `BINDING_DIGEST_MISMATCH` codes.
- Head mutations lock/update via expected revision and write a new immutable revision, CAS head update, and matching audit event in one transaction. Failed CAS/revision/audit persistence rolls back the head/revision/audit together.
- Revoke retains old target and creates a new `REVOKED` revision; update/revoke/reactivate are explicit state transitions and all historical revisions remain inspectable.

## Verification

`OntologyBindingLifecycleIntegrationTest` covers:
- create → update → revoke → reactivate with same stable binding identity, exact target changes, retained revoked target, immutable revision history, and ordered CREATED/UPDATE/REVOKE/REACTIVATE audit evidence;
- concurrent update-vs-revoke and repeated reactivation races against one expected revision: exactly one winner, loser `BINDING_CONFLICT`, no extra revision/audit;
- owner/foreign-actor/cross-tenant isolation and target/digest/profile validation errors;
- injected audit persistence failures during create and update: transaction rollback leaves zero rows on create and preserves the prior head/revision/audit on update.

Full `./gradlew :java:syntology:test -PskipUi --no-configuration-cache` passes on H2 and PostgreSQL integration suites.

## Deferred

Next #896 increments: deterministic resolver and precedence/error matrix with redacted diagnostics; then management/resolution APIs, OpenAPI contract tests, and end-to-end Synflux provenance integration. #1079 remains behind those increments.
