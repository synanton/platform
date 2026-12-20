---
title: "Syntology Architecture"
status: "current"
last_reviewed: "2026-12-18"
---

# Syntology — Ontology Management and Governance

**Purpose:** Architecture and design for the Syntology ontology management, governance, and semantic-evolution domain.  
**Audience:** Architects, Syntology module owners, platform engineers, and UI/API owners  
**Last Updated:** 2026-12-18

## Architecture documents

| Document | Status | Description |
|---|---|---|
| [ontology-governance.md](./ontology-governance.md) | Proposed | Model-assisted discovery, human review/editing, deterministic validation, immutable publication, and impact-aware evolution |\n| [ontology-pipeline-project-contract.md](./ontology-pipeline-project-contract.md) | Proposed (architecture contract) | Project manifest v1, internal artifact revisions, immutable project releases, project-aware ontology binding, dependency staleness and standards capability boundaries |
| [project-manifest-compatibility.md](./project-manifest-compatibility.md) | Current assessment | Refreshed current-main compatibility/migration assessment across project/ontology/binding/resolver foundations and semantic contract boundaries |
| [semantic-artifact-contracts.md](./semantic-artifact-contracts.md) | Implemented contract fixtures | Versioned semantic payload contracts/validators for taxonomy, thesaurus associations/collections, typed mappings, schema and instance/evidence assertions |
| [project-revision-eligibility.md](./project-revision-eligibility.md) | Implemented prerequisite | Tenant-owned artifacts, immutable revisions, CAS, validation freshness, authorization, and OpenAPI source |
| [ontology-draft-authoring.md](./ontology-draft-authoring.md) | Implemented | Tenant/owner ontology catalog and mutable draft CAS lifecycle; import/validation/publication boundaries |
| [ontology-draft-validation.md](./ontology-draft-validation.md) | Implemented | Persisted asynchronous exact-snapshot draft validation, diagnostics, CAS worker state, and historical evidence |
| [ontology-draft-publication.md](./ontology-draft-publication.md) | Implemented | Immutable validated draft publication, exact validation evidence binding, release inspection, and canonical JSON export |
| [project-release-lifecycle.md](./project-release-lifecycle.md) | Implemented | Immutable eligible ProjectRelease persistence, exact module resolution, and additive run provenance |
| [ontology-binding-resolution.md](./ontology-binding-resolution.md) | Implemented first slice | Explicit project-release vs legacy active-default binding precedence, fail-closed module resolution, and full processing provenance |
| [ontology-binding-management-contract.md](./ontology-binding-management-contract.md) | Frozen — #896 v1 contract | Persistent binding scopes, ownership, deterministic precedence, ambiguity/legacy rules, lifecycle/audit, and resolution provenance |
| [ontology-binding-persistence.md](./ontology-binding-persistence.md) | Implemented first slice | V12 persistent binding heads/revisions/audit, CAS lifecycle, ownership, exact target validation, rollback and concurrency tests |
| [ontology-binding-resolver.md](./ontology-binding-resolver.md) | Implemented second slice | Deterministic explicit/workspace/legacy precedence resolver, fail-closed absence-vs-invalid behavior, redacted explainable diagnostics, and read-only side-effect boundary |
| [ontology-management.md](./ontology-management.md) | Historical demo design | v1.17 standalone demo scope; not the production governance specification |
| [../../../schemas/ontology/README.md](../../../schemas/ontology/README.md) | Schema contract | HCL schema-as-code (JSON IR → SHACL + OWL TBox), includes, Admin API load |
| [../proposals/ontology-domain-mapping-v0.3.md](../proposals/ontology-domain-mapping-v0.3.md) | Approved baseline; specification open | Domain ownership, concept identity, contextual mapping, candidate/governed separation, and mapping governance |

## Normative boundaries

- The governance proposal is a design target, not an implementation claim.
- Syntology manages ontology definitions, proposal workflow, validation, release publication, and ontology-facing APIs; canonical identity authority must be resolved explicitly rather than inferred from model output.
- Models may generate proposals but never mutate the active ontology directly.
- Human approval is mandatory in the initial operating mode; automatic publication is disabled.
- Published ontology releases are immutable. Changes create a new release.
- Ontology publication and downstream graph/search/vector recalculation are separate lifecycle operations.
- Domain-mapping v0.3 remains an immutable approved baseline. This governance proposal complements it and does not silently amend it.

## How to contribute

Changes to ontology governance should update this proposal and the current platform architecture (../synanton-design-1.25.md). UI interaction and accessibility requirements belong in the [Synanton UI Knowledge Discovery proposal](https://github.com/synanton/ui/blob/main/docs/architecture/knowledge-discovery-ui-proposal.md). Implementation status must be recorded separately from proposed architecture.
