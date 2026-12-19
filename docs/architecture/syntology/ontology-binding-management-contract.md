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
- `state` — `ACTIVE` or `REVOKED`. A `REVOKED` current revision is a configured blocking state, not an absent binding.
- `project_release_id` and `project_release_digest` — exact immutable `ProjectRelease` target when `state = ACTIVE`; the project release must exist and its stored manifest digest must match.
- `ontology_id`, `ontology_release_id`, and `ontology_release_digest` — exact ontology module pinned in that project release manifest; membership and exact digest match are required.
- `profile_id` / compatibility metadata — optional only when an existing compatibility/profile contract defines it; no invented profile string is required for v1 (`null` means the operation's existing default compatibility behavior, not wildcard selection).
- `owner_actor_id` and `created_by`/`changed_by` — derived from verified authentication context, never from a client-supplied tenant or actor field.
- `created_at` / `changed_at` and optional `change_reason` — audit metadata.

Every mutation creates a new immutable binding revision with the next `revision` number. Revision rows, including revoked revisions, are retained and MUST NOT be updated or hard-deleted through normal APIs. A revocation revision has `state = REVOKED` and MUST NOT resolve a target; its presence as the current head MUST produce a `BINDING_REVOKED` fail-closed outcome instead of behaving like an absent binding. Reactivating a revoked binding requires an explicit authorized update/create with the expected current revision (creating a new `ACTIVE` revision); it is never implicit. All prior revisions remain inspectable and historical processing provenance remains unchanged.

### 2.2 Scope vocabulary (v1)

| Scope type | Persistent | Scope key | Meaning |
|---|---|---|---|
| `WORKSPACE_DEFAULT` | Yes | Tenant ID (`workspace` is the authenticated tenant boundary in the current model; no separate workspace aggregate exists) | Tenant-wide default binding for processing operations in that tenant that do not supply a more specific selection. There is at most one per tenant; it is not per-project or per-owner. The creating owner actor manages it; all authorized runtime resolution in the tenant uses it via the tenant-scoped resolution service. |
| Explicit processing selection | No (not a scope row) | Run/request or legacy process setting | Exact `project_release_id` + `ontology_id` supplied for that operation; never persisted as a mutable binding |
| Legacy active default | No (not a scope row) | Ontology ID | Existing active-ontology selection when no explicit or persistent binding is configured |

`DATASET_OVERRIDE` and `COLLECTION_OVERRIDE` are **reserved and not supported in v1**. They MUST NOT appear in the v1 API or database rows until canonical dataset/collection identities and ownership exist in the platform. No implicit scope key may be invented from free-form labels, paths, resource names, or client strings.

At most one current binding revision per `(tenant_id, scope_type, scope_key)` may exist. The storage layer MUST enforce uniqueness for the scope head and CAS on the expected revision. If corrupted data contains multiple active bindings for one scope, resolution MUST fail closed rather than choose one.

### 2.3 Ownership and authorization

- Tenant identity and actor identity MUST come from authenticated context; client-supplied tenant/owner fields are rejected.
- In v1, create/update/revoke/read/list management operations are owner-scoped: only the binding owner actor in that tenant may mutate or inspect management records. No new role string is invented; broader workspace-admin grant policy is a separate contract change. A `WORKSPACE_DEFAULT` binding is still tenant-wide in effect, not duplicated per project or per owner.
- Runtime resolution is allowed only for an authorized processing principal (`synflux-extraction`) or the binding owner; resolution still verifies the target project release/module belongs to the authenticated tenant and is authorized for the processing principal or owner. A project release that is absent, foreign-tenant, or unauthorized is reported as not found without existence leakage.
- Cross-tenant and foreign-owner access MUST return not-found (or an equivalent zero-leak response) and MUST NOT reveal binding, project-release, module, version, or digest existence.

## 3. Deterministic precedence and ambiguity

Resolution evaluates the following ordered chain and stops at the first configured, applicable scope:

1. **Explicit processing selection** — an explicit per-run request selection (when the explicit-selection API is implemented) or the existing legacy process explicit setting `EXTRACTION_PROJECT_RELEASE_ID` plus `EXTRACTION_ONTOLOGY_ID`. The legacy setting maps to `bindingSource = EXPLICIT_PROJECT_RELEASE` for compatibility; the new explicit-run source is `EXPLICIT_RUN`.
2. **Persistent scope chain** — v1: `WORKSPACE_DEFAULT` for the authenticated tenant. Future scopes, if added by a reviewed contract change, insert in this order: `COLLECTION_OVERRIDE` then `DATASET_OVERRIDE` then `WORKSPACE_DEFAULT` (more-specific first). They are not configurable in v1.
3. **Legacy active/default ontology resolution** — only when no explicit processing selection is supplied and no active persistent binding exists in any applicable scope for the tenant/ontology. The resolved provenance source is `LEGACY_ACTIVE_DEFAULT`.

Precedence and fail-closed state rules:

| State at applicable scope | Resolution action |
|---|---|
| Explicit selection supplied and valid | Use exact selection; source `EXPLICIT_RUN` or `EXPLICIT_PROJECT_RELEASE` |
| Explicit selection supplied but missing/invalid/ambiguous/digest-mismatched | Fail closed; MUST NOT consult persistent scopes or legacy active |
| No explicit selection; persistent scope head `ACTIVE` and target valid | Use exact binding revision; source is scope type |
| No explicit selection; persistent scope head `ACTIVE` but target missing/unauthorized/ambiguous/stale/digest-mismatched | Fail closed; MUST NOT continue to lower scopes or legacy active |
| No explicit selection; persistent scope head `REVOKED` | Fail closed with `BINDING_REVOKED`; MUST NOT continue to lower scopes or legacy active |
| No explicit selection; scope has no binding row (truly unconfigured/absent) | Continue to next lower applicable scope; if all scopes are absent, legacy active default is allowed |
| Multiple active/head bindings for one scope or scope/key ambiguity | Fail closed with `BINDING_AMBIGUOUS`; MUST NOT choose arbitrarily or continue lower |
| Legacy active default used | Use active release lookup only when no explicit selection was supplied and every applicable persistent scope is absent; source `LEGACY_ACTIVE_DEFAULT` |

Precedence rules:

- A configured higher-precedence explicit selection or persistent binding MUST NOT silently fall through to a lower scope, legacy active resolution, or another ontology when it is missing, unauthorized, ambiguous, stale, revoked, or digest-mismatched. Resolution fails closed.
- An explicit selection is authoritative even when a `WORKSPACE_DEFAULT` binding also exists. An invalid explicit selection MUST fail closed; it MUST NOT fall back to the workspace binding or active default.
- A current `REVOKED` binding revision is a configured blocking state, NOT equivalent to an absent binding. It returns `BINDING_REVOKED` and MUST NOT silently enable legacy active resolution. Only a truly absent binding at every applicable scope reaches legacy active resolution.
- If multiple active/head bindings exist for the same scope, or scope/key ambiguity would require guessing, resolution MUST fail with a stable ambiguity error before consulting a lower scope or active default.
- An ontology-pipeline project release may contain multiple ontology modules. The binding MUST identify the exact `ontology_id`; missing/ambiguous module selection and module-not-contained cases fail closed.
- No precedence rule may consult a mutable project head, draft revision, active-project pointer, or floating version label.

### 3.1 Explainable resolution response

The resolution API/domain result MUST be explainable for both success and failure without leaking cross-tenant data. It includes:

- selected binding source, scope type/key, `binding_id`, and `binding_revision` (null for explicit non-persistent/legacy active outcomes);
- exact selected `project_release_id`, `project_release_digest`, `ontology_id`, `ontology_release_id`, and `ontology_release_digest`;
- binding/resolution contract version used;
- an ordered candidate/decision trace for applicable scopes and explicit input, identifying each candidate state (`SELECTED`, `NOT_CONFIGURED`, `REJECTED`), binding identity/revision when authorized, and stable diagnostic code/reason for a rejection (for example revoked, missing release/module, digest mismatch, ambiguous).

A trace entry MUST NOT include foreign-tenant binding/release identities, versions, or digests; unauthorized/absent candidates are represented without existence leakage. No lower candidate is evaluated after a fail-closed rejection except to report that it was not consulted because resolution stopped. The same decision reason MUST be stable in logs, API errors, and audit/diagnostic records.

### 3.2 Resolution outcome provenance

Every successful processing resolution records immutable provenance containing:

- `binding_source` — one of `EXPLICIT_RUN`, `EXPLICIT_PROJECT_RELEASE` (legacy compatibility), `WORKSPACE_DEFAULT`, future reviewed scope value, or `LEGACY_ACTIVE_DEFAULT`.
- `binding_id`, `binding_revision`, `binding_scope_type`, and `binding_scope_key` — null for explicit non-persistent selections and legacy active defaults; exact identity/revision/scope for persistent scopes.
- `project_release_id` and `project_release_digest` — null only for legacy ontology-only resolution.
- `ontology_id`, `ontology_release_id`, and `ontology_release_digest` — exact selected semantic release.
- The binding contract/resolution version used to make the decision.

Existing V42 processing columns (`ontology_id`, `ontology_binding_source`, `ontology_release_id`, `ontology_release_digest`, `project_release_id`, `project_release_digest`) keep their meanings. Any future addition of scope/binding revision or contract version columns MUST be additive nullable migration fields with legacy-null semantics, no backfill, and no rewriting of historical provenance. Failed resolution MUST NOT persist a partial processing binding or generation; only a stable diagnostic/audit outcome may be recorded. Revoking or updating a binding MUST NOT rewrite any recorded provenance or invalidate already completed runs.

## 4. Lifecycle, concurrency, and audit

Proposed management operations (to be implemented only after this contract is approved):

| Operation | Proposed route | Semantics |
|---|---|---|
| Create binding | `POST /api/v1/ontology-bindings` | Owner creates a `WORKSPACE_DEFAULT` binding with exact `projectReleaseId`, `expectedProjectReleaseDigest`, `ontologyId`, `expectedOntologyReleaseId`, `expectedOntologyReleaseDigest`, optional reason. Server verifies exact immutable project release/module membership and digests. |
| List bindings | `GET /api/v1/ontology-bindings` | Lists only the caller's tenant/owner bindings and current revisions. |
| Inspect binding | `GET /api/v1/ontology-bindings/{bindingId}` | Returns current head and lifecycle metadata for an authorized owner. |
| Inspect revisions | `GET /api/v1/ontology-bindings/{bindingId}/revisions` and `.../revisions/{revision}` | Lists/retrieves immutable historical revisions, including revoked ones, for an authorized owner. |
| Update binding | `PUT /api/v1/ontology-bindings/{bindingId}` | Requires `expectedRevision`; creates next immutable `ACTIVE` revision targeting a newly validated exact project release/module. Scope is immutable. |
| Revoke binding | `POST /api/v1/ontology-bindings/{bindingId}/revoke` | Requires `expectedRevision`; creates an immutable `REVOKED` revision. History remains. |
| Resolve effective binding | `POST /api/v1/ontology-bindings/resolve` | Server-side resolution for a target operation, optionally with explicit exact selection; returns the selected scope/source, binding identity/revision (when persistent), exact project release and ontology module identity/digests, decision trace/rejection diagnostics, or a stable fail-closed error. No client tenant field. |

All CRUD/mutation responses use canonical structured API errors. Stable error codes SHOULD include at least `BINDING_SCOPE_INVALID`, `BINDING_SCOPE_UNSUPPORTED`, `BINDING_PROJECT_RELEASE_NOT_FOUND`, `BINDING_ONTOLOGY_MODULE_NOT_FOUND`, `BINDING_DIGEST_MISMATCH`, `BINDING_AMBIGUOUS`, `BINDING_REVOKED`, `BINDING_NOT_ACTIVE`, and `BINDING_CONFLICT` (names finalized with implementation contract).

Audit history is append-only and tenant-scoped: each successful create/update/revoke records actor, tenant, operation, binding ID, revision, prior/next state, exact target identity/digests, and optional reason; failed authorization or validation MUST NOT mutate binding state. Binding revision insertion/head CAS and the corresponding audit event MUST commit in one database transaction; a failed CAS or audit write MUST roll back both so no committed revision lacks its audit event and no audit event claims an uncommitted revision. Concurrent updates use optimistic CAS on `expectedRevision`; stale writes return a stable conflict without lost updates or history overwrite. No API operation in this contract activates a project release, changes an active-ontology pointer, or mutates an existing processing run.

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

Settled from review feedback:

- Revocation is **not** equivalent to absence: a current `REVOKED` binding blocks resolution (`BINDING_REVOKED`) and never falls through to lower scopes or legacy active. Reactivation is an explicit CAS revision change. Historical provenance remains immutable.
- Resolution must be explainable: include source/scope/binding revision, exact target IDs/digests, and ordered candidate rejection diagnostics without cross-tenant leakage.
- Workspace default is tenant-wide (not per project/owner); only its owner manages it. `DATASET_OVERRIDE`/`COLLECTION_OVERRIDE` remain explicitly unsupported until canonical identities exist.

Remaining confirmation for implementation contract freeze:

1. Confirm whether `WORKSPACE_DEFAULT` creator-owner-only management is sufficient for v1 or a reviewed tenant-admin grant policy must precede implementation.
2. Confirm that legacy `EXTRACTION_PROJECT_RELEASE_ID` explicit selection outranks persistent `WORKSPACE_DEFAULT` in v1 to preserve deployed behavior; confirm the intended migration path when operators move to persistent bindings.
3. Confirm whether a separate compatibility/profile identifier is required in v1 or remains an optional extension until a profile contract exists.
4. Confirm the proposed management/resolution route shapes and error-code budget against existing Syntology API conventions before implementation.
