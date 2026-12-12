---
title: "SKOS, Thesaurus Interoperability and Validation Profile"
status: "proposed"
last_reviewed: "2026-12-12"
---

# SKOS, Thesaurus Interoperability and Validation Profile

**Owner:** Syntology / Platform Architecture  
**Related:** [Ontology Pipeline Project and Release Contract](./ontology-pipeline-project-contract.md), [Platform #1079](https://github.com/synanton/platform/issues/1079), [UI #37](https://github.com/synanton/ui/issues/37), [GraphLab #51](https://github.com/synanton/graphlab/issues/51)

## 1. Purpose and decision

Evaluate the public project [Intentional Arrangement SKOS](https://github.com/jesstalisman-ia/intentional-arrangement-skos) as a reference for SKOS vocabulary, taxonomy and thesaurus authoring inside Synanton's Ontology Workbench.

**Recommendation:** adopt its standards-oriented capabilities and interaction patterns as design inputs. Do not adopt it as a Synanton product, canonical registry, runtime dependency, embedded codebase or alternative publishing path.

All SKOS artifacts remain members of the single versioned Ontology Pipeline Project defined in the project/release contract. They are internally versioned project artifacts, not independently published products.

The repository is useful as a capability reference for:
- concept identity and multilingual lexical labels;
- preferred, alternative and hidden labels;
- definitions, scope notes and editorial history;
- concept schemes and explicitly typed hierarchy;
- associative thesaurus relations and collections;
- reviewed cross-scheme mappings;
- source/provenance metadata and SKOS-XL;
- SHACL and qSKOS-inspired validation;
- RDF conversion, import/export and API/MCP interaction patterns.

This assessment does not assert that these features are currently implemented or supported by Syntology.

## 2. Semantic model and invariants

### 2.1 Concepts and labels

Keep concept identity distinct from lexical labels. A concept may have one preferred label per language, alternative labels and (where the selected profile supports them) hidden labels. Definitions, scope notes, editorial notes and source references attach to the concept or label with explicit language and provenance.

A lexical match is not proof of concept identity or equivalence. Duplicate detection should produce a reviewable diagnostic, not silently merge identifiers.

### 2.2 Hierarchy semantics

Do not represent every parent-child relation as one generic edge. Preserve the distinction between:
- generic broader/narrower (skos:broader / skos:narrower);
- partitive hierarchy (part/whole);
- instantial hierarchy (instance/class);
- ontology subclass (rdfs:subClassOf);
- organizational or display containment, which may have no SKOS/OWL entailment.

Where the internal model distinguishes generic, partitive and instantial broader relations, retain that typing through serialization or report any lossy mapping explicitly. Do not infer rdfs:subClassOf from skos:broader.

### 2.3 Collections

SKOS Collections and OrderedCollections are grouping constructs, not concept hierarchy. A collection membership must not create broader/narrower or subclass semantics. UI may use collections for editorial groupings, curated lists and navigation.

### 2.4 Associative relations

skos:related expresses associative relatedness, not equivalence and not hierarchy. Validate its symmetry and disjointness constraints according to the selected SKOS profile. Do not conflate it with mapping predicates or observed domain relationships in an instance/evidence graph.

### 2.5 Cross-scheme mappings

Preserve the distinct SKOS mapping predicates:
- skos:exactMatch
- skos:closeMatch
- skos:broadMatch
- skos:narrowMatch
- skos:relatedMatch

A mapping is a governed semantic assertion. It should carry, where available:
- subject and object concept identifiers and scheme/version;
- mapping predicate and direction;
- author/agent and timestamp;
- source and evidence supporting the decision;
- method/tool and mapping-set revision;
- justification, confidence or review note as explicitly typed fields;
- review/approval state and supersession history.

Matching labels alone must never create exactMatch. exactMatch is stronger than lexical similarity and must be justified by semantic evidence. A missing justification should remain visible as incomplete provenance rather than being filled with a generic success value.

Evaluate SSSOM as a mapping exchange format. Do not claim full SSSOM conformance until the required mapping provenance fields and round-trip tests are implemented. The reference implementation's current export behavior and roadmap indicate that some justification/provenance details may be incomplete; verify each field against the selected SSSOM version before claiming compatibility.

## 3. Provenance and rights

Preserve provenance at the level where it applies:
- source documents and source revisions;
- concepts and labels;
- mapping assertions;
- imported vocabularies and transformation activities;
- model-generated candidate proposals.

Evaluate PROV-O, Dublin Core Terms, FOAF agent references and SKOS-XL as standards mappings, but use Synanton's canonical source/run/actor provenance contracts as the system authority.

Record source rights separately from provenance. A source URL does not imply permission to retain, index, display, process with a teacher model or export its content. Rights status and permitted operations must be explicit and enforced by the relevant Platform APIs.

SKOS-XL may be useful when labels need their own identity, language, provenance or lifecycle. It should be enabled only through an advertised profile and must not be silently flattened to plain SKOS labels if that would lose required identity or provenance.

## 4. Validation architecture

Validation must be layered and deterministic. The browser may provide immediate UX hints, but Syntology's server-side validation is authoritative.

1. **Artifact validation:** syntax, identifiers, language tags, required fields, referential integrity, duplicate identifiers and serialization/profile conformance.
2. **Semantic validation:** SKOS integrity conditions, hierarchy cycles, invalid relation combinations, collection constraints, mapping predicate rules and profile-specific requirements.
3. **Project validation:** cross-artifact references, scheme membership, mapping endpoints, source/provenance/rights completeness, dependency freshness and consistency with ontology modules.
4. **Release validation:** validation of the exact immutable project manifest and all pinned artifact revisions; no mutable client state may affect the result.

SHACL is a useful declarative validation mechanism, but SHACL conformance is not proof that a concept definition or mapping is semantically correct. Human review remains necessary for meaning, scope and equivalence decisions.

The reference project has distinct browser JavaScript and Python API validation/conversion paths. Synanton must avoid the same risk of divergent validators: establish one authoritative server implementation and a shared conformance fixture suite for any client-side pre-validation. Every diagnostic should include a stable code, severity, affected artifact/identifier, path or relation, explanation and actionable remediation.

Validation profiles and shape versions must be pinned in validation records and project releases. Unsupported constructs must fail closed with explicit diagnostics or be preserved as opaque content under a declared policy; never silently drop them.

## 5. Import, export and capability discovery

Syntology must advertise supported profiles, serializations and operations for the selected project/runtime. Do not infer support from a file extension or from the fact that a format is a standard.

Candidate formats for explicit capability evaluation:
- RDF Turtle;
- RDF/XML only if required by consumers;
- N-Triples;
- JSON-LD;
- SKOS-XL;
- SSSOM TSV for mappings;
- CSV as a documented tabular export, with loss characteristics stated.

For every supported import/export pair, test:
- stable concept and scheme identifiers;
- multilingual labels and language tags;
- definitions and scope notes;
- hierarchy and associative relation types;
- collection membership/order;
- mapping predicates and mapping provenance;
- source and agent provenance;
- deprecated concepts and successor references;
- unsupported extension handling;
- deterministic serialization and digest behavior.

Round-trip tests must compare semantic content, not only byte equality. If a serialization cannot represent a required internal distinction, the API must report the loss or reject the operation according to the import/export policy.

## 6. API and agent boundary

The reference project's REST and MCP interfaces are useful interaction patterns, but Synanton operations must be project-aware, permission-checked and revision-pinned. Suggested future read/validation/proposal operations include:
- get_project_context
- get_artifact
- get_project_profile
- validate_artifact
- validate_project
- compare_revisions
- propose_concept_change
- propose_mapping

These are conceptual operations, not claims about existing endpoint names.

Agents should initially be read/inspect/validate/propose only. A proposal must pin the base ProjectRelease/project digest and target artifact revision, include evidence and model/run provenance, and be immutable once submitted. Authorized humans review it. Syntology performs deterministic validation and controls canonical identity, mutation and publication. Neither MCP nor any agent may bypass Platform authorization or write directly to a graph store.

## 7. Fit across Synanton repositories

| Repository | Appropriate use | Explicit boundary |
|---|---|---|
| synanton/platform / Syntology | Canonical SKOS artifact contracts, profiles, server validation, provenance, revisions, project releases and public APIs | No parallel ontology service or direct graph-store publishing path |
| synanton/ui | Concept tree/forms, multilingual labels, hierarchy editor, collections, mapping workbench, diagnostics and revision diffs | UI is not the semantic authority; graph canvas is supplementary |
| synanton/ontony | Evidence-backed candidate terms/concepts/relations and change proposals | No canonical ID allocation, direct mutation, automatic promotion or publication |
| synanton/graphlab | Experimental mapping/projection visualization, comparison and RDF interchange experiments | Local registry remains research-only; no Platform runtime dependency |

The six workbench stages remain one packaged project lifecycle. Vocabulary, taxonomy and thesaurus are project artifacts and must not become separately published pipeline products.

## 8. UI patterns to adapt from Intentional Arrangement SKOS

Useful patterns to evaluate in the Workbench:
- concept tree with stable identifiers and clear selection state;
- structured concept/label forms rather than graph-only editing;
- multilingual label management and definition/scope-note panels;
- explicit relation type selection and relation inspectors;
- separate collections and hierarchy views;
- crosswalk/mapping table with predicate, evidence and review state;
- validation panel grouping errors, warnings and informational diagnostics;
- RDF preview/export with explicit capability and loss information;
- glossary/proposal inbox separating candidate terms from approved concepts.

Synanton must add project/revision context, multi-user authorization, concurrent editing behavior, audit history, server-derived validation, immutable releases, rights enforcement and explicit stale dependency indicators.

Do not copy the reference repository's implementation, source code, book text, visual assets or sample project data.

## 9. License and reuse warning

The reference repository's published license is a custom employee-threshold arrangement rather than an unmodified OSI-approved open-source license. Its stated terms distinguish organizations below and above a 75-employee threshold and may require a separate enterprise license. Public repository visibility does not grant unrestricted reuse.

Before copying, forking, embedding, distributing or creating derivative works from its code, obtain legal review of the exact current license and organizational applicability. This document recommends standards and product-pattern analysis only; it does not authorize code reuse. Re-check the license at the time any reuse is proposed.

## 10. Implementation sequence and gates

1. Confirm the SKOS/SKOS-XL/SHACL profile that Syntology can actually support; publish a capability matrix.
2. Define versioned vocabulary, concept-scheme, collection, mapping and provenance artifact contracts within the project manifest.
3. Implement server-side validation profiles and stable diagnostics.
4. Add deterministic fixtures for hierarchy vs association vs mapping vs subclass vs instance assertions.
5. Implement loss-aware RDF and SSSOM import/export only for advertised capabilities.
6. Add UI editing and review flows against the public Platform API.
7. Add Ontony proposal adapter only after independent semantic-quality gates pass; keep candidates human-reviewed.
8. Add GraphLab interoperability only through explicit versioned exports/imports, without runtime coupling.

No stage is complete until contract tests, authorization tests, provenance/revision tests and representative round-trip fixtures pass. Do not represent a reference capability as implemented merely because it appears in the external tool.
