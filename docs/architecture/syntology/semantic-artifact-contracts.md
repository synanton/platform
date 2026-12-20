---
title: "Syntology Versioned Semantic Artifact Contracts and Fixtures"
status: "implemented-contract-fixtures"
last_reviewed: "2026-12-20"
issue: "#1128"
---

# Syntology Versioned Semantic Artifact Contracts and Fixtures

**Tracking:** [#1128](https://github.com/synanton/platform/issues/1128), [#1079](https://github.com/synanton/platform/issues/1079)
**Baseline main:** `8128b6757c3f6430c605e70438149fbb4332ddd2` (post #1126 merge)
**Scope:** versioned synthetic payload contracts and deterministic fixture validation for project semantic artifacts. This is contract-and-evidence work only.

## Boundary

This increment reuses existing `ProjectManifest.ArtifactKind`, project manifests, RFC 8785 manifest digests, artifact content digests, project revision/release lifecycle, and validation diagnostics. It adds no storage model, migration, REST API, runtime, activation, UI, or format adapter.

Validation is opt-in by exact `profile_id`: existing artifacts with null or unrecognized profiles remain opaque immutable bytes. Recognized profiles are validated by `SemanticArtifactContractValidator` from `ProjectArtifactVerifier` while a project revision is pinned/validated, so validation is bound to the exact stored artifact content and manifest snapshot.

## Versioned payload profiles

| Profile ID | Existing `ArtifactKind` | Fixture | Semantic contract |
|---|---|---|---|
| `syntology.taxonomy-contract-v1` | `taxonomy` | `taxonomy-hierarchy.json` | Concepts plus directed subject-narrower-than-object hierarchy; distinct `generic_broader`, `partitive_broader`, and `instantial_broader` relation types; acyclic, resolved concept references; ontology subclass is rejected in taxonomy hierarchy |
| `syntology.thesaurus-contract-v1` | `thesaurus` | `thesaurus-associations-collections.json` | Symmetric `related` associative relations and explicit collections/members, kept separate from hierarchy and mapping predicates |
| `syntology.mapping-set-contract-v1` | `thesaurus` | `typed-mappings.json` | Typed mappings (`exact_match`, `close_match`, `broad_match`, `narrow_match`, `related_match`) with source/target scheme identity and mandatory `agent`, `source_ref`, `evidence_ref`, `method` provenance fields |
| `syntology.schema-assertions-contract-v1` | `ontology_module` | `schema-assertions.json` | Schema-level assertions only (`subclass_of`, `domain`, `range`, `datatype`) over `class:`, `property:`, `datatype:` identifiers; no evidence/instance fields |
| `syntology.instance-evidence-contract-v1` | `graph_context` | `instance-evidence-assertions.json` | Instance/evidence assertions only (`instance_of`, `asserted_relation`, `attribute_value`) over `entity:` subjects with mandatory `source_ref`, `chunk_ref`, `quote` evidence objects |

The `ontology_module` schema-assertions profile and `graph_context` instance-evidence profile are **synthetic contract fixtures**, not replacements for the existing HCL → JSON IR → OWL/SHACL compiler path and not a graph-storage/ingestion capability.

## Artifact-kind coverage and explicit exclusions

| `ArtifactKind` | Status in this increment |
|---|---|
| `taxonomy` | Validated under `syntology.taxonomy-contract-v1` |
| `thesaurus` | Validated under thesaurus and/or mapping-set profiles above |
| `ontology_module` | Existing HCL compiler profile remains unchanged; explicit schema-assertions profile validated as above |
| `graph_context` | Explicit instance/evidence fixture profile validated; no runtime graph-context consumer/storage added |
| `controlled_vocabulary` | No new payload profile in this increment; remains opaque under existing generic artifact contract (multilingual concept/SKOS profile decision deferred) |
| `metadata_profile` | No new payload profile; remains opaque (application-profile constraints/crosswalk contract deferred) |
| `concept_scheme` | No new payload profile; remains opaque (scheme/multilingual/SKOS-XL profile decision deferred) |

## Deterministic validation behavior

- Payloads must be a JSON object whose `contract_version` equals the declared profile ID; unknown fields, missing required fields, unknown references, duplicate identifiers, malformed JSON, kind/profile mismatches, unsupported relation/predicate types, asymmetric associations, cycles, missing evidence, and schema/instance scope mixing fail with stable diagnostics (`semantic_payload_malformed`, `semantic_contract_version_mismatch`, `semantic_artifact_kind_mismatch`, `semantic_field_required`, `semantic_unsupported_field`, `semantic_unsupported_relation_type`, `semantic_unsupported_relation_direction`, `semantic_unsupported_mapping_predicate`, `semantic_unsupported_assertion_predicate`, `semantic_assertion_scope_violation`, `semantic_evidence_required`, `semantic_unknown_reference`, `semantic_duplicate_id`, `semantic_cycle_detected`).
- Diagnostics are sorted deterministically by path, code, message, and remediation, and include the artifact id and actionable remediation.
- Validation is invoked against stored immutable artifact bytes with the exact artifact revision/descriptor from the project revision; no active/latest/default artifact substitution exists.
- Recognized semantic artifacts record `semantic_contract_version=semantic-artifact-contracts-v1` in validation-input fingerprints, so validator-contract changes can invalidate freshness without rewriting historical releases. No migration is required.

## Fixture inventory

Under `java/syntology/src/test/resources/semantic-artifacts/v1/`:

- Valid: `taxonomy-hierarchy.json`, `thesaurus-associations-collections.json`, `typed-mappings.json`, `schema-assertions.json`, `instance-evidence-assertions.json`.
- Negative/ambiguous: `taxonomy-hierarchy-invalid-subclass.json` (ontology subclass in taxonomy), `thesaurus-associations-collections-invalid-hierarchy.json` (hierarchy predicate in associations), `typed-mappings-invalid-missing-evidence.json` (missing evidence), `schema-assertions-invalid-instance-predicate.json` (instance predicate in schema scope), `instance-evidence-assertions-invalid-missing-evidence.json` (missing evidence).

All fixtures are synthetic, minimal, stable-id, versioned documents with no licensed or tenant data.

## Capability matrix

| Level | Capabilities |
|---|---|
| Implemented | Generic immutable project artifacts/manifests/digests; deterministic profile validators for the five profiles above; negative diagnostics; project revision/validation/release pinning; existing ontology draft/import/validation/publication; frozen binding contract/persistence/resolver |
| Partial | Semantic payload validation exists only for explicitly declared profiles; schema/instance artifacts are fixture contracts; project manifest stage-check/derived-output grammar remains outside this increment; binding resolver is an application service without REST/runtime integration |
| Documented-only | Broad #1079 semantic-authoring model, metadata profile/SKOS-XL/profile capability decisions, UI workbench mapping, GraphLab/Ontony boundaries |
| Unsupported | SKOS/SKOS-XL parsers or exporters; SSSOM import/export; RDF/JSON-LD/N-Triples/CSV round-trip or general OWL 2 support; semantic-authoring REST APIs/UI; activation/default-pointer changes; graph ingestion or Synflux runtime integration |

## Verification

- `SemanticArtifactContractValidatorTest` validates all positive/negative fixtures, fixture semantic distinctions, profile/kind mismatch, malformed JSON, opaque unknown profiles, deterministic ordering, and actionable diagnostics.
- `SemanticArtifactContractIntegrationTest` registers all fixture artifacts and a legacy opaque artifact, pins them in a project manifest/revision, validates and publishes an immutable release, asserts exact descriptor/content/digest/revision pinning, confirms artifact revision 2 does not alter revision 1/release 1, rejects tampered digest pinning without writes, and rejects a malformed semantic payload before revision state changes.
- Existing project, ontology, publication, binding, compiler, and compatibility regression suites must continue to pass unchanged.

## Known gaps and separately proposed follow-ups

1. Versioned payload contracts/validators for `controlled_vocabulary`, `metadata_profile`, and `concept_scheme` remain intentionally deferred until a concrete consumer/profile requirement is reviewed.
2. No SKOS/SKOS-XL/SSSOM/RDF/JSON-LD/CSV parser/exporter or canonical round-trip contract is implemented or claimed.
3. No semantic-authoring REST API/UI, no `graph_context` ingestion/storage consumer, and no Synflux runtime binding integration are included.
4. Project manifest stage-check/derived-output grammar remains unresolved and is not silently accepted.
5. Reference-tool licensing remains design-only; no external code/assets/data were reused.
