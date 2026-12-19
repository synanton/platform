---
title: "Syntology Persistent Ontology Binding Scope and Resolution Contract"
status: "frozen — #896 v1 contract"
last_reviewed: "2026-12-19"
issue: "#896"
---

# Syntology Persistent Ontology Binding Scope and Resolution Contract

**Tracking:** [#896](https://github.com/synanton/platform/issues/896)
**Prerequisites:** [ontology-binding-resolution.md](./ontology-binding-resolution.md) (merged exact-resolution foundation), [project-release-lifecycle.md](./project-release-lifecycle.md), [ontology-pipeline-project-contract.md](./ontology-pipeline-project-contract.md)
**Status:** Frozen v1 contract for #896. Implementation follows in separate PRs; this document alone claims no management API, resolver, schema, or behavior implementation.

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

Every mutation creates a new immutable binding revision with the next `revision` number. Revision rows, including revoked revisions, are retained and MUST NOT be updated or hard-deleted through normal APIs. A revocation revision has `state = REVOKED` and MUST NOT resolve a target; its presence as the current head MUST produce a `BINDING_REVOKED` fail-closed outcome instead of behaving like an absent binding. Reactivating a revoked binding requires an explicit authorized `reactivate` operation against the expected current revision (creating a new `ACTIVE` revision); it is never implicit. All prior revisions remain inspectable, including revoked ones, and historical processing provenance remains unchanged.

CAS applies to the live binding head revision: mutation requests carry `expectedRevision`, which MUST match the current head revision at commit. Concurrent update/revoke/reactivate attempts against the same expectedRevision can have at most one winner; every loser receives a stable conflict and MUST leave the head, revision rows, and audit stream unchanged. Revocation never deletes history, and reactivation never rewrites a revoked revision; it appends a new active revision after the revoked head.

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
- **Owner lifecycle policy (v1):** `owner_actor_id` is a binding property and MUST NOT be reassigned implicitly when the owning actor leaves, is disabled, or loses a role. No other tenant actor gains read/mutation management authority by default; runtime resolution through the authorized processing principal is governed separately by the binding target and does not grant management authority. An explicit, separately authorized, audited ownership-transfer operation is deferred beyond v1; until then an inaccessible binding requires a reviewed contract/operational procedure rather than ad-hoc takeover. No actor may mutate another owner's binding.

## 3. Deterministic precedence and ambiguity

Resolution evaluates the following ordered chain and stops at the first configured, applicable scope:

1. **Explicit processing selection** — an explicit per-run request selection (when the explicit-selection API is implemented) and/or the existing legacy process explicit setting `EXTRACTION_PROJECT_RELEASE_ID` plus `EXTRACTION_ONTOLOGY_ID`. These are the same precedence tier. If both are supplied with distinct exact targets/digests, resolution MUST fail with `BINDING_AMBIGUOUS`; if both identify the exact same target/digests, `EXPLICIT_RUN` is the recorded source. Legacy-only maps to `bindingSource = EXPLICIT_PROJECT_RELEASE`; new explicit-run source is `EXPLICIT_RUN`. No tie-break uses caller order, timestamp, label, or ID ordering.
2. **Persistent scope chain** — v1: `WORKSPACE_DEFAULT` for the authenticated tenant. Future scopes, if added by a reviewed contract change, evaluate in this fixed order: `COLLECTION_OVERRIDE`, then `DATASET_OVERRIDE`, then `WORKSPACE_DEFAULT`. They are not configurable in v1.
3. **Legacy active/default ontology resolution** — only when no explicit processing selection is supplied and every applicable persistent scope has no binding row at all. The resolved provenance source is `LEGACY_ACTIVE_DEFAULT`.

Tie-breaking and determinism:

- There is no lexical, timestamp, label, owner, or arbitrary-order tie-break. A single evaluation slot can have at most one candidate (one explicit target after agreement, or one current scope head). Multiple candidates in the same slot or multiple active/head rows for one scope produce `BINDING_AMBIGUOUS` and fail closed.
- If both explicit sources identify the same target, the single distinct target proceeds; if they differ, the explicit slot is ambiguous and fails closed before persistent scope evaluation.
- An explicit target MUST identify one `ontology_id`; multiple ontology modules in a project release are never resolved by first/most-recent/label order. Missing `ontology_id` or multiple matching modules without an exact ontology ID fails closed (`BINDING_AMBIGUOUS` or `BINDING_SCOPE_INVALID` as applicable).
- Evaluation is sequential and stops at the first configured slot: `SELECTED` ends success; any configured but invalid/revoked/ambiguous/unauthorized state ends resolution with that failure and MUST NOT be represented as absent or allow a lower slot to run.

Precedence and fail-closed state rules:

| State at applicable scope | Resolution action |
|---|---|
| Explicit selection supplied and valid (unique target; both sources if supplied agree) | Use exact selection; source `EXPLICIT_RUN` or `EXPLICIT_PROJECT_RELEASE` |
| Explicit selection supplied but missing/invalid/ambiguous/digest-mismatched, or per-run and legacy explicit targets differ | Fail closed; MUST NOT consult persistent scopes or legacy active |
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

Redaction is explicit and testable: any candidate that is not authoritatively visible and authorized to the caller in its tenant MUST appear only with a redacted marker (`visibility: REDACTED`, `outcome: UNAVAILABLE`, `code: CANDIDATE_UNAVAILABLE`) and MUST NOT include binding ID, binding revision, owner actor, project release ID, project digest, ontology ID/release/digest, or a reason distinguishing absent from unauthorized/foreign. Cross-tenant project releases, bindings, and modules MUST NOT appear in candidate IDs, rejection reasons, or API error details; top-level resolution errors likewise use only generic stable code/message without foreign identities. Same-tenant authorized candidates may include their IDs/revisions/diagnostics. No lower candidate is evaluated after a fail-closed rejection except to report that it was not consulted because resolution stopped. The same decision reason MUST be stable in logs, API errors, and audit/diagnostic records.

### 3.2 Resolution outcome provenance

Every successful processing resolution records immutable provenance containing:

- `binding_source` — one of `EXPLICIT_RUN`, `EXPLICIT_PROJECT_RELEASE` (legacy compatibility), `WORKSPACE_DEFAULT`, future reviewed scope value, or `LEGACY_ACTIVE_DEFAULT`.
- `binding_id`, `binding_revision`, `binding_scope_type`, and `binding_scope_key` — null for explicit non-persistent selections and legacy active defaults; exact identity/revision/scope for persistent scopes.
- `project_release_id` and `project_release_digest` — null only for legacy ontology-only resolution.
- `ontology_id`, `ontology_release_id`, and `ontology_release_digest` — exact selected semantic release.
- The binding contract/resolution version used to make the decision.

Existing V42 processing columns (`ontology_id`, `ontology_binding_source`, `ontology_release_id`, `ontology_release_digest`, `project_release_id`, `project_release_digest`) keep their meanings. Any future addition of scope/binding revision or contract version columns MUST be additive nullable migration fields with legacy-null semantics, no backfill, and no rewriting of historical provenance. Failed resolution MUST NOT persist a partial processing binding or generation; only a stable diagnostic/audit outcome may be recorded. Revoking or updating a binding MUST NOT rewrite any recorded provenance or invalidate already completed runs.

## 4. Lifecycle, concurrency, and audit

Normative management operations (implementation follows separately):

| Operation | Proposed route | Semantics |
|---|---|---|
| Create binding | `POST /api/v1/ontology-bindings` | Owner creates a `WORKSPACE_DEFAULT` binding with exact `projectReleaseId`, `expectedProjectReleaseDigest`, `ontologyId`, `expectedOntologyReleaseId`, `expectedOntologyReleaseDigest`, optional reason. Server verifies exact immutable project release/module membership and digests. |
| List bindings | `GET /api/v1/ontology-bindings` | Lists only the caller's tenant/owner bindings and current revisions. |
| Inspect binding | `GET /api/v1/ontology-bindings/{bindingId}` | Returns current head and lifecycle metadata for an authorized owner. |
| Inspect revisions | `GET /api/v1/ontology-bindings/{bindingId}/revisions` and `.../revisions/{revision}` | Lists/retrieves immutable historical revisions, including revoked ones, for an authorized owner. |
| Update binding | `PUT /api/v1/ontology-bindings/{bindingId}` | Requires `expectedRevision`; allowed only when current head is `ACTIVE`; creates next immutable `ACTIVE` revision targeting a newly validated exact project release/module. Scope is immutable. |
| Revoke binding | `POST /api/v1/ontology-bindings/{bindingId}/revoke` | Requires `expectedRevision`; only allowed when current head is `ACTIVE`; creates an immutable `REVOKED` revision. History remains. |
| Reactivate binding | `POST /api/v1/ontology-bindings/{bindingId}/reactivate` | Requires `expectedRevision` matching a revoked head and fresh exact target identity/digests; creates the next immutable `ACTIVE` revision. Not allowed implicitly through read/revoke/update. |
| Resolve effective binding | `POST /api/v1/ontology-bindings/resolve` | Server-side resolution for a target operation, optionally with explicit exact selection; returns the selected scope/source, binding identity/revision (when persistent), exact project release and ontology module identity/digests, decision trace/rejection diagnostics (with redaction rules above), or a stable fail-closed error. No client tenant field. |

All CRUD/mutation responses use canonical structured API errors. Frozen v1 error-code set: `BINDING_SCOPE_INVALID` (400), `BINDING_SCOPE_UNSUPPORTED` (400), `BINDING_TARGET_INVALID` (400), `BINDING_PROJECT_RELEASE_NOT_FOUND` / `BINDING_ONTOLOGY_MODULE_NOT_FOUND` / `RESOURCE_NOT_FOUND` (404, redacted/zero-leak where unauthorized), `BINDING_DIGEST_MISMATCH` (409), `BINDING_AMBIGUOUS` (409), `BINDING_REVOKED` (409), `BINDING_NOT_ACTIVE` (409), and `BINDING_CONFLICT` (409). Failed resolution errors include only generic/redacted details allowed by §3.1; management errors never expose foreign-tenant resource data.

Every successful create/update/revoke/reactivate MUST append an immutable tenant-scoped audit event with: unique `event_id`; `tenant_id`; `binding_id`; `operation` (`CREATE`, `UPDATE`, `REVOKE`, `REACTIVATE`); `actor_id` derived from auth; `previous_revision` (null on create); `new_revision`; `previous_state` (null on create); `new_state`; `outcome = COMMITTED`; exact `project_release_id`/`project_release_digest` and `ontology_id`/`ontology_release_id`/`ontology_release_digest` for active revisions (or previous target retained for revoke); optional change reason; and UTC timestamp. Failed authorization/validation/CAS MUST NOT mutate binding head/history and MUST NOT append a committed-mutation audit event. Binding revision insertion, head CAS, and the corresponding audit event MUST commit in one database transaction; if CAS or audit persistence fails, both roll back, head remains at previous revision, and no success audit event exists. Concurrent updates use optimistic CAS on `expectedRevision`; stale writes return `BINDING_CONFLICT` without lost updates or history overwrite. No API operation in this contract activates a project release, changes an active-ontology pointer, or mutates an existing processing run.

**Immutability enforcement:** v1 enforces revision/audit immutability at the application boundary (revision/audit repositories expose insert/read operations only and lifecycle services never update/delete them). Privileged-database defense-in-depth (roles/triggers denying direct revision/audit mutation outside controlled maintenance) is a deployment hardening follow-up; migration parity tests keep the V12 schema identical across deployment and test paths.

## 5. Legacy compatibility and migration

- Existing `EXTRACTION_PROJECT_RELEASE_ID`/`EXTRACTION_ONTOLOGY_ID` behavior remains supported as explicit compatibility selection with `EXPLICIT_PROJECT_RELEASE` provenance; it shares top explicit precedence and outranks persistent defaults so existing deployments do not change behavior merely because a binding row is introduced. The migration path is explicit: verify a workspace binding, stop setting the legacy environment override, and then rely on persistent resolution; no automatic switch occurs.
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

### Frozen v1 decisions

1. **Revocation, reactivation, and CAS:** current `REVOKED` head fails closed with `BINDING_REVOKED`; it is not absence and never permits lower-scope/legacy fallback. Revoked revisions remain inspectable forever. Update/revoke/reactivate all use CAS against the current head revision; concurrent attempts against one expected revision yield one winner and conflicts for all losers. Reactivation explicitly creates a new active revision and never edits history.
2. **Authorization and diagnostic redaction:** management is owner-only per tenant in v1 (no new tenant-admin grant role); resolution is allowed for owner or authorized processing principal. Cross-tenant/foreign/unauthorized candidates and errors are zero-leak redacted as defined in §3.1; redaction is a required contract test matrix (foreign tenant, foreign owner, absent resource, unauthorized target) asserting no IDs/digests/owners/reasons leak.
3. **Deterministic precedence and tie-breaking:** explicit tier (per-run and legacy process settings must agree or fail `BINDING_AMBIGUOUS`) > persistent scope chain (future collection > dataset > workspace; v1 workspace only) > legacy active default only when every higher scope is completely absent. Same-slot multiple candidates, duplicate active heads, or multi-module ambiguity fail closed with no lexical/timestamp/label/order tie-break and no lower evaluation.
4. **Audit atomicity and provenance immutability:** audit event fields and transactional coupling with revision/head CAS are frozen in §4; failed CAS/audit persistence leaves head/history unchanged and produces no committed audit event. Revocation or reactivation never rewrites historical processing provenance; provenance records the exact immutable selection and resolution source.
5. **Workspace and profile:** `WORKSPACE_DEFAULT` is one tenant-wide, creating-owner-managed binding in v1; dataset/collection scopes are unsupported until canonical identities exist. Compatibility/profile identifiers remain optional nullable `profile_id`; v1 resolution validates exact project-release/module identity and digests and does not invent a required profile.
6. **API/error shapes:** the routes and error codes in §4 are frozen for v1; additions require a reviewed contract change. Management calls return canonical structured errors; no activation/default mutation endpoint is included.

### Required contract tests before implementation is accepted

- CAS race tests for concurrent update/revoke/reactivate against the same expectedRevision; verify one committed revision and matching audit event, all losers get `BINDING_CONFLICT`, head/audit unchanged; revoked revisions remain readable by history APIs.
- Authorization/redaction matrix for cross-tenant/foreign-owner/absent/unauthorized resolution candidates and management operations; assert zero leaked IDs/releases/digests/owners/reasons.
- Precedence matrix covering explicit per-run + legacy env agreement/conflict, valid/invalid/revoked/ambiguous persistent binding, absent binding legacy fallback, and no lower-scope fallback; invalid/ambiguous/unauthorized higher-precedence candidates always fail closed.
- Audit atomicity tests injecting audit persistence failure and CAS failure; assert revision/head/audit rollback together; historical provenance/generation records unchanged after binding update/revoke/reactivate.
- Exact target containment/digest tests for missing project release, missing module, malformed/missing digest evidence, identity mismatch, multiple-module package, and legacy-null compatibility.
