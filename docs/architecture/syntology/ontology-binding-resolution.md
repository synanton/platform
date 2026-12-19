---
title: "Syntology Ontology Binding Resolution and Project-Aware Processing Provenance"
status: "implemented-first-slice"
last_reviewed: "2026-12-19"
---

# Syntology Ontology Binding Resolution and Project-Aware Processing Provenance

**Issue:** [#896](https://github.com/synanton/platform/issues/896)
**Prerequisites:** [project-release-lifecycle.md](./project-release-lifecycle.md), [ontology-draft-publication.md](./ontology-draft-publication.md)

## Supported binding scopes (v1)

This first #896 slice intentionally supports only the scopes already used by processing runs:

| Scope | Selection | Resolution | Binding source |
|---|---|---|---|
| Explicit project release | `EXTRACTION_PROJECT_RELEASE_ID` plus `EXTRACTION_ONTOLOGY_ID` | Exact immutable `ProjectRelease` by ID, then exact ontology-module release contained in its persisted manifest; never reads a mutable project head or active-ontology alias | `EXPLICIT_PROJECT_RELEASE` |
| Legacy active default | no explicit project-release binding | Existing active-ontology release lookup for the configured ontology ID | `LEGACY_ACTIVE_DEFAULT` |

Precedence is deterministic: when an explicit project-release binding is configured, it is authoritative. If the project release, module membership, identity/digest match, or authorization check fails, resolution fails closed; it must never fall back to the active/default ontology release. The legacy active path is used only when no explicit project-release binding is configured. Workspace/dataset override scopes, persistent binding configuration APIs, and default-pointer mutation remain deferred to later #896 slices.

## Exact resolution and authorization

The internal resolution route remains:

`GET /v1/tenants/{tenantId}/project-releases/{releaseId}/ontology-modules/{ontologyId}`

It requires verified tenant/actor context, checks the release belongs to that tenant, authorizes the owner or the `synflux-extraction` processing principal, and reads the persisted immutable release manifest by release ID. The response carries `projectReleaseId`, `projectReleaseDigest`, `ontologyId`, `releaseId`, and `releaseDigest`; response values that disagree with the configured binding are rejected. Active lookup is never queried on the explicit project path.

## Processing provenance

A resolved extraction binding records all five provenance dimensions on both the source-version binding and the staged quarantine generation:

- `ontology_id` — selected ontology definition (`it-books`, `supply-chain`, etc.)
- `ontology_release_id` and `ontology_release_digest` — exact pinned ontology-module release
- `project_release_id` and `project_release_digest` — exact immutable project package, nullable for legacy ontology-only runs
- `ontology_binding_source` — `EXPLICIT_PROJECT_RELEASE` or `LEGACY_ACTIVE_DEFAULT`

Cassandra V42 adds nullable `ontology_id` and `ontology_binding_source` columns to `source_versions` and `quarantine_generations`. Existing rows remain valid with null values; there is no backfill. The generation API view exposes the new nullable fields additively. Retries use the persisted source-version binding and do not re-resolve from a changed configuration; historical provenance is never rewritten.

## Failure behavior

- Missing explicit project release returns `project_release_not_found`; an authorized release whose manifest lacks the requested module returns `ontology_module_not_found`; the resolver surfaces these as distinct fail-closed diagnostics and never queries the legacy active path.
- Missing or malformed digest evidence returns an explicit digest-evidence error; response identity/ontology/digest mismatches return a binding-mismatch error. All fail closed.
- Unauthorized or cross-tenant project-release resolution returns the same not-found response as an absent release without leaking release/module existence.
- Missing legacy active release remains an error; no implicit fallback to another ontology is introduced.
- Existing `EXTRACTION_PROJECT_RELEASE_ID` behavior and all legacy ontology-only bindings remain unchanged when unset.

## Next contract gate

Persistent binding scopes, ownership, deterministic precedence, lifecycle/audit, and management/resolution APIs are proposed in [ontology-binding-management-contract.md](./ontology-binding-management-contract.md) and remain unimplemented until that review gate is approved.

## Verification

`HttpSyntologyOntologyReleaseResolverTest` covers active default binding source, exact project-module resolution without active lookup, mismatched module rejection, and missing explicit project module fail-closed behavior. `ExtractionConsumerTest` includes an end-to-end contract test using the real HTTP resolver and real Cassandra persistence: the processing run calls only the project-module route, persists both exact release identities/digests plus ontology ID and binding source on `source_versions` and `quarantine_generations`, and exposes them through the generation view. `QuarantineStoreTest` covers V42 round-trip and legacy-null compatibility; `ExtractionDocumentControllerTest` covers additive API exposure.
