---
title: "Syntology Ontology Binding Resolution and Project-Aware Processing Provenance"
status: "implemented-runtime-integration"
last_reviewed: "2026-12-21"
---

# Syntology Ontology Binding Resolution and Project-Aware Processing Provenance

**Issue:** [#896](https://github.com/synanton/platform/issues/896)
**Prerequisites:** [project-release-lifecycle.md](./project-release-lifecycle.md), [ontology-draft-publication.md](./ontology-draft-publication.md)

## Supported binding scopes (v1)

This first #896 slice intentionally supports only the scopes already used by processing runs:

| Scope | Selection | Resolution | Binding source |
|---|---|---|---|
| Explicit project release | `EXTRACTION_PROJECT_RELEASE_ID` plus `EXTRACTION_ONTOLOGY_ID` | Exact immutable `ProjectRelease` by ID, then exact ontology-module release contained in its persisted manifest; never reads a mutable project head or active-ontology alias | `EXPLICIT_PROJECT_RELEASE` |
| Persistent workspace default | Active `WORKSPACE_DEFAULT` binding revision for the authenticated tenant | Exact immutable `ProjectRelease` and contained ontology module referenced by the current immutable binding revision; returns stable binding ID/revision and scope | `WORKSPACE_DEFAULT` |
| Legacy active default | no explicit selection and no persistent workspace binding row | Existing active-ontology release lookup for the configured ontology ID | `LEGACY_ACTIVE_DEFAULT` |

Precedence is deterministic: explicit selection is authoritative, then the persistent `WORKSPACE_DEFAULT` binding, then legacy active default only when every higher slot is genuinely absent. A configured but invalid, revoked, ambiguous, digest-mismatched, unauthorized or unavailable higher-precedence selection fails closed and never falls back to a lower slot. Dataset/collection override scopes, management CRUD routes, and default-pointer mutation remain deferred; runtime resolution for processing runs is implemented.

## Exact resolution and authorization

Runtime processing resolution uses the internal deterministic endpoint:

`POST /api/v1/ontology-bindings/resolve`

The request carries only optional explicit selections and the configured legacy default ontology ID; tenant and actor come from verified authentication context. It requires the owner or the `synflux-extraction` processing principal, reads persisted bindings and immutable release manifests, and returns the binding source, scope/binding identity/revision (when persistent), exact project-release and ontology-release identities/digests, contract version, and redacted candidate diagnostics. Errors use stable `BINDING_*` codes and the frozen HTTP status mapping. The earlier exact module route `GET /v1/tenants/{tenantId}/project-releases/{releaseId}/ontology-modules/{ontologyId}` remains available as a read-only compatibility route but is no longer the precedence authority used by Synflux.

## Processing provenance

A resolved extraction binding records all five provenance dimensions on both the source-version binding and the staged quarantine generation:

- `ontology_id` — selected ontology definition (`it-books`, `supply-chain`, etc.)
- `ontology_release_id` and `ontology_release_digest` — exact pinned ontology-module release
- `project_release_id` and `project_release_digest` — exact immutable project package, nullable for legacy ontology-only runs
- `ontology_binding_source` — `EXPLICIT_RUN`, `EXPLICIT_PROJECT_RELEASE`, `WORKSPACE_DEFAULT`, or `LEGACY_ACTIVE_DEFAULT`
- `ontology_binding_id`, `ontology_binding_revision`, `ontology_binding_scope_type`, `ontology_binding_scope_key`, and `ontology_binding_contract_version` — exact persistent binding identity/revision and resolution contract for persistent selections; nullable for explicit non-persistent and legacy selections

Cassandra V42 adds nullable `ontology_id` and `ontology_binding_source` columns; V43 adds the nullable binding identity/revision/scope/contract columns to `source_versions` and `quarantine_generations`. Existing rows remain valid with null values; there is no backfill. The generation API view exposes all new fields additively. Retries use the persisted source-version binding and do not re-resolve from a changed workspace default; historical provenance is never rewritten.

## Failure behavior

- Missing explicit project release returns `project_release_not_found`; an authorized release whose manifest lacks the requested module returns `ontology_module_not_found`; the resolver surfaces these as distinct fail-closed diagnostics and never queries the legacy active path.
- Missing or malformed digest evidence returns an explicit digest-evidence error; response identity/ontology/digest mismatches return a binding-mismatch error. All fail closed.
- Unauthorized or cross-tenant project-release resolution returns the same not-found response as an absent release without leaking release/module existence.
- Missing legacy active release remains an error; no implicit fallback to another ontology is introduced.
- Existing `EXTRACTION_PROJECT_RELEASE_ID` behavior and all legacy ontology-only bindings remain unchanged when unset.

## Next contract gate

Management CRUD routes/OpenAPI contract tests and dataset/collection scopes remain deferred under [ontology-binding-management-contract.md](./ontology-binding-management-contract.md). The runtime resolution endpoint and Synflux consumption/provenance path are implemented; no activation/default-pointer mutation is introduced.

## Verification

`OntologyBindingResolutionControllerIntegrationTest` covers the real resolver behind the HTTP endpoint: workspace resolution, explicit agreement/ambiguity, revoked fail-closed, digest/missing-target diagnostics, cross-tenant redaction, legacy-active fallback only when absent, and no resolution side effects. `HttpSyntologyOntologyReleaseResolverTest` covers the Synflux client contract, digest normalization, stable error codes, redaction, and malformed-response rejection. `ExtractionConsumerTest` covers workspace and explicit provenance persistence, retry preservation, resolver-unavailable fail-closed behavior, and legacy compatibility. `SyntologyBindingSynfluxIntegrationTest` starts the real Syntology resolver context and drives the real Synflux `ExtractionConsumer` with Cassandra: it proves the same immutable binding identity/revision reaches generation and source-version provenance, survives retry after the workspace default changes, fails closed when revoked, and rejects a foreign-tenant explicit selection without identity leakage. `QuarantineStoreTest` and `SchemaInventoryTest` cover V43 round-trip, legacy-null compatibility, and migration inventory; `ExtractionDocumentControllerTest` covers additive API exposure.
