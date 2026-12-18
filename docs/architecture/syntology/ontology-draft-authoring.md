---
title: "Syntology Ontology Catalog and Draft Authoring"
status: "implemented"
last_reviewed: "2026-12-18"
---

# Syntology Ontology Catalog and Draft Authoring

**Baseline:** `f46650b0bd958f6451890dd2302d8190906bcf1f`  
**Issues:** [#895](https://github.com/synanton/platform/issues/895), architecture constraint [#1079](https://github.com/synanton/platform/issues/1079)  
**Scope:** first focused #895 slice — tenant-scoped catalog and mutable draft lifecycle.

## Boundary

This slice adds a tenant/owner-scoped mutable draft store beside the existing immutable release path. Drafts are persisted in `syntology.ontology_drafts` (V9) and never write to Jena artifacts or `syntology.ontology_versions`. Published releases, active/default selections, Supply Chain and IT Books releases, extraction-generation provenance, and ProjectRelease identities/digests remain untouched.

Catalog entries are derived from tenant-visible immutable releases plus drafts owned by the authenticated actor. A draft-only identity owned by another actor is not listed or readable. Creating a draft for an existing released ontology is additive and does not deprecate, replace, or activate its release.

## API

All routes derive tenant and owner only from the verified JWT context.

| Operation | Route | Behavior |
|---|---|---|
| Catalog list | `GET /api/v1/ontologies` | Tenant releases plus actor-owned draft summaries, ordered by `ontologyId`. |
| Catalog get | `GET /api/v1/ontologies/{ontologyId}` | One visible catalog entry; absent or hidden identities return 404. |
| Create identity/draft | `POST /api/v1/ontologies` | Creates a new ontology draft at revision 1; rejects an existing draft or released identity. |
| Create draft for release | `POST /api/v1/ontologies/{ontologyId}/draft` | Creates an additive draft for an existing tenant release without mutating it. |
| Read draft | `GET /api/v1/ontologies/{ontologyId}/draft` | Owner-only draft retrieval. |
| Update draft | `PUT /api/v1/ontologies/{ontologyId}/draft` | Validated full-content replacement using `expectedRevision` CAS; returns revision + 1. |

Requests and responses use camelCase consistent with the existing Syntology ontology APIs. The catalog includes identity, name, description, lifecycle status (`DRAFT`, `ACTIVE`, `PUBLISHED`), namespaces, active/latest immutable release summaries, owned draft summary, and timestamps.

## Draft content and validation

A draft contains namespaces, classes and properties. Supported term fields:

- Classes: unique absolute `uri`, `label`, `aliases`, `superTypes`, and string `annotations`.
- Properties: unique absolute `uri`, `label`, `aliases`, `domain`, `range`, and string `annotations`, plus constraints.
- Supported constraint types: `datatype` (`string`, `integer`, `boolean`, `decimal`, `dateTime`, `anyURI`), `minCount`, `maxCount`, and `allowedValue`.

Validation is deterministic and server-side, rejects unsupported constructs, and returns `application/problem+json` with stable diagnostics containing `code`, `path`, `term`, `message`, and `remediation`. It checks identifier and URI safety, duplicate terms/namespaces/aliases, class references, class inheritance cycles, domain/range references, annotation shape, cardinality bounds, and duplicate/unsupported constraints.

Limits: 500 classes, 500 properties, 32 namespaces, 32 aliases per term, 32 annotations per term, 32 supertypes per class, 16 constraints per property. Content is bounded at application/json input level by the repository multipart/JSON request limits; oversized fields receive structured diagnostics.

## Concurrency and atomicity

Draft updates run in one transaction, lock the draft row (`FOR UPDATE`), verify owner, compare `expectedRevision`, validate the complete replacement, and apply a CAS `UPDATE ... WHERE revision = ?`. A stale writer receives 409 `RESOURCE_CONFLICT`; concurrent edits cannot silently overwrite each other. Invalid edits write nothing.

## Capabilities and deferred scope

`GET /api/v1/ontology/capabilities` advertises `ONTOLOGY_DRAFT_AUTHORING=NATIVE`, the four supported constraint types, and explicitly marks draft import, draft publication, and SKOS/SKOS-XL as `UNSUPPORTED`.

Persisted asynchronous draft validation runs are documented in
[ontology-draft-validation.md](./ontology-draft-validation.md). This slice does
**not** implement artifact import, immutable release publication from a draft,
export/download, SKOS/SKOS-XL/SSSOM/JSON-LD/CSV semantics, metadata-profile
validation, model-generated authoring, or UI. Those remain later #895/#1079
slices and must not be inferred from this API.
