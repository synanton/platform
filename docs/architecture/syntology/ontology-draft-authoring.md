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
| Import artifact | `POST /api/v1/ontologies/{ontologyId}/draft/import?format=turtle|hcl` | Multipart artifact import; creates a draft for an existing released ontology or updates an existing owned draft with `expectedRevision` CAS. Never changes a release. |

Requests and responses use camelCase consistent with the existing Syntology ontology APIs. The catalog includes identity, name, description, lifecycle status (`DRAFT`, `ACTIVE`, `PUBLISHED`), namespaces, active/latest immutable release summaries, owned draft summary, and timestamps.

## Draft content and validation

A draft contains namespaces, classes and properties. Supported term fields:

- Classes: unique absolute `uri`, `label`, `aliases`, `superTypes`, and string `annotations`.
- Properties: unique absolute `uri`, `label`, `aliases`, `domain`, `range`, and string `annotations`, plus constraints.
- Supported constraint types: `datatype` (`string`, `integer`, `boolean`, `decimal`, `dateTime`, `anyURI`), `minCount`, `maxCount`, and `allowedValue`.

Validation is deterministic and server-side, rejects unsupported constructs, and returns `application/problem+json` with stable diagnostics containing `code`, `path`, `term`, `message`, and `remediation`. It checks identifier and URI safety, duplicate terms/namespaces/aliases, class references, class inheritance cycles, domain/range references, annotation shape, cardinality bounds, and duplicate/unsupported constraints.

Limits: 500 classes, 500 properties, 32 namespaces, 32 aliases per term, 32 annotations per term, 32 supertypes per class, 16 constraints per property. Content is bounded at application/json input level by the repository multipart/JSON request limits; oversized fields receive structured diagnostics.

## Import mapping (Turtle and HCL)

`format=turtle` accepts RDF Turtle up to 2 MiB. Supported mapping is deliberately narrow: `owl:Ontology`/`rdfs:Class`/`owl:Class`/`rdf:Property`/`owl:ObjectProperty`, `rdfs:label`, `rdfs:comment`, `rdfs:subClassOf`, `rdfs:domain`, and `rdfs:range`. The first class/property URI local name–matching label becomes the label (otherwise deterministic lexical order), additional `rdfs:label` values become aliases, `rdfs:comment` maps to the `rdfs:comment` annotation, and prefixes map to draft namespaces. Unsupported types/predicates, blank-node axioms, multiple domain/range values, OWL restrictions/equivalences, and other constructs fail closed with `ONTOLOGY_IMPORT_INVALID` diagnostics.

`format=hcl` accepts an HCL schema file or a ZIP schema bundle (`entry` defaults to `schema.hcl`) through the existing Syntology HCL compiler. Classes, supertypes, nested class properties mapped to `datatype`/`minCount`/`maxCount`, top-level relations, ontology name/description, and namespace map into the same draft model. HCL compiler failures map to structured `malformed_hcl_bundle` diagnostics; unsupported datatypes map to `unsupported_datatype`.

Import never writes Jena artifacts or `ontology_versions`. With no existing draft it requires an existing tenant ontology release and creates revision 1. With an owned draft it requires the current `expectedRevision` and creates revision + 1. A missing revision or stale revision returns 409; a foreign owner/tenant gets 404. Unsupported format returns 415 `UNSUPPORTED_IMPORT_FORMAT` with `supportedFormats`. Files over 2 MiB return `import_too_large`. A failed parse/validation/mapping leaves the draft unchanged.

## Concurrency and atomicity

Draft updates run in one transaction, lock the draft row (`FOR UPDATE`), verify owner, compare `expectedRevision`, validate the complete replacement, and apply a CAS `UPDATE ... WHERE revision = ?`. A stale writer receives 409 `RESOURCE_CONFLICT`; concurrent edits cannot silently overwrite each other. Invalid edits write nothing.

## Capabilities and deferred scope

`GET /api/v1/ontology/capabilities` advertises `ONTOLOGY_DRAFT_AUTHORING=NATIVE`, `ONTOLOGY_DRAFT_IMPORT=turtle,hcl`, `ONTOLOGY_DRAFT_VALIDATION=NATIVE`, `ONTOLOGY_DRAFT_PUBLICATION=NATIVE`, `ONTOLOGY_DRAFT_RELEASE_EXPORT=json`, and the four supported constraint types; SKOS/SKOS-XL remains `UNSUPPORTED`.

Persisted asynchronous draft validation runs are documented in
[ontology-draft-validation.md](./ontology-draft-validation.md), and immutable
validated draft publication/canonical JSON export is documented in
[ontology-draft-publication.md](./ontology-draft-publication.md). Draft
publication does not activate a release or change defaults. SKOS/SKOS-XL/SSSOM/JSON-LD/CSV
semantics, metadata-profile validation, model-generated authoring, and UI remain
later #895/#1079 slices and must not be inferred from this API.
