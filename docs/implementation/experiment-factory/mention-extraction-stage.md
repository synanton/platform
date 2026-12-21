# Experiment Factory mention-extraction/typing bridge stage

- **Status:** Implemented and locally verified
- **Date:** 2026-12-21
- **Tracking:** #992 (mention extraction/typing integration gap), #936 Synthetic Ingestion Benchmark
- **Builds on:** existing `ExtractionConsumer` + `RegexExtractorAdapter` and PR #1142 canonical-resolution stage

## Objective

Connect the actual upstream mention extraction and typing outputs already produced by the existing
`ExtractionConsumer` / `RegexExtractorAdapter` path to the existing deterministic canonical resolver, without
introducing a second workflow, extraction engine, or resolution engine.

## Implementation

- `MentionExtractionStage` is a thin `PipelineStage<MentionExtractionRequest, MentionExtractionReport>` adapter.
- `MentionExtractionRequest` pins tenant, content reference, source version, exact extraction generation, and
  expected chunk count.
- The stage reads persisted `ExtractionResultRow` rows through the existing `IngestionCacheClient`, validates:
  - tenant/content-reference/source-version/extraction-generation equality with the pinned request;
  - non-empty persisted results, unique non-negative chunk ordinals, and complete coverage of the expected chunks;
  - valid `entities_json` and `PreEntity` shape (`mentionId`, `surfaceForm`, `proposedType`, offsets, context);
  - unique `mentionId` across all chunks.
- It emits `TypedMentionCandidate` records preserving mention ID, surface form, proposed type, source content
  reference, source version, chunk ordinal, character offsets, context, and extraction generation, plus per-chunk
  extraction provenance (`extractedAt`, prompt/schema/gateway fields as persisted).
- `MentionExtractionReport` is stored as an immutable artifact through `StageArtifactRecorder`/`ContentStore`, and
  `MentionExtractionObservation` is recorded in `ExperimentRunManifest.Observed` as `mentionExtraction`.
- `CanonicalResolutionStage` consumes the emitted typed candidates with `upstreamMentionExtractionStatus=CONSUMED`
  and requires complete source evidence for each candidate; resolution results preserve that evidence per candidate
  and in the manifest.

## Failure, retry and idempotency behavior

Fail-closed cases include missing persisted results, partial chunk coverage, malformed entities JSON, blank
`mentionId`/`surfaceForm`/`proposedType`/context, invalid offsets, duplicate `mentionId`, duplicate chunk ordinals,
and source-version or extraction-generation mismatch. Failures record a `FAILED` stage observation, no output artifact, and clear stale
`mentionExtraction`/`canonicalResolution` manifest evidence; no ontology fallback occurs.

Repeated execution over the same pinned extraction results produces identical reports and content-addressed input/
output artifact references. Existing `ExtractionConsumer` retry/provider/ontology pinning tests remain unchanged.

## Honest boundaries

- Consumes real extraction/typing outputs from the existing deterministic regex consumer; does not claim V6-A
  acceptance or authorize a new V6-A run.
- Relation extraction remains deferred under #992; ontology validation and evidence binding remain
  `SKIPPED`/`NOT_RUN` under #634.
- No graph writes, promotion, retrieval, model/hosted inference, GPU execution, or capture.
- No frozen source, gold, ontology, scoring, or historical benchmark artifacts changed.

## Verification

- `MentionExtractionStageTest` covers real `RegexExtractorAdapter` output consumption with source evidence,
  incompatible typed candidate rejection through the existing canonical resolver, missing/malformed/mismatched/
  duplicate failures, stable retry artifacts, and stale-evidence clearing.
- `ExperimentFactoryVerticalSliceTest` runs real `ExtractionConsumer` + `RegexExtractorAdapter` outputs through
  `MentionExtractionStage` into `CanonicalResolutionStage` in reference, substitution, and recovery paths.
- `SyntologyBindingSynfluxIntegrationTest` exercises real Syntology workspace binding + real regex extraction +
  mention stage + canonical resolution in one manifest.
