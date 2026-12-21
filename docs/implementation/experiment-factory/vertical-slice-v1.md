# Experiment Factory vertical slice v1 — #936 reference implementation

**Issue:** #1133
**Grounding:** #1132 architecture-to-implementation gap assessment; #936 Synthetic Ingestion Benchmark v1
**Status:** Implemented and tested reference slice; #1131 remains an unapproved proposal. This is wired-path proof, not a claim that the full #936 semantic pipeline is complete.
**Date:** 2026-12-21

## What this slice proves

The slice executes the existing Synflux local-real-demo workflow path over the frozen #936 synthetic fixture and
proves the Factory loop without adding a second workflow engine, artifact store, provenance authority or evaluator
service:

```text
experiment-v1.json (pins + variants + deferred stages)
  -> FixtureSourceWorkflow (existing durable workflow/leases)
  -> acquire -> extract -> chunk -> persist (existing stage seams)
  -> immutable ContentStore artifacts + StageObservation records
  -> ExperimentRunManifest linked to IngestionRun/Operation/Workflow/ProcessingRun
  -> frozen-gold structural/chunk evaluation adapter
  -> variant substitution (SemanticChunkStage -> SentenceChunkStage)
  -> interrupted-run recovery via existing durable workflow path
```

The run manifest separates **requested** definition/component pins from **observed** stage outcomes, artifacts,
links, evaluation and deviations. Non-success outcomes are explicit (`SUCCEEDED`, `PARTIAL`, `ABSTAINED`,
`REJECTED`, `SKIPPED`, `FAILED`, `CANCELLED`), and unwired #936 stages remain `SKIPPED`/`NOT_RUN` with reasons
and owner issues rather than being scored as passes.

## Proof map

| Step | Implemented mechanism | Evidence in test |
|---|---|---|
| 1. Define | `ExperimentDefinitionLoader` loads/validates the versioned pinned definition (`experiment-v1.json`): fixture/gold SHA-256, ontology release/digest, regex policy, component pins, variants, deferred stages. Rejects tampered pins and unsafe graph/capture/hosted/training/sealed policy. | `definitionPinsFailClosedOnTamperedHash` |
| 1b. Bind ontology | `OntologyBindingStage` resolves the authoritative Syntology binding before semantic stages, verifies it matches the pinned ontology definition, writes a stage artifact through `ContentStore`, and records exact binding identity/revision/provenance in the run manifest. | `SyntologyBindingSynfluxIntegrationTest`; reference test asserts `manifest.observed().ontologyBinding()` |
| 1c. Extract/type mentions | `MentionExtractionStage` consumes persisted real `ExtractionResultRow` outputs from the existing `ExtractionConsumer`/`RegexExtractorAdapter` path, validates extraction/typing shape and exact source-version/generation identity, preserves mention ID, surface, proposed type, offsets, context and chunk provenance, and writes input/output artifacts plus `manifest.observed().mentionExtraction()`. | `MentionExtractionStageTest`; reference/recovery/variant Factory tests run real `ExtractionConsumer` + `RegexExtractorAdapter`; `SyntologyBindingSynfluxIntegrationTest` |
| 1d. Resolve candidates | `CanonicalResolutionStage` consumes validated typed candidates (with source evidence for real upstream outputs) plus the resolved ontology-binding identity and a catalog pinned to that exact ontology release/digest, calls the existing `DeterministicEntityResolver`, records explicit `RESOLVED`/`UNRESOLVED`/`AMBIGUOUS`/`REJECTED` outcomes, and writes input/output artifacts plus manifest evidence. | `CanonicalResolutionStageTest`; `MentionExtractionStageTest`; `SyntologyBindingSynfluxIntegrationTest`; reference test asserts `manifest.observed().canonicalResolution()` |
| 2. Execute | Real `FixtureSourceWorkflow` composes existing `AcquireStage`, `ExtractionStage`, `SemanticChunkStage`, `PersistStage`; no alternate runner. Extraction stage receives the frozen canonical synthetic payload at the existing extraction seam. | `referenceVariantExecutesObservesEvaluatesPersistsAndRecordsManifest` |
| 3. Observe | `ObservedPipelineStage` and recording stage wrappers write input/output payloads through existing `ContentStore` via `StageArtifactRecorder`; reads verify tenant/digest and round-trip bytes. `ChunkArtifactCodec` provides inspectable chunk artifact JSON. | Reference test asserts artifact digest on every observed output; failure test reads input artifact bytes. |
| 4. Record | `ExperimentRunManifest` records requested pins vs observed execution, seven-value outcomes, artifact references, ProcessingRun/Operation/Workflow/IngestionRun identifiers, evaluation and deviations. `ExperimentEvidenceWriter` writes new `run-manifest.json`/`evaluation-report.json` without overwriting. | Reference/recovery tests assert linked IDs and auxiliary writes; `outcomeTaxonomyPreservesFailedStageEvidenceAndDeferredSkips` covers failure preservation. |
| 5. Evaluate | `SyntheticIngestionEvaluator` adapts the frozen #936 gold manifest and observed chunk artifact: 14/14 section paths matched, heading levels and offsets validated. Report remains `PARTIAL` because deferred stages are explicit; no mention/typing/evidence scoring is redefined here. | Reference test asserts `gold_chunk_count=14`, `matched_section_path_count=14`, structural status `PASS`, overall manifest `PARTIAL`. |
| 6. Substitute | Two variants use the same `PipelineStage<ParsedDocument, ChunkedDocument>/v1` contract: base `SemanticChunkStage` (`semantic-benchmark`) and alternate `SentenceChunkStage(400,1)`. Definition digest and non-chunk component pins stay identical; downstream `PersistStage` still completes. | `substituteChunkImplementationKeepsExperimentContractAndDownstreamContract` |
| 7. Recover | Injected crash after durable `ACQUIRE` checkpoint; new workflow instance calls `recoverPending()` using existing leases/steps; `ACQUIRE` is not re-executed, the same workflow/run/operation completes, ProcessingRun link is preserved, and manifest records the interruption deviation. | `interruptedRunRecoversWithoutReacquiringAndPreservesManifestLinks` |

