---
title: "Syntology Ontology Pipeline Project and Release Contract"
status: "proposed"
last_reviewed: "2026-12-12"
---

# Syntology Ontology Pipeline Project and Release Contract

**Status:** Normative architecture proposal; not an implementation claim  
**Owner:** Syntology / Platform Architecture  
**Scope:** Project manifest, internal artifact revisions, project releases, ontology bindings, dependency invalidation, capability discovery and interoperability  
**Related:** [Syntology index](./INDEX.md), [governance](./ontology-governance.md), [schema contract](../../../schemas/ontology/README.md), [Platform #895](https://github.com/synanton/platform/issues/895), [Platform #896](https://github.com/synanton/platform/issues/896), [Platform #1079](https://github.com/synanton/platform/issues/1079), [UI #37](https://github.com/synanton/ui/issues/37)

## 1. Decisions

The canonical lifecycle unit is one **Ontology Pipeline Project**. Its six workbench stages are parts of one package, not independently published pipeline products.

1. A project has one stable project identity and a sequence of project revisions.
2. Each project revision snapshots exact revisions of its member artifacts and their dependency graph.
3. Internal artifacts retain stable identities, revisions, content digests, provenance and validation records. They do not have independent project lifecycles.
4. A project release is an immutable, validated snapshot of the complete project package.
5. A project release may contain multiple ontology modules. A processing binding selects one exact module/release from that package while also pinning the containing project release.
6. Dependency freshness is derived from exact input revisions/digests. Editing an upstream artifact creates a new project revision and invalidates affected downstream results; it never rewrites old revisions or releases.
7. Capabilities are advertised by the server for the selected project profile and runtime. A format or semantic construct is never implied to be supported merely because it is a standard.

These decisions settle the project-vs-layer and project-vs-ontology-release questions for #1079, #895/#896 and UI #33–35.

## 2. Domain model and ownership

| Object | Identity / mutability | Responsibility |
|---|---|---|
| OntologyPipelineProject | Stable ID; long-lived aggregate | Owns project metadata, member references, stage configuration and revision sequence |
| ProjectRevision | Immutable snapshot | Pins exact artifact revisions, dependency edges, stage applicability, validation references and manifest digest |
| ProjectArtifact | Stable ID within its artifact kind; versioned revisions | Vocabulary, metadata profile, concept scheme, taxonomy, thesaurus, ontology module, graph context or other declared project member |
| ArtifactRevision | Immutable content snapshot | Content, media type/profile, provenance, source references and content digest |
| OntologyDefinition | Existing stable Syntology ontology identity | Namespaces, ownership, module identity and governance |
| OntologyRelease | Existing immutable ontology release | Exact published ontology module content, version, digest and validation record |
| ProjectRelease | Immutable package release | Pins a ProjectRevision and all member artifact/ontology release references, package manifest and project-level validation |
| ProjectValidationRun | Immutable execution record | Validates one exact ProjectRevision and manifest digest against named validator/profile versions |
| ProjectBinding | Versioned workflow configuration | Selects a ProjectRelease and one ontology module/release within it |
| ProcessingRunBinding | Immutable run provenance | Records the exact ProjectRelease and selected ontology module/release used by a run |

Syntology remains the canonical authority for semantic identities, governance, validation and publication. The UI owns presentation and editing interactions only. GraphLab owns its independent research registries and projections. Ontony owns extraction experiments and evidence-backed candidate generation.

Vocabulary, metadata profile, taxonomy and thesaurus are project artifact kinds/layers. They may have stable internal IDs and revisions; they are not separately published project products. An ontology module may continue to use the existing OntologyDefinition/OntologyRelease lifecycle, but the project release must pin the exact module release it contains.

## 3. Project manifest v1

The manifest is the deterministic package index for one ProjectRevision or ProjectRelease. It is not a second semantic content store: artifact payloads remain in their authoritative stores and are referenced by stable identity, exact revision and digest.

Required logical fields:

| Field | Meaning |
|---|---|
| `manifest_version` | Manifest schema version, initially `1` |
| `project_id` | Stable project identity |
| `project_revision` | Monotonic revision number within the project |
| `project_profile` | Declared project profile / capability profile |
| `artifacts[]` | Exact member artifact references |
| `stages[]` | Stage applicability, configuration and dependency references |
| `dependencies[]` | Explicit directed dependency edges |
| `ontology_modules[]` | Exact ontology definition/release references included in the package |
| `validation_refs[]` | Immutable validation run IDs, validator/profile versions and result digests |
| `provenance` | Creator, source references and change context; actor identity is server-derived |
| `manifest_digest` | SHA-256 digest of canonical manifest content, excluding this field |

Each artifact entry contains `artifact_id`, `artifact_kind`, `artifact_revision`, `content_digest`, `media_type`, `profile_id` (when applicable), and provenance reference. Digests use an explicit algorithm prefix, e.g. `sha256:<lowercase-hex>`. Artifact-specific canonicalization rules must be versioned with the artifact contract; do not hash an arbitrary pretty-printed representation.

Each stage entry contains `stage_id`, `applicability` (`required`, `optional`, or `not_applicable`), and, for `not_applicable`, a non-empty rationale. A stage's validation state is derived from validation records and dependency freshness; it is not a user-editable success flag.

### 3.1 Canonical digest

Serialize the manifest using JSON Canonicalization Scheme (RFC 8785), UTF-8 encode the canonical bytes, and compute SHA-256. The digest field itself is omitted from the digest input. No timestamps, display labels, ordering-dependent map serialization or volatile UI state may be injected into the canonical digest input unless explicitly part of the versioned manifest schema. Arrays whose order is semantically meaningful retain their declared order; unordered collections must be normalized by the schema contract before serialization.

A digest identifies the exact manifest, not semantic equivalence. Two semantically equivalent packages with different stable IDs or declared metadata may have different digests.

### 3.2 Illustrative shape (not an API schema)

```json
{
  "manifest_version": 1,
  "project_id": "project:insurance-core",
  "project_revision": 12,
  "project_profile": "insurance-domain-v1",
  "artifacts": [
    {
      "artifact_id": "vocabulary:policy-terms",
      "artifact_kind": "controlled_vocabulary",
      "artifact_revision": 4,
      "content_digest": "sha256:<digest>",
      "media_type": "application/json",
      "profile_id": "vocabulary-profile-v1"
    },
    {
      "artifact_id": "ontology:insurance-core",
      "artifact_kind": "ontology_module",
      "artifact_revision": 7,
      "content_digest": "sha256:<digest>",
      "media_type": "text/turtle"
    }
  ],
  "stages": [
    {"stage_id": "vocabulary", "applicability": "required"},
    {"stage_id": "metadata-profile", "applicability": "not_applicable",
     "rationale": "This project does not publish descriptive metadata."}
  ],
  "dependencies": [
    {"from": "vocabulary:policy-terms@4", "to": "ontology:insurance-core@7",
     "relation": "semantic-input"}
  ],
  "ontology_modules": [
    {
      "ontology_definition_id": "insurance-core",
      "ontology_release_id": "insurance-core:3.2.0",
      "ontology_release_digest": "sha256:<digest>"
    }
  ],
  "validation_refs": [],
  "provenance": {"created_by": "server-derived", "change_request": "change:123"}
}
```

The example is illustrative only. Concrete API schemas, ID formats and digest fields must be generated from the canonical platform contracts, not copied from this example.

## 4. Revision, validation and publication transaction

### 4.1 Draft revisions

- A write targets a project ID and an expected current project revision.
- The server checks authorization and tenant scope, then performs an optimistic-concurrency check.
- A successful semantic change creates a new project revision with a new manifest snapshot. A stale expected revision returns a conflict; clients must reload and reconcile.
- Artifact revisions are immutable snapshots. A project revision references exact artifact revisions; it does not point to a floating `latest` alias.
- Draft revisions may be superseded, but are never rewritten in place. Published ProjectReleases are permanently immutable.

### 4.2 Validation

Project validation is performed server-side against one exact project revision and manifest digest. The validation record names the validator build, contract/profile versions, ruleset versions, timestamp, outcome and diagnostics digest.

A project is eligible for release only when:
- every required stage is applicable and its required checks pass;
- every optional stage is either valid or explicitly not applicable with rationale;
- no required dependency is missing, cyclic or stale;
- all included ontology modules refer to exact, available ontology releases;
- policy, authorization, compatibility and source-rights checks pass;
- the validator has not silently ignored unsupported constructs.

SHACL conformance is a structural/constraint result, not proof of semantic correctness, domain completeness or fitness for purpose. Competency questions and human governance remain separate acceptance evidence.

### 4.3 Atomic release

Release creation is one server-side transaction:

1. Read the expected ProjectRevision and its exact manifest.
2. Recheck authorization, concurrency, artifact availability and dependency freshness.
3. Run or verify validation against the same manifest digest.
4. Persist the immutable ProjectRelease, release manifest and validation references atomically.
5. Return the project release ID, revision, manifest digest and validation record.

If any check fails, no partial release is published. Updating a project's active/default release pointer is a separate authorized operation and does not change the immutable release. Existing workflow bindings are not silently moved.

## 5. Ontology module binding and processing provenance

A project may package zero, one or multiple ontology modules. Therefore a project release alone does not identify which ontology a particular processing operation should apply.

A workflow binding must identify:
- `project_id`;
- exact `project_release_id` and `project_manifest_digest`;
- exact `ontology_definition_id`;
- exact `ontology_release_id` and `ontology_release_digest` contained in that project release;
- selected module/context identifier where the project contains multiple modules;
- binding revision and compatibility/profile information.

The server rejects a binding if the ontology release is not a member of the specified project release, the digest differs, the caller lacks authorization, or the release/profile is incompatible with the operation.

Every processing run records the resolved values above, plus the operation/contract version. It must not resolve a floating active ontology during execution. This extends #896 without replacing its ontology-release identity: legacy workflows that bind only an ontology release remain supported under their existing contract until explicitly migrated; new project-aware bindings add the containing project release and verify membership. No existing Supply Chain or IT Books binding/default is changed by this design.

## 6. Dependency graph and staleness

Dependencies form a directed acyclic graph (DAG) over exact artifact revisions, stage checks and derived outputs. A dependency edge includes a typed relation such as `semantic-input`, `constraint-input`, `mapping-input`, `validation-input` or `projection-input`.

Rules:

1. Cycles are rejected at project-revision validation.
2. A derived result records the exact input artifact IDs/revisions/digests, dependency-edge set, validator/engine version and result digest.
3. A change to an artifact creates a new project revision. The server computes the transitive downstream closure in the dependency DAG.
4. Only dependent validations and derived outputs become stale. Unrelated stage results remain current if all their recorded inputs still match.
5. Staleness is a derived status, not destructive mutation. Historical validation results and derived outputs remain inspectable.
6. Re-running a check creates a new immutable result for the new input snapshot; it does not overwrite the old result.
7. A not-applicable stage is explicit and reasoned. If a later project revision changes applicability or adds a dependency, the affected downstream closure is recalculated.
8. Publishing a new project release does not itself trigger graph/search/vector recalculation. Downstream owners consume an explicit release/change event and plan their own controlled recalculation.

The minimum freshness key is the ordered set of input artifact digests plus the dependency contract version and validator/engine version. A match means the recorded computation has the same declared inputs; it is not a claim that the output is semantically correct.

### 6.1 Illustrative dependency graph

The graph below shows common semantic dependencies, not a mandatory linear workflow. A project profile declares the actual edges; a stage may be not applicable with rationale. The server validates the declared DAG and computes invalidation from its exact edges.

```mermaid
flowchart TD
  V[Vocabulary] --> T[Taxonomy]
  V --> H[Thesaurus]
  M[Metadata application profile] --> O[Ontology module]
  V --> O
  T --> O
  H --> O
  O --> SG[Schema graph view]
  O --> IG[Instance / evidence graph projection]
  E[Source evidence and assertions] --> IG
  SG -. separate representation .- IG
```

## 7. Standards and capability matrix

The platform must distinguish **implemented source/output behavior**, **declared semantic profile support**, **import/export round-trip support**, and **validation support**. A standards name alone is not a capability claim.

| Format / standard | Evidence in current repository | Contract decision |
|---|---|---|
| HCL ontology source | Existing `schemas/ontology` source contract | Supported input for the existing compiler path |
| JSON IR | Existing intermediate representation in HCL compiler path | Internal compiler representation; not a universal project interchange format |
| OWL Turtle | Existing compiler emits `ontology.ttl` | Supported generated output for the compiler's implemented subset; not a claim of full OWL 2 profile conformance |
| SHACL Turtle | Existing compiler emits `shapes.ttl` | Supported generated output for implemented shapes; runtime validation capability must be advertised separately |
| RDF / Turtle arbitrary import | No general round-trip guarantee established by the current schema README | Do not claim general import or lossless round-trip until tested and advertised |
| N-Triples / JSON-LD | No repository evidence of complete import/export round-trip | Capability-gated; otherwise reject or report unsupported |
| SKOS / SKOS-XL | No current project artifact/compiler profile established | Proposed profile only; no implicit support claim |
| RDFS subclass semantics | Existing OWL output may contain class axioms | Keep separate from SKOS broader/narrower and taxonomy containment; map only through explicit typed rules |
| Metadata application profiles | Required workbench concept; no canonical persisted constraint profile established here | Project artifact/profile contract required before claiming validation support |
| CSV | No current semantic round-trip contract established | Optional interchange adapter only; capability-gated |

A capability response should expose, at minimum, supported artifact kinds, profile IDs and versions, input/output media types, import/export modes, validation engines/rulesets, lossiness/round-trip guarantees and unsupported-construct behavior. The API returns explicit diagnostics for unsupported constructs. It must never silently discard axioms, relations, annotations, constraints, language tags or provenance.

The existing HCL → JSON IR → OWL Turtle + SHACL Turtle compiler is the verified starting point. Extending it to SKOS, SKOS-XL, arbitrary RDF import or metadata profiles requires separate implementation and fixtures.

## 8. Stage semantics and relationship constraints

The six stages are related but not interchangeable:

- Controlled vocabulary defines concept identity and lexical/definition metadata.
- Metadata application profile defines terms and their usage/obligation/value constraints.
- Taxonomy defines typed hierarchical organization; SKOS broader/narrower is not automatically OWL subclass.
- Thesaurus defines associative relations, lexical variants and typed external mappings. Exact, close, broad, narrow and related mappings remain distinct.
- Ontology defines formal classes, properties, axioms, namespaces/imports and governance; CBox, TBox and ABox have separate roles.
- Knowledge graph interfaces distinguish the schema graph from instance/evidence graphs. Syntology owns schema/release authority; existing graph owners retain instance/evidence storage and lifecycle.

Promoting a vocabulary concept to an OWL class is an explicit mapping/promotion operation with identity and provenance preserved; equal labels do not imply identity or equivalence.

## 9. API mapping to existing work

| Existing work | Contract responsibility |
|---|---|
| #895 Syntology management API | Extend existing API for project/artifact/revision/manifest/validation/release operations; do not create a parallel service |
| #896 ontology binding | Add project-release context and exact module membership validation while preserving ontology release ID/digest |
| `schemas/ontology` | Existing HCL compiler source and generated OWL/SHACL outputs; capability claims remain compiler-defined |
| UI #33–35 | Project overview, structured artifact editing, exact release selection and provenance; browser remains a thin client |
| Ontony | Extraction assertions and separate semantic change proposals; no canonical ID allocation or publication |
| GraphLab | Independent graph/ontology/mapping registries; optional compatibility record to the Syntology project release; no runtime dependency |

API operations should use existing Syntology routes, authorization, tenant context, identity and audit infrastructure. The precise route names and wire schemas are implementation work under #895; this proposal does not invent deployed endpoints.

## 10. Required contract tests

Before implementation is considered complete, add deterministic fixtures/tests for:

- manifest canonicalization and digest stability, including reordered object keys and semantically ordered arrays;
- artifact revision pinning and rejection of floating references;
- optimistic concurrency and conflicting project edits;
- project release atomicity and immutability;
- ontology module membership/digest validation in project-aware bindings;
- processing-run provenance containing both project and module release identities;
- DAG cycle rejection and transitive selective invalidation;
- unaffected sibling stages remaining current;
- historical validations/releases remaining readable after edits;
- explicit not-applicable rationale;
- capability negotiation and fail-closed unsupported constructs;
- taxonomy vs subclass, association vs mapping, and schema graph vs instance graph distinctions;
- compatibility with existing Supply Chain and IT Books bindings.

## 11. Non-goals and implementation boundary

This document defines the architecture contract, not the implementation. It does not claim that project manifests, project releases, project-aware bindings, dependency invalidation, SKOS profiles or capability discovery are already implemented.

Do not create a new Syntology service, UI-owned semantic IDs, a second production ontology registry in GraphLab, or a direct Ontony mutation path. Do not combine ontology publication with downstream graph/search/vector recalculation. Implement incrementally through #895/#896 and their tests, with UI #37 coordinating the workbench.
