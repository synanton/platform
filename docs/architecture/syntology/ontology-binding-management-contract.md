---
title: "Syntology Persistent Ontology Binding Scope and Resolution Contract"
status: "proposed — #896 review gate"
last_reviewed: "2026-12-19"
issue: "#896"
---

# Syntology Persistent Ontology Binding Scope and Resolution Contract

**Tracking:** [#896](https://github.com/synanton/platform/issues/896)
**Prerequisites:** [ontology-binding-resolution.md](./ontology-binding-resolution.md) (merged exact-resolution foundation), [project-release-lifecycle.md](./project-release-lifecycle.md), [ontology-pipeline-project-contract.md](./ontology-pipeline-project-contract.md)
**Status:** Proposed contract for review. No management API, resolver changes, schema, or behavior is implemented or claimed by this document.

Normative words **MUST**, **MUST NOT**, **SHOULD**, and **MAY** have their usual RFC-2119 meaning.

## 1. Purpose and separation invariant

Binding configuration and processing provenance are separate records:

- **Binding configuration** is mutable through an audited lifecycle. It expresses what should be selected for a scope.
- **Processing provenance** is an immutable record of what was actually selected and resolved when a processing operation ran.

Changing, updating, or revoking a binding MUST NOT rewrite any historical processing run, source-version binding, quarantine generation, or resolution evidence. Resolution MUST pin exact immutable values; it MUST NOT retain a pointer to a mutable binding revision.

The immutable selection target remains an exact `ProjectRelease` (identified by release ID and manifest digest) and one exact ontology-module release (identified by ontology ID, release ID, and digest) contained in that package. Mutable project heads, active-ontology aliases, floating `latest` references, and draft/current-revision references MUST NOT be binding targets or resolution inputs.

## 2. Binding identity, revisions, scope and ownership

### 2.1 Aggregate model

Each persistent binding is a tenant-scoped aggregate with a stable identity and immutable revisions:

- `binding_id` — stable tenant-scoped identity; deterministic UUIDv5 over tenant, scope type, and canonical scope key (exact UUID namespace/identity contract to be fixed by implementation).
- `revision` — monotonically increasing positive integer starting at 1.
- `scope_type` and `scope_key` — immutable for the lifetime of the binding identity; an update MUST NOT move a binding to another scope.
- `state` — `ACTIVE` or `REVOKED`.
- `project_release_id` and `project_release_digest` — exact immutable `ProjectRelease` target when `state = ACTIVE`; the project release must exist and its stored manifest digest must match.
- `ontology_id`, `ontology_release_id`, and `ontology_release_digest` — exact ontology module pinned in that project release manifest; membership and exact digest match are required.
- `profile_id` / compatibility metadata — optional only when an existing compatibility/profile contract defines it; no invented profile string is required for v1 (`null` means the operation's existing default compatibility behavior, not wildcard selection).
- `owner_actor_id` and `created_by`/`changed_by` — derived from verified authentication context, never from a client-supplied tenant or actor field.
- `created_at` / `changed_at` and optional `change_reason` — audit metadata.

Every mutation creates a new immutable binding revision with the next `revision` number. Revision rows, including revoked revisions, are retained and MUST NOT be updated or hard-deleted through normal APIs. A revocation revision has `state = REVOKED` and MUST NOT be selected during resolution.

### 2.2 Scope vocabulary (v1)

| Scope type | Persistent | Scope key | Meaning |
|---|---|---|---|
| `WORKSPACE_DEFAULT` | Yes | Tenant ID (`workspace` is the authenticated tenant boundary in the current model; no separate workspace aggregate exists) | Tenant-wide default binding for processing operations that do not supply a more specific selection |
| Explicit processing selection | No (not a scope row) | Run/request or legacy process setting | Exact `project_release_id` + `ontology_id` supplied for that operation; never persisted as a mutable binding |
| Legacy active default | No (not a scope row) | Ontology ID | Existing active-ontology selection when no explicit or persistent binding is configured |

`DATASET_OVERRIDE` and `COLLECTION_OVERRIDE` are **reserved and not supported in v1**. They MUST NOT appear in the v1 API or database rows until canonical dataset/collection identities and ownership exist in the platform. No implicit scope key may be invented from free-form labels, paths, resource names, or client strings.

At most one current binding revision per `(tenant_id, scope_type, scope_key)` may exist. The storage layer MUST enforce uniqueness for the scope head and CAS on the expected revision. If corrupted data contains multiple active bindings for one scope, resolution MUST fail closed rather than choose one.

### 2.3 Ownership and authorization

- Tenant identity and actor identity MUST come from authenticated context; client-supplied tenant/owner fields are rejected.
- In v1, create/update/revoke/read/list management operations are owner-scoped: only the binding owner actor in that tenant may mutate or inspect management records. No new role string is invented; broader workspace-admin grant policy is a separate contract change.
- Runtime resolution is allowed only for an authorized processing principal (`synflux-extraction`) or the binding owner; a project release that is absent, foreign-tenant, or unauthorized is reported as not found without existence leakage.
- Cross-tenant and foreign-owner access MUST return not-found (or an equivalent zero-leak response) and MUST NOT reveal binding, project-release, module, version, or digest existence.

## 3. Deterministic precedence and ambiguity

Resolution evaluates the following ordered chain and stops at the first configured, applicable scope:

1. **Explicit processing selection** — an explicit per-run request selection (when the explicit-selection API is implemented) or the existing legacy process explicit setting `EXTRACTION_PROJECT_RELEASE_ID` plus `EXTRACTION_ONTOLOGY_ID`. The legacy setting maps to `bindingSource = EXPLICIT_PROJECT_RELEASE` for compatibility; the new explicit-run source is `EXPLICIT_RUN`.
2. **Persistent scope chain** — v1: `WORKSPACE_DEFAULT` for the authenticated tenant. Future scopes, if added by a reviewed contract change, insert in this order: `COLLECTION_OVERRIDE` then `DATASET_OVERRIDE` then `WORKSPACE_DEFAULT` (more-specific first). They are not configurable in v1.
3. **Legacy active/default ontology resolution** — only when no explicit processing selection is supplied and no active persistent binding exists in any applicable scope for the tenant/ontology. The resolved provenance source is `LEGACY_ACTIVE_DEFAULT`.

Precedence rules:

- A configured higher-precedence binding MUST NOT silently fall through to a lower scope, legacy active resolution, or another ontology when it is missing, unauthorized, ambiguous, stale, or digest-mismatched. Resolution fails closed.
- An explicit selection is authoritative even when a `WORKSPACE_DEFAULT` binding also exists. An invalid explicit selection MUST fail closed; it MUST NOT fall back to the workspace binding or active default.
- If a persistence binding exists and is `ACTIVE`, a failed target resolution MUST fail closed; it MUST NOT fall back to legacy active resolution.
- A `REVOKED` binding revision does not participate in resolution. If no other active binding exists in the applicable scopes, resolution continues to the next configured scope/lower fallback according to the chain; revocation is removal of configuration, not an implicit activation pointer change. Explicit selections remain authoritative even if a workspace binding is revoked.
- If multiple active bindings exist for the same scope, or scope/key ambiguity would require guessing, resolution MUST fail with a stable ambiguity error before consulting a lower scope or active default.
- An ontology-pipeline project release may contain multiple ontology modules. The binding MUST identify the exact `ontology_id`; missing/ambiguous module selection and module-not-contained cases fail closed.
- No precedence rule may consult a mutable project head, draft revision, active-project pointer, or floating version label.

### 3.1 Resolution outcome provenance

Every successful processing resolution records immutable provenance containing:

- `binding_source` — one of `EXPLICIT_RUN`, `EXPLICIT_PROJECT_RELEASE` (legacy compatibility), `WORKSPACE_DEFAULT`, future reviewed scope value, or `LEGACY_ACTIVE_DEFAULT`.
- `binding_id` and `binding_revision` — null for explicit non-persistent selections and legacy active defaults; exact identity/revision for persistent scopes.
- `project_release_id` and `project_release_digest` — null only for legacy ontology-only resolution.
- `ontology_id`, `ontology_release_id`, and `ontology_release_digest` — exact selected semantic release.
- The binding contract/resolution version used to make the decision.

Existing V42 processing columns (`ontology_id`, `ontology_binding_source`, `ontology_release_id`, `ontology_release_digest`, `project_release_id`, `project_release_digest`) keep their meanings. Any future addition of `binding_id`, `binding_revision`, or contract version MUST be additive nullable migration fields with legacy-null semantics, no backfill, and no rewriting of historical provenance. Failed resolution MUST NOT persist a partial processing binding or generation; only a stable diagnostic/audit outcome may be recorded.

## 4. Lifecycle, concurrency, and audit

Proposed management operations (to be implemented only after this contract is approved):

| Operation | Proposed route | Semantics |
|---|---|---|
| Create binding | `POST /api/v1/ontology-bindings` | Owner creates a `WORKSPACE_DEFAULT` binding with exact `projectReleaseId`, `expectedProjectReleaseDigest`, `ontologyId`, `expectedOntologyReleaseId`, `expectedOntologyReleaseDigest`, optional reason. Server verifies exact immutable project release/module membership and digests. |
| List bindings | `GET /api/v1/ontology-bindings` | Lists only the caller's tenant/owner bindings and current revisions. |
| Inspect binding | `GET /api/v1/ontology-bindings/{bindingId}` | Returns current head and lifecycle metadata for an authorized owner; retained revision history is inspectable. |
| Update binding | `PUT /api/v1/ontology-bindings/{bindingId}` | Requires `expectedRevision`; creates next immutable `ACTIVE` revision targeting a newly validated exact project release/module. Scope is immutable. |
| Revoke binding | `POST /api/v1/ontology-bindings/{bindingId}/revoke` | Requires `expectedRevision`; creates an immutable `REVOKED` revision. History remains. |
| Resolve effective binding | `POST /api/v1/ontology-bindings/resolve` | Server-side resolution for a target operation, optionally with explicit exact selection; returns the selected scope/source, binding identity/revision (when persistent), exact project release and ontology module identity/digests, or a stable fail-closed error. No client tenant field. |

All CRUD/mutation responses use canonical structured API errors. Stable error codes SHOULD include at least `BINDING_SCOPE_INVALID`, `BINDING_SCOPE_UNSUPPORTED`, `BINDING_PROJECT_RELEASE_NOT_FOUND`, `BINDING_ONTOLOGY_MODULE_NOT_FOUND`, `BINDING_DIGEST_MISMATCH`, `BINDING_AMBIGUOUS`, `BINDING_NOT_ACTIVE`, and `BINDING_CONFLICT` (names finalized with implementation contract).

Audit history is append-only and tenant-scoped: each successful create/update/revoke records actor, tenant, operation, binding ID, revision, prior/next state, exact target identity/digests, and optional reason; failed authorization or validation MUST NOT mutate binding state. Concurrency uses optimistic CAS on `expectedRevision`; stale writes return a stable conflict and never overwrite history. No API operation in this contract activates a project release, changes an active-ontology pointer, or mutates an existing processing run.

## 5. Legacy compatibility and migration

- Existing `EXTRACTION_PROJECT_RELEASE_ID`/`EXTRACTION_ONTOLOGY_ID` behavior remains supported as explicit compatibility selection with `EXPLICIT_PROJECT_RELEASE` provenance; it outranks persistent defaults in this contract so existing deployments do not change behavior merely because a binding row is introduced.
- Existing legacy ontology-only bindings remain valid when no explicit or persistent binding applies; their generations keep null project-release fields and `LEGACY_ACTIVE_DEFAULT` or historical null provenance as already persisted.
- No automatic backfill of V42/V43 columns, no automatic creation of a workspace binding from environment configuration, and no rewrite of historical generations or resolution decisions.
- New binding tables and nullable provenance columns are additive; prior active/default ontology releases, Supply Chain/IT Books defaults, project release identities/digests, and frozen #832/frozen evaluation artifacts are unchanged.
- Deprecation of the legacy environment explicit setting requires a separate reviewed migration plan; this contract does not remove it.

## 6. Review gate and implementation sequence

This contract deliberately precedes implementation so persistence and API shapes do not cement an incomplete precedence model. After review approval, implementation is split into:

1. Persistent binding aggregate/revisions/scope ownership and additive migration.
2. Deterministic resolver precedence/ambiguity/legacy compatibility and resolution API.
3. Authorized CRUD/revoke/audit routes, contract tests, and end-to-end provenance/immutability tests.

`#1079` compatibility/migration assessment remains behind this contract and its implementation because its fixtures depend on the final binding contract.

### Review questions to resolve before implementation

1. Confirm `WORKSPACE_DEFAULT` maps to the authenticated tenant boundary for v1, and that `DATASET_OVERRIDE`/`COLLECTION_OVERRIDE` stay explicitly unsupported until canonical identities exist.
2. Confirm that legacy `EXTRACTION_PROJECT_RELEASE_ID` explicit selection outranks persistent `WORKSPACE_DEFAULT` in v1 to preserve deployed behavior; confirm the intended migration path when operators move to persistent bindings.
3. Confirm revocation semantics: a revoked revision stops participating and the next lower configured scope/legacy active fallback applies, rather than acting as a hard deny policy.
4. Confirm whether a separate compatibility/profile identifier is required in v1 or remains an optional extension until a profile contract exists.
5. Confirm the proposed management and resolution route shapes/error-code budget against existing Syntology API conventions before implementation.
