---
title: "Syntology Project Manifest Compatibility and Migration Assessment"
status: "current-assessment"
last_reviewed: "2026-12-20"
---

# Syntology Project Manifest Compatibility and Migration Assessment

**Baseline:** `8128b6757c3f6430c605e70438149fbb4332ddd2` (merged #1126 deterministic binding resolver)
**Related:** [#1128](https://github.com/synanton/platform/issues/1128), [#1079](https://github.com/synanton/platform/issues/1079), [#895](https://github.com/synanton/platform/issues/895), [#896](https://github.com/synanton/platform/issues/896), [#832](https://github.com/synanton/platform/issues/832)

## 1. Purpose and baseline

This assessment describes current-main compatibility surfaces after the merged project/ontology lifecycle, publication, binding-persistence, and resolver increments. It replaces the pre-#895/#896 assessment that correctly reported those capabilities absent at its earlier baseline. It records behavior verified in code and tests; it does not authorize schema/API/runtime changes beyond the bounded #1128 fixture increment.

No production migration, storage table, REST route, activation/default-pointer behavior, or Synflux runtime integration is added by the #1128 documentation/fixture work.

## 2. Implemented lifecycle and contract foundations

| Contract | Current implementation | Compatibility consequence |
|---|---|---|
| Project manifest v1 | `domain/model/project/ProjectManifest.java`, `ProjectManifestDigest`, `ProjectManifestValidator` | Manifest schema remains closed v1; RFC 8785 canonical JSON with `sha256:` digest, top-level `manifest_digest` excluded. Existing manifests and digests are unchanged. |
| Project revisions/releases | `ProjectService`, `ProjectValidationService`, `ProjectReleaseService`, `ProjectRevision`, `ProjectRelease`, JDBC V7/V8 | Immutable exact snapshots, CAS head, manifest/release digest pinning, validation evidence, eligibility and immutable releases are implemented. Project creation/inspect/revision/validation/release routes exist in `ProjectController` and the hand-maintained Syntology OpenAPI source. |
| Project artifacts | `ProjectArtifact`, `ProjectService.createArtifact`, `ProjectArtifactVerifier`, V7 `project_artifacts` | Artifact bytes are immutable and content-addressed by exact `artifact_id@revision` with `sha256:` content digest. Registration remains content-addressed; pinning/validation verifies exact stored bytes/descriptors. |
| Semantic artifact contracts | `SemanticArtifactContractValidator`, `docs/architecture/syntology/semantic-artifact-contracts.md` | Optional validation for five explicitly versioned profiles only; legacy/null/unknown profiles remain opaque. No SKOS/RDF/SSSOM runtime or storage model is introduced. |
| Ontology lifecycle | #1095 import, #1096 persisted draft validation, #1121 immutable publication, `OntologyCatalogController`, `OntologyService`, V9–V11 | Draft/import/validation/publication/export lifecycle is implemented; immutable ontology release identity and legacy `OntologyVersion` digest semantics remain unchanged. |
| Binding contract/persistence/resolver | #1124 contract, #1125 V12 binding heads/revisions/audit, #1126 deterministic resolver, `OntologyBindingService`, `OntologyBindingResolver` | Tenant/owner-scoped persistent `WORKSPACE_DEFAULT` bindings, CAS revisions, revoke/reactivate, transactional audit, and side-effect-free deterministic resolution are implemented as application/domain capabilities. No binding management/resolution REST API or Synflux runtime integration is implemented yet. |
| Explicit process binding compatibility | `HttpSyntologyOntologyReleaseResolver`, `EXTRACTION_PROJECT_RELEASE_ID`, `ProjectReleaseBindingController`, `ExtractionGraphProperties` | Existing legacy process explicit setting still resolves the exact project module route and fails closed on missing/mismatched modules; active/default ontology resolution remains when it is unset. |
| Generation provenance | V42 Cassandra columns, `OntologyReleaseRef`, `QuarantineGeneration`, `ExtractionDocumentController` | Additive nullable `ontology_id`/`ontology_binding_source` and existing release/project-release fields record exact provenance; legacy rows remain null-readable with no backfill. |
| Schema compiler | #832 `SchemaCompiler` + artifact loader | Deterministic compiler artifact/digest path and golden IT Books v1 digest `ba9273832d7f4420852a0d7ae7eb2813c81387035a4fc84afc97e303fa277043` remain unchanged. |

## 3. Compatibility surfaces and consumers

| Consumer | Current contract/version | Required compatibility |
|---|---|---|
| Project management API (`ProjectController`) | Manifest v1, project/revision IDs, positive revisions, `sha256:` manifest/artifact digests, validation run/result digests | Existing project/revision/validation/release payload shapes and error codes remain stable; semantic validation adds diagnostics without changing manifest grammar. |
| Project artifact storage/verifier | Arbitrary media bytes with exact artifact revision/digest; semantic profile validation only when `profile_id` is one of the five recognized contracts | Existing artifacts with no profile or unrecognized profiles (for example `vocabulary-profile-v1` in existing fixtures) remain accepted as opaque bytes. |
| Ontology draft/publication clients | Existing catalog/draft/import/validation/publication routes, `OntologyVersion` releases, deterministic publication digests, V42 legacy-null provenance semantics | Existing ontology release IDs/digests and active Supply Chain/IT Books defaults remain unchanged; publication does not activate releases. |
| Extraction compiler (`SyntologyReleaseClient`/`SchemaCompiler`) | Exact release-by-ID lookup and raw 64-hex ontology release digest | Compiler contracts, artifact loading, and golden digest stay untouched. |
| Synflux legacy ontology-only path | Active ontology release resolution when no explicit project selection is configured | Must remain unchanged; no implicit migration to project releases or persistent bindings. |
| Synflux explicit project path (`EXTRACTION_PROJECT_RELEASE_ID`) | Internal exact project-release module route, `sha256:` project-release digest, ontology module identity/digest, V42 nullable provenance | Missing/mismatched module fails closed with no active fallback; existing runtime path continues to record project/ontology provenance and retries reuse persisted values. |
| Persistent binding resolver (`OntologyBindingResolver`) | Frozen binding contract v1, V12 binding revisions, deterministic precedence/redaction/explainable diagnostics | Application service only; callers must use exact immutable release/module resolution and never mutate historical provenance. No REST/runtime consumer exists yet. |
| Ingestion cache/Cassandra | Current CQL V42; additive nullable project/binding provenance columns | Existing rows and null semantics remain valid; no backfill or column removal is part of this increment. |

## 4. Capability status matrix

| Status | Capability |
|---|---|
| **Implemented** | Manifest v1 validation/digests, immutable project revisions/releases and CAS, artifact availability/digest verification, ontology draft/import/validation/publication, frozen binding contract with V12 persistence/audit and deterministic resolver, legacy explicit project-module resolution, V42 provenance fields, deterministic schema compiler, five explicit semantic fixture payload validators (taxonomy, thesaurus associations/collections, typed mappings, schema assertions, instance/evidence assertions). |
| **Partially implemented** | Persistent bindings exist as domain service/resolver without REST management/resolution API or Synflux runtime consumption; project-aware runtime provenance uses the legacy env-driven path; semantic validation is limited to explicit profile IDs and fixture-level JSON contracts; `ontology_module`/`graph_context` semantic profiles are synthetic contract fixtures, not compiler/graph runtime capabilities. |
| **Documented only** | Broad #1079 semantic-authoring artifact model, metadata-profile/SKOS-XL profile requirements, UI workbench mapping, GraphLab/Ontony interoperability boundaries, capability-discovery design beyond existing `OntologyService.getCapabilities`. |
| **Unsupported** | SKOS/SKOS-XL parsers/exporters, SSSOM import/export, general RDF/N-Triples/JSON-LD/CSV round-trip, full OWL 2 support, semantic-authoring REST APIs/UI, binding management/resolution REST APIs, activation/default-pointer mutations, Synflux persistent-binding runtime integration, Ontony candidate ingestion, GraphLab write-back. |

Current `OntologyService.getCapabilities()` continues to advertise `SKOS_SKOSXL=UNSUPPORTED`; existing draft/publication/import capabilities remain as implemented. This assessment does not claim semantic format support from fixture naming.

## 5. Migration impact and safe sequencing

1. **No destructive migration in #1128:** documentation, test resources, and semantic validation code only; no new SQL/CQL migration, table, route, or default-pointer operation.
2. **Existing data stays authoritative:** project revisions/releases, manifest digests, artifact content digests, ontology releases, and V42 provenance columns are not rewritten or backfilled. Semantic fixtures are test-only synthetic content.
3. **Opt-in semantic validation:** only recognized `profile_id` values are validated at project revision pinning/validation time; legacy/unknown-profile artifacts remain opaque, preserving existing callers/tests. A future profile validator change must be versioned and invalidates freshness through the semantic contract version in the validation fingerprint, not by rewriting releases.
4. **Legacy bindings remain unchanged:** ontology-only bindings with null project-release columns remain valid; explicit process `EXTRACTION_PROJECT_RELEASE_ID` behavior remains unchanged; no implicit migration to persistent `WORKSPACE_DEFAULT` binding is introduced.
5. **Safe future order:** (a) add a profile contract only with representative fixtures/negative tests and consumer justification; (b) add REST/runtime consumption only after a concrete consumer workflow and separate contract review; (c) activation/default-pointer operations remain separate; (d) schema/RDF/SKOS/SSSOM import/export requires separately reviewed profile/migration design and cannot silently replace opaque artifacts.
6. **Rollback caution:** dropping existing project/binding/ontology tables or Cassandra columns would be destructive history loss; future migrations require backup/forward-fix review. No migration change exists here.

## 6. Verification and regression suites

- Existing: `ProjectManifestDigestTest`, `ProjectManifestValidatorTest`, `ProjectLifecycleIntegrationTest`, `ProjectPostgresLifecycleIntegrationTest`, `OntologyImportIntegrationTest`, `OntologyDraftValidationIntegrationTest`, `OntologyDraftPublicationIntegrationTest`, `OntologyBindingLifecycleIntegrationTest`, `OntologyBindingResolverTest`, `OntologyBindingResolverIntegrationTest`, `MigrationParityTest`, `SyntologyIntegrationTest`, `OntologyReleaseControllerTest`, `ActiveOntologyVersionControllerTest`, `HttpSyntologyOntologyReleaseResolverTest`, `ExtractionConsumerTest`, `QuarantineStoreTest`, `ExtractionDocumentControllerTest`, `SchemaCompilerTest`/artifact-loader tests.
- Added by #1128: `SemanticArtifactContractValidatorTest` (positive/negative fixtures, kind/profile mismatch, malformed JSON, opaque profile compatibility, deterministic diagnostics), `SemanticArtifactContractIntegrationTest` (manifest/revision/release pinning, immutable release preservation after new artifact revision, tampered digest rejection, malformed semantic payload rejection with no state change, legacy opaque artifact compatibility).

## 7. Discovered gaps / separate future decisions

- No payload contract/validator for `controlled_vocabulary`, `metadata_profile`, or `concept_scheme` yet; these remain opaque by documented exclusion until profile requirements are settled.
- No semantic-authoring REST API/UI or binding management/resolution REST API; persistent resolver is domain-only and runtime provenance remains on the legacy explicit path.
- No SKOS/SKOS-XL/SSSOM/RDF/JSON-LD/CSV import/export or round-trip capability.
- Project manifest stage-check/derived-output grammar remains unresolved and must not be accepted by inference.
- Instance/evidence fixture uses the `graph_context` artifact kind as a synthetic contract boundary; it is not a claim that Syntology persists graph instances or replaces existing graph/evidence storage.
- Reference SKOS tool licensing/rights remain unresolved; no external code/data was copied.
