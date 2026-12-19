---
title: "Syntology ProjectRelease Lifecycle and Project-Aware Run Pinning"
status: "implemented"
last_reviewed: "2026-12-18"
---

# Syntology ProjectRelease Lifecycle and Project-Aware Run Pinning

**Baseline:** `6aae47df5445f5f705de4a2f8ecab479575ab1e9` (merged #1088 / PR #1089)  
**Issue:** [#1087](https://github.com/synanton/platform/issues/1087)  
**Prerequisites:** [project-revision-eligibility.md](./project-revision-eligibility.md), [ontology-pipeline-project-contract.md](./ontology-pipeline-project-contract.md)

## ProjectRelease lifecycle

V8 adds `syntology.project_releases` with foreign keys to the exact immutable project revision and successful validation run. Tenant/release identity is unique, and `(tenant_id, project_id, project_revision)` has a unique constraint so one revision cannot acquire conflicting releases. The row stores the complete canonical manifest, digest, validation-run identity, creator, and creation timestamp.

Creation locks the project row in the existing JDBC transaction and requires:

1. Authenticated, authorized project ownership.
2. Exact revision and caller-supplied `expectedManifestDigest`.
3. The revision still being the current draft snapshot when first published.
4. Stored manifest content matching its canonical digest.
5. Successful deterministic eligibility for that exact revision/digest/input fingerprint.

An existing release for the exact revision is returned unchanged on replay, including concurrent requests. Deterministic release IDs use RFC 4122 UUIDv5 over the binary namespace and tenant/project/revision/manifest digest. Failed eligibility writes no release. No activation, default, latest, or mutable status field exists.

Management routes use the existing owner-authorized management boundary. Creating, inspecting, or listing a release never deprecates or rebinds an ontology release or workflow default.

## Project-aware binding and provenance

The internal exact resolution route is:

`GET /v1/tenants/{tenantId}/project-releases/{releaseId}/ontology-modules/{ontologyId}`

It uses verified tenant context, verifies containment in the persisted release manifest, and returns exact project-release and ontology-module IDs/digests. It never consults active-ontology selection.

Synflux adds optional `EXTRACTION_PROJECT_RELEASE_ID`. When set, its resolver uses that exact module route and fails closed if the module cannot be resolved or the response identity disagrees; when unset, existing active-ontology resolution remains unchanged. Persisted source-version binding wins on retries, including project-aware bindings. Binding-source and ontology-ID provenance details are documented in [ontology-binding-resolution.md](./ontology-binding-resolution.md).

Cassandra V41 adds nullable `project_release_id` and `project_release_digest` columns to `source_versions`, with matching nullable provenance on `quarantine_generations`. Legacy ontology-only rows remain null and readable; there is no backfill. Generation API views expose the new nullable fields additively and existing result-generation linkage is unchanged.

## Migration and compatibility

V8 is additive and does not modify existing ontology releases, bindings, active/default pointers, or generation rows. All three SQL migration locations carry the same release table.

Dropping project release tables is destructive loss of project-release history. Cassandra column removal is likewise destructive and operationally separate; retain backup/export and a reviewed forward-fix plan. Existing ontology-only generation provenance remains valid without these columns.

## Verification

Syntology covers eligibility-gated creation, idempotent replay, stale-draft rejection, module membership and tenant isolation, full API creation/inspection/listing, and real-PostgreSQL concurrent release replay. Synflux covers exact project/module resolution without active lookup, configuration binding, mismatch rejection, persisted-binding retry, generation mapping, and unchanged legacy ontology-only behavior. Ingestion-cache covers round-trip and legacy-null generation provenance.

Full verification passed 119 Syntology tests, 5 extraction-compiler tests, 29 focused Synflux tests, and 12 quarantine tests, with no Testcontainers resources left behind. Full `compileJava` passed all 65 actionable tasks. Existing compiler and ontology release suites remain required regressions.
