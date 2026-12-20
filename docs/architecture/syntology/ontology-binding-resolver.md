---
title: "Syntology Deterministic Ontology Binding Resolver"
status: "implemented"
last_reviewed: "2026-12-20"
issue: "#896"
---

# Syntology Deterministic Ontology Binding Resolver

**Issue:** [#896](https://github.com/synanton/platform/issues/896)
**Contract:** [ontology-binding-management-contract.md](./ontology-binding-management-contract.md) (frozen v1)
**Scope:** deterministic, independently testable resolver component consuming persisted bindings; no REST/OpenAPI API, runtime provenance pinning, activation, or default-pointer changes.

## Resolution chain

`OntologyBindingResolver` is a read-only application service with contract version `ontology-binding-resolution-v1`:

1. **Explicit tier** — optional per-run selection (`EXPLICIT_RUN`) and legacy process selection (`EXPLICIT_PROJECT_RELEASE`, preserving `EXTRACTION_PROJECT_RELEASE_ID` behavior). Both are evaluated against the exact immutable `ProjectRelease` and contained exact `ontology_id`; supplied expected digests are verified. Identical resolved targets resolve as `EXPLICIT_RUN`; differing targets fail `BINDING_AMBIGUOUS`. Any invalid/unavailable explicit target fails closed with no workspace/legacy fallback.
2. **Persistent workspace default** — reads the tenant-scoped `WORKSPACE_DEFAULT` head and its current immutable revision, verifying head/revision/scope/state consistency, exact `ProjectRelease`/module containment and all stored release/module identities/digests. `REVOKED`, ambiguous, missing-target, mismatched, unauthorized, or corrupt configured state fails closed with no lower fallback. Only a truly absent scope (zero binding rows) continues.
3. **Legacy active default** — used only when explicit and every persistent scope are genuinely absent; reads the existing tenant active ontology release by ontology ID and records `LEGACY_ACTIVE_DEFAULT`. A missing legacy active release fails closed.

## Explainability and redaction

Every success returns source, scope type/key, binding ID/revision when persistent, exact project-release/ontology-module identities and digests, contract version, and ordered candidate decisions (`NOT_CONFIGURED`, `SELECTED`, `REJECTED`, `UNAVAILABLE`). Failures throw `OntologyBindingResolutionException` with stable code, contract version, and ordered diagnostics. Cross-tenant/foreign/unauthorized or absent release candidates are represented only as `visibility=REDACTED`, `outcome=UNAVAILABLE`, `code=CANDIDATE_UNAVAILABLE` with no binding/project/module IDs, digests, owner, or missing-versus-unauthorized distinction; error messages do not echo foreign identifiers.

## Boundaries and side effects

Resolution reads only binding/revision metadata, project releases, and legacy active metadata. It never inserts or mutates bindings, revisions, audit events, activation pointers, or historical processing provenance. Runtime processing provenance persistence/pinning and management/resolution REST APIs remain subsequent #896 increments.

## Verification

- `OntologyBindingResolverTest` is a mocked precedence/failure matrix covering explicit override, legacy explicit source, identical/conflicting explicit selections, invalid/malformed/mismatch/redacted explicit targets, workspace active/revoked/ambiguous/corrupt/missing/mismatched targets, legacy-only fallback, missing legacy active, deterministic repeat equality, and no side-effect repository mutations.
- `OntologyBindingResolverIntegrationTest` uses real persisted V12 bindings and exact immutable project/ontology releases to prove deterministic workspace default resolution across revisions, explicit override + legacy source distinction, revoked/mismatched workspace fail-closed without legacy fallback, legacy active only when higher scopes are absent, cross-tenant explicit redaction, repeated result equality, and unchanged binding/revision/audit row counts.