## Explicit deferred #936 stages

The existing local-real-demo wiring does not yet connect the full semantic pipeline. The definition pins these as
deferred, and manifests record them as `SKIPPED` with `NOT_RUN` diagnostics and owners instead of fabricating
results:

- `relation-extraction` — owner #992 (V6-A relation candidates remain `NOT_EVALUATED`; extraction/typing outputs are
  now consumed by `mention-extraction` for canonical resolution)
- `ontology-validation`, `evidence-binding` — owner #634 (knowledge lifecycle/admission wiring)
- `graph-projection`, `retrieval` — owner #892 (downstream IT Books demonstration / isolated projection scope)

Existing #936 source, gold, SHA256SUMS, ontology pins and historical V6-A/V6-B results are unchanged. This slice
does not re-run or redefine the #936 mention benchmark.

## Files

Implemented in `java/synflux` for the first reference slice (no new module/service):

- `java/synflux/src/main/java/org/synanton/synflux/experiment/ExperimentDefinition.java`
- `ExperimentDefinitionLoader.java` (fail-closed pin/policy/gold validation)
- `ExperimentJson.java` (canonical snake-case JSON + SHA-256 helpers)
- `ExperimentOutcome.java`, `StageObservation.java`, `ArtifactReference.java`
- `StageArtifactRecorder.java` (existing `ContentStore` adapter, no new store)
- `ObservedPipelineStage.java` (stage decorator, no runner change)
- `ChunkArtifactCodec.java` (inspectable stage payload)
- `SyntheticIngestionEvaluator.java`, `EvaluationReport.java` (v0 structural/chunk gold adapter)
- `ExperimentRunManifest.java`, `ExperimentRunRecorder.java`, `ExperimentEvidenceWriter.java`
- `evaluation/experiment-factory/synthetic-ingestion-v1/experiment-v1.json` (versioned experiment definition)
- `java/synflux/src/test/java/org/synanton/synflux/lifecycle/ExperimentFactoryVerticalSliceTest.java`
- `java/synflux/src/main/java/org/synanton/synflux/experiment/OntologyBindingStage.java`
- `java/synflux/src/main/java/org/synanton/synflux/experiment/OntologyBindingObservation.java`
- `java/synflux/src/test/java/org/synanton/synflux/integration/SyntologyBindingSynfluxIntegrationTest.java`
- `java/synflux/src/main/java/org/synanton/synflux/experiment/CanonicalResolutionStage.java`
- `java/synflux/src/main/java/org/synanton/synflux/experiment/CanonicalResolutionInput.java`
- `java/synflux/src/main/java/org/synanton/synflux/experiment/CanonicalResolutionReport.java`
- `java/synflux/src/main/java/org/synanton/synflux/experiment/CanonicalResolutionObservation.java`
- `java/synflux/src/main/java/org/synanton/synflux/experiment/CanonicalCatalogPin.java`
- `java/synflux/src/main/java/org/synanton/synflux/experiment/TypedMentionCandidate.java`
- `java/synflux/src/test/java/org/synanton/synflux/lifecycle/CanonicalResolutionStageTest.java`
- `java/synflux/src/main/java/org/synanton/synflux/experiment/MentionExtractionStage.java`
- `java/synflux/src/main/java/org/synanton/synflux/experiment/MentionExtractionRequest.java`
- `java/synflux/src/main/java/org/synanton/synflux/experiment/MentionExtractionReport.java`
- `java/synflux/src/main/java/org/synanton/synflux/experiment/MentionExtractionObservation.java`
- `java/synflux/src/test/java/org/synanton/synflux/lifecycle/MentionExtractionStageTest.java`

Run the proof:

```bash
./gradlew :java:synflux:test \
  --tests 'org.synanton.synflux.lifecycle.ExperimentFactoryVerticalSliceTest' \
  --console=plain
```

The test uses the existing Testcontainers Cassandra fixture, `FileSystemContentStore` and the frozen
`fixtures/scep/synthetic.pb` payload; it does not start model inference, external CI runners, graph writes or
diagnostic capture.

## Boundaries and next decisions

- **No duplicate platform:** no workflow engine, event bus, artifact store, ontology/provenance authority or
  evaluation platform was added. The stage observer wraps existing `PipelineStage` implementations; storage is
  the existing `ContentStore`; recovery is the existing `FixtureSourceWorkflow`/lease path.
- **Security:** #830 E-04b remains `UNKNOWN — ACCESS / EVIDENCE GAP`; diagnostic capture stays disabled. No
  production graph writes, model/hosted calls, training or sealed data were used.
- **Scope honesty:** this proves the Factory mechanics on the wired #936 path plus real deterministic mention
  extraction/typing output consumption into canonical resolution. Relation extraction remains deferred under #992;
  ontology validation and evidence binding remain `SKIPPED`/`NOT_RUN` under #634. Turning the test harness into a
  live local-real-demo/Compose runner with an authorized execution evidence packet remains a separate bounded
  increment under #859.
- **Next increment:** close deferred-stage wiring in the existing work owners first; only after the full #936
  pipeline evidence exists should the Platform decide which Factory contracts need to become general
  capabilities.
