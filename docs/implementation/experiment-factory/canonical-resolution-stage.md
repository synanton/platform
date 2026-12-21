# Experiment Factory canonical-resolution stage

- **Status:** Implemented and locally verified
- **Date:** 2026-12-21
- **Tracking:** #936 Synthetic Ingestion Benchmark under #634 knowledge-lifecycle ownership
- **Builds on:** #1134 Factory vertical slice and PR #1141 Syntology → Synflux runtime binding integration

## Objective

Wire the existing deterministic entity resolver into the Experiment Factory execution path without adding a second
resolver, ontology authority, artifact store, or workflow engine. The stage consumes typed mention candidates and
the exact ontology binding resolved by Syntology, validates the pinned release/digest, and records every
candidate's explicit resolution outcome in the Factory manifest.

## Implementation

- `CanonicalResolutionStage` is a thin `PipelineStage<CanonicalResolutionInput, CanonicalResolutionReport>` adapter
  over the existing `DeterministicEntityResolver`.
- `CanonicalResolutionInput` carries the authenticated tenant, the resolved `OntologyRelease` binding, the immutable
  `CanonicalCatalog`, a `CanonicalCatalogPin`, and typed mention candidates.
- `CanonicalCatalogPin` binds catalog version/digest to the exact ontology ID, release ID, and release digest.
- Outcomes are explicit per candidate:
  - `RESOLVED` — exact canonical label or alias with matching type;
  - `UNRESOLVED` — no exact match;
  - `AMBIGUOUS` — multiple plausible canonical targets;
  - `REJECTED` — type mismatch (`TYPE_MISMATCH` retained in per-candidate provenance).
- The stage writes immutable input and output payloads through the existing `ContentStore` adapter
  (`StageArtifactRecorder`), records a `StageObservation` (`SUCCEEDED` only when all candidates resolved, otherwise
  `PARTIAL`), and records `CanonicalResolutionObservation` in `ExperimentRunManifest.Observed`.
- Input artifact storage is inside the guarded execution path: a serialization/store failure records a `FAILED`
  observation with no input or output artifact and no canonical-resolution manifest evidence.
- A failed retry clears prior successful `canonicalResolution` manifest evidence so stale success cannot look like
  the final result; a successful retry replaces it.
- The definition declares `mention-extraction` after `persist` and `canonical-resolution` after it; the real
  upstream path passes `TypedMentionCandidate` source evidence and `upstreamMentionExtractionStatus=CONSUMED`.
  `ontology-validation` and `evidence-binding` remain deferred (`SKIPPED`/`NOT_RUN`).

## Fail-closed validation

The stage fails closed before resolution on:

- tenant mismatch between input, stage context, and persistent binding scope;
- missing, invalid, unknown, or revoked binding source/identity;
- binding ontology ID, release ID, or release digest mismatch against the pinned experiment ontology;
- catalog version or digest mismatch against the pin, or catalog pin mismatch against the binding;
- missing catalog/catalog pin;
- corrupt candidate input: null list/candidate, blank `mentionId`, `surfaceForm`, or `proposedType` (typed
  candidates require an explicit type; null/blank types cannot bypass type compatibility), duplicate `mentionId`.

No fallback to another ontology release, catalog, or resolver is performed.

## Honest boundaries

- Real upstream mention extraction and typing outputs are consumed from persisted `ExtractionResultRow` rows
  produced by the existing `ExtractionConsumer`/`RegexExtractorAdapter` path; relation extraction remains deferred
  under #992. Synthetic candidate unit inputs remain supported with `upstreamMentionExtractionStatus = NOT_RUN` and
  the synthetic diagnostic; real upstream inputs require complete source evidence and record `CONSUMED`.
- Ontology validation and evidence binding remain `SKIPPED`/`NOT_RUN` under #634.
- No graph writes, promotion, retrieval, model/hosted inference, GPU execution, or capture.
- No V6-A execution (including run6a5), and no frozen source, gold, ontology, scoring, or historical benchmark
  changes.

## Verification

- `CanonicalResolutionStageTest` covers exact canonical match, alias resolution, unresolved, ambiguous,
  type-mismatch rejection, wrong tenant, wrong ontology release, digest mismatch, revoked/invalid binding, catalog
  pin mismatch, corrupt candidates including null/blank types, input artifact store failure, failed-retry evidence
  clearing, retry artifact stability, manifest binding/outcome evidence, and compatibility for definitions without
  the stage.
- `SyntologyBindingSynfluxIntegrationTest` consumes the real Syntology-resolved workspace binding and records both
  `ontologyBinding` and `canonicalResolution` evidence in the same Factory manifest; revoked bindings fail before
  canonical resolution.
- `ExperimentFactoryVerticalSliceTest` keeps existing artifact verification, evaluation, substitution and recovery
  green with the new stage; manifest overall outcome remains `PARTIAL` because deferred stages stay explicit.

Commands:

```bash
./gradlew :java:synflux:test \
  --tests 'org.synanton.synflux.lifecycle.CanonicalResolutionStageTest' \
  --tests 'org.synanton.synflux.lifecycle.ExperimentFactoryVerticalSliceTest' \
  --tests 'org.synanton.synflux.integration.SyntologyBindingSynfluxIntegrationTest' \
  -PskipUi --no-configuration-cache --console=plain
```
