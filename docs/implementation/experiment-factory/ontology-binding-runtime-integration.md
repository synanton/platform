# Syntology → Synflux ontology-binding runtime integration

- **Status:** Implemented and verified on `main` baseline `0f3b8ef9` (includes #1140)
- **Date:** 2026-12-21
- **Issues:** #896 runtime integration; #1134 Experiment Factory execution/observation framework
- **Dependencies reused:** #1125 persistent binding revisions/audit, #1126 deterministic resolver and frozen precedence contract (#1124), #1123 exact release provenance/retry behavior, #1134 Factory vertical slice, #1140 consumer adapter resolution

## What this slice adds

The smallest complete connection between the Syntology binding authority and the existing Synflux processing path:

```text
Syntology persisted WORKSPACE_DEFAULT binding + immutable ProjectRelease/ontology module
  -> POST /api/v1/ontology-bindings/resolve (OntologyBindingResolver, fail-closed, redacted diagnostics)
  -> HttpSyntologyOntologyReleaseResolver (single Synflux resolution client; no second precedence resolver)
  -> Experiment Factory binding-resolve stage result + manifest ontologyBinding evidence
  -> ExtractionConsumer pins binding identity/revision on source_versions before extraction
  -> quarantine generation carries the same immutable identities/digests and binding revision
  -> retry reuses persisted source-version provenance even after the workspace default changes
```

No new binding resolver, ontology registry, workflow engine, provenance store, or artifact store was added.
The existing explicit `EXTRACTION_PROJECT_RELEASE_ID` path is sent as the legacy explicit selection to the
same resolver authority; legacy active default remains the lowest-precedence fallback only when no persistent
binding row exists.

## Scope mapping

1. **Resolve before semantic processing** — `ExtractionConsumer` resolves before `markExtractionStarted` and
   generation creation; the Factory records a `binding-resolve` stage before `acquire`/`extract`.
2. **Validate scope and exact identity** — Syntology validates tenant/workspace scope, exact ProjectRelease
   identity/digest, and exact ontology module identity/digest in the existing resolver.
3. **Pin identity/revision** — Cassandra V43 adds nullable `ontology_binding_id`,
   `ontology_binding_revision`, `ontology_binding_scope_type`, `ontology_binding_scope_key`, and
   `ontology_binding_contract_version` to `source_versions` and `quarantine_generations`.
4. **Persist provenance** — source-version binding and generation persist the five ontology/project
   dimensions plus binding identity/revision/scope/contract; `GenerationView` exposes them additively.
5. **Observe as Factory stage** — `OntologyBindingStage` writes input/output artifacts through the existing
   `ContentStore` adapter, records a `StageObservation`, and records `OntologyBindingObservation` in
   `ExperimentRunManifest.Observed`.
6. **Recover without silent rebinding** — retries read persisted source-version provenance first; a changed
   workspace default does not alter a partial run's pinned binding.
7. **Compatibility** — explicit project-release selection still resolves with
   `EXPLICIT_PROJECT_RELEASE`; absent persistent bindings still use `LEGACY_ACTIVE_DEFAULT`; existing
   artifact verification, evaluation, substitution, and recovery tests remain green.

## Failure behavior

| Scenario | Behavior |
|---|---|
| Valid workspace default | Exact project/ontology releases resolved and pinned with binding ID/revision/scope. |
| Explicit and legacy selections agree | Deterministic `EXPLICIT_RUN`; explicit overrides workspace default. |
| Explicit selections conflict | `BINDING_AMBIGUOUS` (409), no workspace or legacy fallback. |
| No persistent binding | Legacy active default behavior preserved. |
| Binding revoked | `BINDING_REVOKED` (409), fail closed, no legacy active fallback. |
| Missing target or digest mismatch | `BINDING_PROJECT_RELEASE_NOT_FOUND` / `BINDING_ONTOLOGY_MODULE_NOT_FOUND` / `BINDING_DIGEST_MISMATCH`, stable diagnostics, no fallback. |
| Foreign-tenant candidate | `REDACTED` / `UNAVAILABLE` / `CANDIDATE_UNAVAILABLE`; no foreign IDs/digests in response or Synflux error. |
| Binding changed after run starts | Historical generation/source-version provenance keeps original pinned binding. |
| Retry after partial execution | Reuses persisted original binding revision, not current workspace default. |
| Resolver unavailable | `ONTOLOGY_RELEASE_RESOLUTION_FAILED` recorded; no generation, no adapter call, no ontology substitution. |

## Acceptance evidence

- `java/syntology/.../OntologyBindingResolutionControllerIntegrationTest` — real resolver through HTTP:
  workspace resolution/no side effects, explicit agreement and ambiguity, revoked fail-closed, missing/digest
  diagnostics, cross-tenant redaction, legacy-only fallback.
- `java/synflux/.../integration/SyntologyBindingSynfluxIntegrationTest` — starts the real Syntology resolver
  context (H2 + real persistence) and drives the real Synflux `ExtractionConsumer` with Cassandra:
  - workspace binding resolves to exact ProjectRelease/ontology module;
  - generation and source-version provenance carry identical binding identity/revision and digests;
  - Experiment Factory manifest references the exact selection via stage artifact and `ontologyBinding`;
  - retry after partial execution preserves revision 1 after the workspace default moves to revision 2;
  - revoked binding fails closed without legacy fallback or generation;
  - foreign-tenant explicit selection is redacted with no identity leakage;
  - explicit project-release selection remains compatible and overrides workspace default.
- `ExtractionConsumerTest` — workspace/explicit provenance persistence, retry preservation, resolver
  unavailable fail-closed, legacy behavior.
- `ExperimentFactoryVerticalSliceTest` — existing artifact verification, evaluation, substitution, and
  interrupted-run recovery remain green with the new `binding-resolve` stage.
- `QuarantineStoreTest`, `SchemaInventoryTest`, `ExtractionDocumentControllerTest` — V43 round-trip, additive
  API fields, legacy-null compatibility, schema inventory.

## Boundaries preserved

- #888 (deployed demo journey) and #830 (capture governance) remain separate open operational/security gates.
- No new V6-A run was authorized or executed.
- No capture enablement, hosted model call, GPU load, production graph write, or frozen benchmark/source/gold
  mutation occurred.
- Ontony remains a replaceable interpretation provider behind the extraction/interpretation contract; it is
  not a dependency of this binding-resolution slice.
