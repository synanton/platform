---
title: "Syntology Ontology Draft Publication and Release Export"
status: "implemented"
last_reviewed: "2026-12-19"
---

# Syntology Ontology Draft Publication and Release Export

**Issue:** [#895](https://github.com/synanton/platform/issues/895)
**Scope:** next focused #895 slice — immutable publication of an exact validated draft snapshot, tenant-scoped release inspection, and canonical JSON export.

## Boundary

Draft publication extends the mutable draft, import, and persisted validation slices. It creates an immutable `OntologyVersion` release with deterministic release identity and digest, persists the exact validated draft snapshot plus validation evidence, and writes versioned TBox/SHACL/IR artifacts. It does not activate the release, change active/default selections, mutate existing releases, or create a `ProjectRelease` / project binding. Existing ontology-only and legacy release IDs, digests, Supply Chain and IT Books defaults, and extraction provenance remain untouched.

## API

All routes derive tenant and actor only from verified context.

| Operation | Route | Behavior |
|---|---|---|
| Publish validated draft | `POST /api/v1/ontologies/{ontologyId}/draft/publications` | Owner-only; requires current `draftRevision`, exact `validationRunId`, and explicit release `version`; creates or idempotently replays the immutable release. |
| List releases | `GET /api/v1/ontologies/{ontologyId}/releases` | Tenant-visible immutable releases for the ontology, newest first, including legacy releases (no publication-only fields). |
| Inspect release | `GET /api/v1/ontologies/{ontologyId}/releases/{releaseId}` | Exact tenant-visible release inspection; cross-tenant or mismatched ontology is 404. |
| Export release | `GET /api/v1/ontologies/{ontologyId}/releases/{releaseId}/export?format=json` | Downloads the canonical published draft snapshot with release/content digest headers. `json` is the supported lossless export format. |

Publish request body:

```json
{
  "draftRevision": 1,
  "validationRunId": "validation:...",
  "version": "policy-2026-12-19",
  "label": "Optional display label",
  "description": "Optional description"
}
```

`version` is 1–32 URI-safe characters (`[A-Za-z0-9][A-Za-z0-9._-]{0,31}`), must not be `active`, and must not already be used. Release creation requires the draft owner, a current draft revision, and a terminal `SUCCEEDED` validation run whose immutable snapshot, revision, content digest, and re-computed result digest all match that exact draft snapshot. Queued, running, failed, stale, foreign, or mismatched validation evidence fails closed without creating a release.

## Identity, digest, and persistence

- `content_digest = sha256:` + SHA-256 over the RFC 8785 canonical `OntologyDraftSnapshot` JSON, matching persisted validation evidence.
- `release_digest = OntologyDigest.releaseDigest("ontology-draft-json-v1", {"snapshot": canonicalSnapshotBytes})`, keeping the existing canonical release manifest convention.
- `release_id` is a deterministic UUIDv5 over tenant, ontology ID, content digest, and release digest. Publishing the same exact snapshot/version replays the existing release; the same snapshot with a conflicting version or another snapshot reusing a version fails with `ONTOLOGY_RELEASE_VERSION_CONFLICT` / `ONTOLOGY_RELEASE_IDENTITY_CONFLICT`.
- V11 `syntology.ontology_draft_publications` persists the immutable snapshot, validation evidence reference/digests, release identity/digest, publisher, and timestamps. Metadata insert + publication insert + Jena TBox/SHACL/IR writes run in one service transaction; artifact files are removed if persistence fails, and metadata/publication rows cannot become visible on failure.
- New releases use status `PUBLISHED`; existing active releases are not deprecated. `findActive` continues to select only `ACTIVE`, so publication does not implicitly activate.
- Concurrent publication of the same draft is serialized by the draft row lock; the first commits, and the second re-reads the deterministic publication and returns the same release. Concurrent reuse of a version by another ontology fails on the database uniqueness boundary before any artifact write.

## JDBC/Jena recovery boundary

JDBC metadata/publication inserts and Jena filesystem writes cannot share one ACID transaction, so the write order is deliberate:

1. Lock the draft row and validate exact evidence; check deterministic/version conflicts.
2. Insert metadata and immutable publication rows inside the transaction.
3. Write Jena `ontology.ttl`, `shapes.ttl`, and `schema.json` before transaction commit.
4. Commit only after all three artifacts are written.

A Jena write failure rolls back the transaction, deletes the attempted version directory, and returns 503 `ONTOLOGY_RELEASE_ARTIFACTS_UNAVAILABLE`. A process crash after some artifact files are written but before commit leaves no committed metadata/publication row; the artifact directory is recoverable garbage and a retry of the same deterministic publication overwrites it from the validated snapshot. Artifacts are never treated as a published release without committed metadata/publication evidence. If artifacts disappear after commit, inspection/export fail closed rather than inventing content; restore artifacts from reviewed backup/export or publish a new version explicitly. No silent overwrite of a committed release version is allowed.

## Export

`format=json` (default) returns the RFC 8785 canonical `OntologyDraftSnapshot` bytes with `Content-Disposition: attachment`, `X-Synanton-Release-Id`, `X-Synanton-Release-Digest`, and `X-Synanton-Content-Digest`. Export re-computes and verifies content/release digests from stored evidence before returning bytes and fails closed if persisted evidence is inconsistent. Other formats return 415 `UNSUPPORTED_EXPORT_FORMAT`; lossy RDF serialization is not claimed in this slice.

Legacy releases remain readable/listable but do not have draft-publication snapshot evidence; export returns 404 for them. The existing `/v1/tenants/.../ontology-releases/{releaseId}` read path and `OntologyReleaseController` remain unchanged.

## Capabilities and deferred work

`GET /api/v1/ontology/capabilities` advertises `ONTOLOGY_DRAFT_PUBLICATION=NATIVE` and `ONTOLOGY_DRAFT_RELEASE_EXPORT=json`. Deferred: activation/default-pointer operations, project-aware bindings (#896), ProjectRelease packaging, HCL/Turtle/SKOS exports, UI, and any SKOS/SKOS-XL semantics.
