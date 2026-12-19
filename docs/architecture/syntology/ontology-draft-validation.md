---
title: "Syntology Ontology Draft Validation Runs"
status: "implemented"
last_reviewed: "2026-12-18"
---

# Syntology Ontology Draft Validation Runs

**Baseline:** `8b051ea13b54ca37bbabd10d64bcb3f055930bb9`  
**Issue:** [#895](https://github.com/synanton/platform/issues/895)

## Contract

Validation is a persisted, asynchronous lifecycle bound to one exact ontology draft revision and canonical content digest:

- `POST /api/v1/ontologies/{ontologyId}/draft/validations` with `{"draftRevision":N}` — owner-only submission; returns 202 with `QUEUED` or an existing idempotent run for the same exact snapshot.
- `GET /api/v1/ontologies/{ontologyId}/draft/validations/{validationRunId}` — inspect the immutable snapshot, state, result digest, and diagnostics.
- `GET /api/v1/ontologies/{ontologyId}/draft/validations` — list the actor's historical runs, newest first.

A run snapshots name, description, namespaces, classes, and properties into canonical JSON (RFC 8785) and records `content_digest = sha256:...` over that snapshot. Deterministic run identity uses the existing Syntology UUIDv5 namespace over tenant, ontology, revision, content digest, validator version, and ruleset version. Submission requires the current draft revision; stale revision submission returns 409. Replaying the same exact snapshot returns the existing run regardless of state.

State machine: `QUEUED -> RUNNING -> SUCCEEDED | FAILED`. The worker claims queued runs with CAS, increments `attempt_count`, evaluates the stored snapshot (never the current draft), and completes with CAS while `RUNNING` and the same attempt count. A transient worker exception or stale `RUNNING` lease is requeued up to three execution attempts; after exhaustion it becomes terminal `FAILED` with an execution diagnostic. Validation-result failures are terminal immediately. Terminal runs are immutable; later draft edits cannot alter snapshots, diagnostics, or result digests.

## Validation execution

The worker invokes:

1. `OntologyDraftValidator` for canonical draft identifiers, references, aliases, annotations, cycles, and supported constraints.
2. `OntologyLintService` for duplicate labels and orphaned supertypes.
3. The existing HCL/draft-to-schema mapping and `ShaclRuntimeMapper` / Jena `ShaclValidator` path, including `datatype`, cardinality, and `allowedValue` (`sh:in`) constraints. SHACL shape compilation or validation failure produces `shacl_compilation_failed` / `shacl_violation` diagnostics.

`result_digest` is SHA-256 over RFC 8785 canonical evidence containing ontology ID, revision, content digest, validator/ruleset versions, outcome, and sorted diagnostics. An unexpected worker execution failure records `FAILED` with `validation_execution_failed` and no partial result.

Validation success is evidence for that exact revision/digest only. There is no implicit authorization for a later draft revision and no publication or activation. Historical runs remain inspectable after draft changes.

## Authorization and persistence

Submission requires verified tenant and owner context; foreign owners/tenants receive 404 and foreign run lists are empty. V10 persists runs in `syntology.ontology_draft_validation_runs` with snapshot JSON/digest, validator/ruleset versions, state, result digest, diagnostics JSON, timestamps, and attempt count. Immutable `ontology_versions`, Jena artifacts, active/default bindings, ProjectReleases, and extraction provenance are untouched.

## Deferred

Validation does not publish or activate a draft, create a ProjectRelease, or implement SKOS/SKOS-XL/unsupported RDF semantics. Validated immutable draft publication and canonical JSON release export are now documented in [ontology-draft-publication.md](./ontology-draft-publication.md); they still do not activate releases or create ProjectReleases. #888 remains a separate deployed-acceptance gate.
