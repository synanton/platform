# Experiment Factory architecture-to-implementation gap assessment

- **Status:** Proposed assessment and bounded implementation plan; not an approved contract or implementation claim
- **Date:** 2026-12-20
- **Baseline:** Platform `main` at `5536c2d7` (2026-12-20)
- **Proposal reviewed:** [#1131 — Experiment Factory architecture proposal](https://github.com/synanton/platform/pull/1131) (open, proposed direction only)
- **Concrete acceptance target:** [#936 — Synthetic Ingestion Benchmark v1](https://github.com/synanton/platform/issues/936)
- **Related trackers:** [#859](https://github.com/synanton/platform/issues/859), [#394](https://github.com/synanton/platform/issues/394), [#634](https://github.com/synanton/platform/issues/634), [#892](https://github.com/synanton/platform/issues/892)

> **Historical baseline update (2026-12-20):** This assessment remains the inventory and plan baseline. Its
> bounded #936 wired-path implementation was delivered and tested in #1134 (`cf478cf2`); see
> [vertical-slice-v1.md](./vertical-slice-v1.md) and issue #1133. The deferred semantic stages and general Factory
> contracts listed here are still not implemented; this note does not convert the architecture proposal into an
> approved platform contract or claim full end-to-end semantic quality.

This is a grounded inventory and small plan for the first Factory-compatible execution, not another architecture
document. It treats [#1131](https://github.com/synanton/platform/pull/1131) as a proposal and makes no claim that
Experiment Factory, component contracts, or an experiment service are implemented.

**Security boundary:** [#830](https://github.com/synanton/platform/issues/830) remains open; E-04b
organization-managed runner/CI inventory remains `UNKNOWN — ACCESS / EVIDENCE GAP`. Keep diagnostic capture
disabled. This assessment and the #936 target are synthetic-only and do not enable capture, model calls, hosted
services, production graph writes, or access to frozen research artifacts.

## Bottom line

1. **Reuse the existing execution, persistence, provenance and identity authorities.** The Platform already has a
   stage seam (`PipelineStage`), an extraction-provider seam, immutable content storage, project artifact
   verification, processing-run records/provenance, durable Synflux workflow state, eventing contracts/outbox
   foundations, ontology/project release identity, and deterministic evaluation fixtures/scripts.
2. **Do not build a second workflow engine, artifact store, provenance model, eventing plane, ontology authority or
   evaluation service.** The genuinely missing pieces are thin experiment-level definitions and manifests, a
   stage-observation/artifact-reference adapter, explicit outcome aggregation, and a small evaluator/report
   adapter over the existing #936 fixture and scripts.
3. **Use #936 as the first bounded reference slice.** Run the existing local-real-demo ingestion path and existing
   deterministic components with a pinned experiment/run manifest, immutable stage observations, and
   stage-by-stage evaluation. Use existing Synflux workflow durability for recovery and existing `PipelineStage`/
   provider seams for substitution proof.
4. **Do not fake stages that are not wired.** Current #936 evidence shows resolution, ontology validation,
   evidence binding, graph projection and retrieval can be `NOT_RUN`/`UNSUPPORTED` in the existing path. Record
   those statuses explicitly and map their integration gaps to #634, #892 and #859; v0 does not get to claim
   those stages passed.
5. **No new Factory contracts are frozen by this assessment.** The first contract should be small enough to
   validate inside the #936 reference slice; generic orchestration, replay engines and cross-project templates
   remain deferred.

## Existing capability map

| Capability | Existing authority and code evidence | Reusable for Factory v0 | Gap / verdict | Existing owner |
|---|---|---|---|---|
| Component contracts and substitution | `java/synflux/.../pipeline/PipelineStage.java` is the typed `name()/apply(In, StageContext)` seam; `StageContext` carries tenant/job/usage/source-version context; `IngestionJobRunner` composes stages in-process. `ExtractionEngineAdapter` via `ExtractionProvider` and `ExtractionAdapterFactory` is a fail-closed provider seam (`regex`/`llm`). `ExtractionSchemaArtifact`/`SchemaCompiler` and Syntology `ProjectManifest`/`ProjectArtifact` validate pinned schema/project artifacts. Proto contracts exist for extraction and GPU planes. | Stage and provider seams, contract validators, canonical digest patterns, existing deterministic implementations. | **Adapter + small descriptor missing.** No versioned component descriptor declares input/output schema, config schema, determinism/reproducibility class, side effects/idempotency, outcome semantics, or artifact-emission requirements. Pipeline composition is code/config, not a pinned experiment resource. Do not replace the stage/provider seams with a new registry/SPI. | Unassigned; scope the minimal manifest descriptor to **#936** first slice |
| Artifact persistence and integrity | `ContentStore` (`put`, `get`, `exists`, reference registration/release, retention, legal hold; digest-checked immutable payloads with `(tenantId, digest)` idempotency) and implementations in `content-cache-api`, `content-cache-postgres` (tenant RLS/audit), `content-cache-grpc`, FileSystem/InMemory. Syntology `ProjectArtifact` is immutable content-addressed per-project storage; `ProjectArtifactVerifier` verifies artifact bytes, digests, descriptors and semantic profiles. | Existing immutable payload storage, tenant isolation, retention/reference semantics and project artifact validation. | **Adapter missing.** `ContentStore` has no experiment/stage manifest, list/query index or stage provenance model; `ProjectArtifact` is project/ontology-scoped, not a generic experiment store. Keep a manifest of content references + digests; do not add another artifact store or repurpose Syntology artifact kinds silently. | **#936** for reference artifact capture; **#634** for knowledge persistence semantics; **#892** for domain demo |
| Run identity, Processing Run and provenance | `annotations.ProcessingRun` (`ProcessingRunService`, `ProcessingRunController`, `annotations.processing_runs`) records producer/version, tenant, definition/version, scope, timestamps, `RUNNING/SUCCEEDED/FAILED`, error and resource JSON. `ingestion-cache.knowledge_processing_runs` (`KnowledgeProcessingRunRow`, CQL V12) records configuration/input/output JSON, error code/message and source-version IDs, and gates manifest visibility on `COMPLETED`. Chunk/source-version provenance, extraction `LlmProvenance`, gateway/extraction provenance and Syntology project/release/binding provenance already exist. | Existing ProcessingRun IDs, provenance records, source-version attribution and extraction/model provenance fields. | **Linkage and outcome taxonomy missing.** There are two ProcessingRun records with different scopes and no native experiment/stage/attempt identity, artifact references, or `PARTIAL/ABSTAINED/REJECTED/SKIPPED/CANCELLED` outcome model; transport/extraction success is not accepted-knowledge success. Add a thin experiment-run manifest that references existing ProcessingRun/Operation/Workflow IDs; do not replace or merge the existing authorities. | **#634** for processing/provenance extensions; **#936** for first-slice manifest links |
| Workflow coordination, recovery and eventing | `FixtureSourceWorkflow` implements durable `IngestionWorkflow:v1` with `DISCOVER`/`ACQUIRE`/`INGEST` steps, Cassandra `workflow_states`/`workflow_steps`/`workflow_leases`, lease renewal, failure retry and `WorkflowRecoveryScheduler` restart recovery. `EqualixScheduler` is an independent annotations participant. `eventing-contract` freezes envelopes/commands; `eventing-publisher`/`eventing-outbox` provide publication/outbox foundations. EWP-0 records that a generic `java/workflow-engine` does not exist and EWP-4 is not started. | Synflux durable workflow for the existing source path; existing eventing contract/outbox where publication is needed; existing failure/recovery tests. | **No generic experiment coordinator, and no need for one in v0.** `FixtureSourceWorkflow` is fixed to the ingestion path, not an arbitrary DAG; EWP-2 publication migrations/retry/ordering/lag remain and explicitly exclude workflow-engine work. For #936 use the existing ingestion path and observer; generic replay/retry/compensation belongs to the existing EWP-4/#859 integration track, not a parallel engine. | **#394** owns EWP-2 publication only; **#859** owns cross-plane integration reconciliation; EWP-4 remains deferred |
| Experiment, pipeline, ontology and model pinning | `ProjectManifest`/`ProjectArtifact` pin artifact revisions/digests, stages/dependencies, ontology module/release/digest and validation refs; `OntologyBindingResolver`/persistence (#896 closed) resolves immutable releases fail-closed; `ExtractionSchemaArtifact` pins ontology/release/IR/schema digests; `LlmProvenance` pins prompt/schema/gateway identity; `evaluation/it-books/synthetic-ingestion-v1` has frozen source/gold checksums and gold schema. | Existing release/binding/schema/model provenance and frozen fixture hashes; canonical JSON/digest helpers already exist in extraction compiler and Syntology. | **One composed experiment definition is missing.** Identity is spread across contracts and scripts; there is no single versioned experiment manifest that pins dataset/gold, pipeline, component implementations, ontology release, model/prompt state, evaluator and run policy. Compose references to existing identities; do not create another ontology/model authority. | **#936** for first experiment definition; reuse closed **#896** and existing contract owners |
| Evaluation and comparison | Frozen synthetic fixture/gold/schema/checksums under `evaluation/it-books/synthetic-ingestion-v1`; `tools/it-books-synthetic/validate_gold.py`; run protocol (`docs/implementation/it-books/synthetic-ingestion-run-protocol.md`), run manifests and historical run-v1..v6a3 reports/artifacts; script-based deterministic reporting in `evaluation/dev25/evaluation_reporting.py`, `offline_validation.py` and `extraction_contract.py`. | Deterministic gold validator, frozen fixture/gold, existing metric scripts and historical failure evidence; existing paired-report discipline. | **Uniform evaluation plan/result contract missing.** Evaluator identity, metric definitions, stage-level vs end-to-end reporting, denominators/unjudged/failure attribution and substitution comparison are script/fixture-specific rather than a versioned manifest/report. Add a thin adapter/schema over existing scripts for #936; do not build an evaluation service or let model judgments become gold. | **#936** for benchmark evaluation; **#892** for larger IT Books demo |
| Knowledge admission, graph, search and domain integration | Deterministic resolver (`DeterministicEntityResolver`), ontology validation, graph writer/commit/leases (`GraphWriter`, `GraphCommitConsumer`), Relix canonical graph/projections/query, Synquest search projection, #634 knowledge lifecycle/promotion/activation/read visibility, #845 closed source-lifecycle/compliance cascade, #896 closed ontology bindings. | Existing deterministic admission, lifecycle and projection authorities; existing diagnostic evidence showing which stages are wired. | **End-to-end wiring is incomplete, not a new authority gap.** Current #936 protocol and run-v6a3 evidence leave canonical resolution/ontology validation/evidence binding/graph/retrieval `NOT_RUN`/`DISABLED`; mention extraction/typing failures are tracked separately (#992). Record unsupported stages honestly; wire remaining integration under existing owners rather than making #936 a parallel pipeline. | **#634** lifecycle/provenance; **#859** six-layer integration gaps; **#892** IT Books two-book demo; **#992** extraction-quality follow-up |
| Capture and security boundary | #1109 fail-closed capture gate; repository/local/CI/homelab inventory and matrix in `docs/security/capture-environment-matrix.md`; #830 E-04b still access gap. | Existing synthetic-only isolated path, tenant isolation and disabled capture default. | **Keep disabled.** Do not treat repository workflow inspection as organization runner proof, and do not enable `LLM_EXTRACTION_CAPTURE_*` for #936 or Factory v0. | **#830** remains open; no capture scope unlocked |

## Existing-work reconciliation

| Tracker | Authority / current state | How the Factory assessment uses it | Do not do |
|---|---|---|---|
| **#859** Vertical Slice | Open six-layer integration tracker; P0 accepted and its P0-4 gap list is closed implementation scope; phases cover ontology, ingestion, extraction, graph, UI, search and demo. | Reuse its gap list and phase ownership for cross-layer wiring and non-regression evidence. #936 Factory work must compose with these phases, not create a parallel integration parent. | Do not reopen accepted P0 scope or add unrelated Factory framework work to #859 without an explicit amendment. |
| **#936** Synthetic Ingestion Benchmark v1 | Open benchmark tracker; frozen source/gold/protocol and historical runs; acceptance requires the existing ingestion path and stage-by-stage comparison. | This is the **first executable reference target**. Its protocol, fixture, gold, checksums and historical reports remain authoritative; add new versioned manifests/observers/evaluation adapters without editing frozen inputs or historical runs. | Do not create a second ingestion runner, change gold/ontology to make a run pass, mix synthetic results into real-book scores, or claim unwired stages passed. |
| **#394** EWP-2 reliable publication | Open publication-only tracker; outbox/broker foundation and two of three publisher migrations are landed; remaining ingestion-cache migration, retry policy, per-aggregate ordering and lag observability remain. Explicitly excludes consumers/inbox, workflow engine and platform integrations. | Reuse the frozen EWP-1 event contract and existing outbox where a Factory slice needs publication. For #936, use the existing local ingestion path; do not make generic workflow coordination a hidden #394 dependency. | Do not treat #394 as a workflow engine or experiment orchestrator; do not add a new event fabric. |
| **#634** Knowledge Operations Foundation | Open authority for knowledge processing, promotion, lifecycle, visibility, graph/search-related operations and provenance; its child issues track remaining lifecycle work. #845 lifecycle/compliance and #896 binding resolver are already closed contributions. | Route ProcessingRun/provenance, lifecycle/outcome extensions and admission/promotion semantics here. #936 links to these records rather than replacing them. | Do not create a second Processing Run schema, provenance store or lifecycle authority in Factory code. |
| **#892** IT Books Knowledge Engineering Demo | Open downstream two-book acceptance program using GPU runtime, immutable ontology release, resolution, graph and provenance. | Later demonstration and evaluation consumer of the same fixture/contracts; #936 v0 does not need to wait for the full two-book GPU demo. | Do not absorb #892 scope into #936, duplicate its evaluator/graph path, or alter its acceptance criteria. |
| **#1131** Experiment Factory proposal | Open architecture proposal; not approved contract or implementation claim. | Direction for concepts/outcome semantics/ownership; this assessment resolves the implementation-facing gaps before contract/implementation tickets. | Do not treat proposal checkboxes as approved platform contracts or start a broad new infrastructure program. |

## Small implementation plan: #936 reference slice

**Goal:** produce one reproducible, inspectable #936 run through the existing local-real-demo/Synflux path, with a
pinned experiment definition, a run manifest linking existing authorities, immutable stage observations, honest
outcome statuses, and stage/end-to-end evaluation. This is a thin adapter/schema change, not an experiment service.

### Work items

1. **Versioned experiment and evaluation definition (new, outside frozen fixture hashes).**
   Add a small JSON definition for the #936 reference experiment (new versioned path; do not alter
   `evaluation/it-books/synthetic-ingestion-v1/SHA256SUMS`, `source/`, `gold/` or historical results). Pin:
   fixture/source/gold SHA-256, ontology id/release/digest, `EXTRACTION_PROVIDER=regex`, graph disabled,
   pipeline/stage list, component identities/config pins, evaluator/version/metric definitions, run ID/authorization
   flags and output location. Validate missing/blank/mutable pins and digest mismatches fail closed, reusing
   existing canonical JSON/SHA-256 utilities where applicable.

2. **Stage observation and artifact-reference adapter over the existing path.**
   Keep the existing `POST /v1/sources` and ingestion-run path as the only runner. Add a small observer/adapter
   around the existing Synflux stage/workflow boundaries that records, per stage: stage identity, component
   identity/version, input/output schema identity, `ContentReference`/digest or repo artifact digest, timestamps,
   ProcessingRun/Operation/Workflow IDs where available, diagnostics, and outcome. Persist raw stage payloads
   through existing `ContentStore` (synthetic tenant, immutable digest, owner retention metadata); use existing
   repo checksums/frozen files for pinned inputs where appropriate. Do not add a second artifact store or query
   index; the run manifest is the index.

3. **Run manifest with explicit desired/observed separation.**
   Add a versioned JSON manifest for the slice using existing #936 run-manifest conventions as input, without
   rewriting historical manifests. Record requested definition/config versus observed execution; map run ID to
   existing ProcessingRun/Operation/Workflow identities; include component/config/model/prompt/schema/ontology
   provenance (`NOT_APPLICABLE` for regex where appropriate); list artifact references/digests and evaluation
   results; preserve deviations/errors/retries. Use the minimal outcomes vocabulary needed for the proposal:
   `SUCCEEDED`, `PARTIAL`, `ABSTAINED`, `REJECTED`, `SKIPPED`, `FAILED`, `CANCELLED`. Keep existing domain statuses
   and map them explicitly; never equate a successful HTTP/transport response with accepted knowledge.

4. **Evaluation adapter over existing deterministic assets.**
   Reuse `gold/manifest.json`, its schema, `tools/it-books-synthetic/validate_gold.py`, the frozen source/gold
   checksums and existing evaluation scripts/metric definitions. Produce stage-level comparisons and one
   end-to-end report with denominators, unjudged cases, false positives/negatives and stage-specific failure
   reasons. Record evaluator version/metric definition version and deterministic control/baseline link. Do not
   invoke a model for the deterministic #936 slice, do not treat model output as gold, and do not add a generic
   evaluation service. Stages not wired in the existing path are reported `NOT_RUN`/`UNSUPPORTED` with reasons.

5. **Substitution proof.**
   Use an existing seam (`PipelineStage<ParsedDocument, ChunkedDocument>` chunking seam or
   `ExtractionEngineAdapter` provider seam) to run two conformant implementations under the same pinned stage
   contract. Keep both implementations pinned in variant manifests; verify the downstream stage consumes the
   same output schema/admission contract and that downstream code/contracts do not change. Compare stage outputs
   and evaluation reports without modifying the deterministic baseline or production defaults. Record which
   stage is substituted and why; if no two production-conformant implementations exist for a seam, use a
   deterministic test double explicitly marked non-production and do not claim production interchangeability.

6. **Recovery and replay evidence within existing boundaries.**
   Reuse `FixtureSourceWorkflow` durable workflow state/leases and its recovery tests for restart/resume of the
   ingestion path; do not introduce a generic workflow engine. Add a bounded manifest-replay check that verifies
   content digests, reloads immutable references and re-runs the deterministic evaluator on preserved outputs;
   do not re-run model inference. Exercise retry/failure/partial-status handling and record declared determinism
   limits. Any generic multi-pipeline orchestration or cross-service replay remains out of scope for this slice.

### Acceptance evidence for the slice

- Experiment definition validates pins and rejects mutation/missing identity; frozen source/gold/SHA256SUMS and
  historical runs are unchanged.
- One complete run through the existing path produces a manifest with requested vs observed fields, linked
  ProcessingRun/Operation/Workflow identities, immutable stage artifact references/digests, and outcome statuses
  (including explicit `NOT_RUN`/`UNSUPPORTED` for unwired stages).
- Stage-level and end-to-end reports use the frozen gold and existing denominators; failure/abstention/partial
  outcomes remain distinguishable and no non-accepted candidate reaches governed graph knowledge.
- One stage is substituted while downstream contracts and results remain comparable; downstream code paths are
  unchanged except through the declared seam.
- Restart/resume and manifest replay checks pass within declared determinism limits; retries preserve stable
  event/run/ProcessingRun identities and idempotent effects.
- Focused tests exist for manifest pin failure, artifact digest mismatch, outcome mapping, substitution and
  failure/recovery; no capture, model/hosted call, production graph write or frozen-artifact edit occurs.

### Explicit non-goals / stop conditions

- No new workflow engine, event bus, artifact service, ontology registry, provenance authority, evaluation
  platform or component registry in this slice.
- Do not edit #936 frozen source/gold/scoring/history, #832/#895/#896 frozen contracts/artifacts, or any #634/#892
  acceptance evidence.
- If a required stage is not wired, mark it explicitly and route the gap to #634/#859/#892; do not fabricate a
  pass, bypass admission or silently substitute production behavior.
- No capture enablement (#830), no production/tenant data, no GPU/model or hosted inference for deterministic
  #936, no sealed/frozen research data, no production graph activation.

## Open proposal decisions resolved by this assessment

| Proposal §16 question | Recommendation grounded in current code |
|---|---|
| Where experiment definitions live | Versioned experiment/run manifest files in a new controlled path for v0 (outside frozen fixture checksum scope); no Platform experiment CRUD resource yet. Revisit only if a second consumer needs it. |
| Experiment run vs Processing Run identity | Keep separate: experiment `run_id` in the manifest references one or more existing ProcessingRun IDs (and Operation/Workflow IDs). Do not replace ProcessingRun or merge its two existing records as a prerequisite. |
| Artifact storage/query API reuse | Use existing `ContentStore` for immutable payloads and existing repo/frozen digests for pinned inputs; manifest is the queryable index. Do not repurpose `ProjectArtifact` for runtime outputs or build a new blob store; revisit Syntology project artifacts only for project-shaped inputs with explicit owner approval. |
| Schema/manifest canonicalization and signing | Reuse existing canonical JSON/SHA-256 patterns and fail-closed digest verification; no signing PKI in v0. |
| Component discovery/registration vs pinned references | Pin explicit implementation references/config in manifests for v0; reuse Spring bean/provider seams internally. No dynamic registry or marketplace. |
| Secrets/sensitive config in manifests | Manifest contains identities, digests, references and non-secret configuration only; no credentials/secrets. Capture disabled. |
| Evaluator trust and gold governance | Existing frozen #936 gold plus deterministic control; model-generated outputs never become gold. Record evaluator version/metric definitions and human adjudication separately. |
| Cancellation/partial/compensation across multi-stage runs | Preserve existing Synflux workflow/cancellation/recovery behavior for ingestion; record outcomes in manifest. Generic multi-pipeline compensation is deferred to the existing EWP-4/#859 track. |
| Which workflow capabilities are safe to depend on | Existing Synflux `IngestionWorkflow:v1` durable state/leases and existing stage/provider seams for #936. Do not depend on unfinished EWP-2 migrations or the non-existent EWP-4 engine for the first slice. |
