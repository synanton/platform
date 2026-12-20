# Synanton Platform

**Open-source systems research for enterprise knowledge and reliable business execution.**

Synanton explores how enterprise knowledge can be ingested, structured, secured, searched, reasoned over, and recalculated as a coherent system—not a collection of disconnected AI components.

The platform is developed through versioned designs, incremental implementations, runnable demos, contract tests, benchmarks, and security/failure tests. **Architecture approval is not implementation or production-readiness approval.**

- **Architecture:** [Platform Architecture 1.0](docs/architecture/synanton-platform-architecture-1.0.md) — capstone for Designs 1.22–1.34; implementation status is tracked in [§15](docs/architecture/synanton-platform-architecture-1.0.md#15-current-implementation-status).
- **OGCE decision:** [ADR-044](docs/architecture/decisions/adr-044-ontology-grounded-chunk-extraction.md) — Accepted (design), implementation pending; status mirrors ADR-044; see ADR-044 for transition criteria.
- **Implementation index:** [Architecture index](docs/architecture/INDEX.md) · [Documentation inventory](docs/DOCUMENTATION-INVENTORY.md)
- **License:** [Apache 2.0](LICENSE)

## Product focus and delivery status

**Platform is Synanton's main product and integration boundary.** Ontony and GraphLab are independent research projects; neither is currently a production runtime dependency. Books records the engineering knowledge but does not define implementation status.

The current strategic direction is to make Synanton a **factory for making factories**: define, compose, execute, compare and reproduce end-to-end experiments from replaceable components. A bounded reference slice is implemented and tested for the wired `acquire -> extract -> chunk -> persist` path on the controlled IT Books synthetic benchmark (#1134; see the [vertical-slice report](docs/implementation/experiment-factory/vertical-slice-v1.md)); the broader [Experiment Factory architecture](docs/architecture/experiment-factory-architecture.md) remains a proposal, not an approved general platform contract. The reference pipeline is:

1. Register and version a source with stable identity.
2. Extract structured content and validate canonical evidence coordinates.
3. Produce semantic chunks and evidence-bearing extraction candidates.
4. Validate ontology constraints and resolve entities/relations without silently discarding ambiguity.
5. Persist governed knowledge and graph projections with provenance and recoverable lifecycle semantics.
6. Expose authorized search/retrieval through the Platform API.
7. Demonstrate recalculation, failure recovery, tenant isolation, and repeatable acceptance tests.

This is the delivery target, not a claim that every step is complete. Existing demos and module implementations cover parts of this path; the architecture-level acceptance checklist still records cross-plane security, idempotency/recovery, compatibility CI, and a reproducible first vertical slice as open implementation criteria. Use the architecture status table and linked workstream evidence as the authority for each plane.

The immediate integration work is to assess the overlap and seams among [#859 six-layer vertical slice](https://github.com/synanton/platform/issues/859), [#936 synthetic ingestion benchmark v1](https://github.com/synanton/platform/issues/936), [#394 event publication](https://github.com/synanton/platform/issues/394), [#634 Knowledge Operations Foundation](https://github.com/synanton/platform/issues/634), and [#892 IT Books demo](https://github.com/synanton/platform/issues/892). Existing component follow-ups such as [#587 graph-storage contracts](https://github.com/synanton/platform/issues/587), [#538 GPU gateway routing](https://github.com/synanton/platform/issues/538), and [#556 retrieval fusion](https://github.com/synanton/platform/issues/556) remain scoped to their own capabilities.


## Architecture

Knowledge is treated as **derived state**. The platform separates ingestion, knowledge projections, query execution, and analytics behind explicit contracts.

```mermaid
flowchart LR
  Sources[Source systems] --> Ingest
  subgraph Ingestion
    Vault[Synvault<br/>content storage] --> Flux[Synflux<br/>acquire · extract · chunk · enrich]
    Extract[Structured extraction] --> Flux
  end
  Flux <-->|sentence chunks / pre-entities| VLLM
  Flux -->|pre-entities| Ontology
  Flux -->|candidate relations| Relix
  Ingest --> Knowledge
  subgraph Knowledge
    Quest[Synquest<br/>BM25 · vector retrieval]
    Relix[Relix<br/>graph reasoning]
    Ontology[Syntology<br/>ontology · SHACL]
    Annotations[Annotations<br/>provenance · dependencies]
  end
  Knowledge --> Planner[Query planner]
  Planner --> Gateway[Execution gateway<br/>synthesis · reranking]
  Gateway --> API[Synapt<br/>REST · gRPC · auth]
  API --> Clients[Applications · MCP clients]
  subgraph GPUPlane[GPU execution plane]
    GPU[gRPC model execution<br/>synanton.gpu.v1 · mTLS]
    VLLM[vLLM extraction<br/>Qwen3-4B · OpenAI-compatible]
  end
  Gateway <--> GPU
  API --> Analytics[Protected analytics boundary]
  Analytics --> Events[Events → facts → aggregates → reports]
```

The GPU execution plane is isolated from the CPU/control plane by a versioned gRPC contract, allowing model serving and GPU capacity to evolve independently. RAKG extraction uses a separate OpenAI-compatible vLLM endpoint in that plane during ingestion; candidate entities/relations flow back to Synflux and then to Syntology/Relix. This diagram is a conceptual view; individual components and end-to-end paths have different implementation status.

### Knowledge lifecycle and recalculation

```mermaid
flowchart TD
  Source[Source content] --> Extract[Extraction and semantic chunks]
  Extract --> Secure[Classification and representation policy]
  Secure --> Annotate[Annotations · provenance · dependencies]
  Annotate --> Derived[Derived knowledge]
  Derived --> Projections[Search · vector · graph projections]
  Projections --> Query[Query and applications]
  Query --> Boundary[Protected analytics boundary]
  Boundary --> Analytics[Events · facts · aggregates · reports]
  Change[Source, model, rule, dictionary or policy change] --> Resolve[Resolutor: impact analysis]
  Resolve --> Plan[Recalculation plan]
  Plan --> Execute[Equalix: controlled execution]
  Execute --> Derived
```

Changes to inputs or processing rules can invalidate derived knowledge and its projections. Resolutor plans dependency-aware recalculation; Equalix provides controlled execution. The goal is to recompute the smallest correct portion of state while preserving provenance and security.

## Experiment Factory direction

Synanton's proposed integration model is an **experiment factory built from replaceable black-box components**. It separates:

- **Component** — one implementation of a versioned capability.
- **Pipeline** — a versioned DAG that binds component inputs and outputs.
- **Experiment** — a pinned dataset, pipeline, variants and evaluation plan.
- **Run** — the actual execution, attempts, artifacts, metrics and deviations.

The Factory defines and evaluates experiments; it does not replace the existing workflow, Processing Run, provenance, ontology, model-runtime or graph authorities. Design 1.27 coordinates execution; Design 1.25 remains authoritative for knowledge processing runs and derived-state lifecycle; Design 1.30 owns the Platform model-execution contract. Ontony and GraphLab participate through replaceable adapters and remain independent projects.

The first reference workload is [#936 — Synthetic Ingestion Benchmark v1](https://github.com/synanton/platform/issues/936). Its pipeline should exercise source registration, structural extraction/evidence validation, semantic extraction, resolution, deterministic admission, graph construction, projections/retrieval and end-to-end evaluation. The initial proof is component substitution with unchanged downstream contracts—not a new workflow engine or a model-quality competition.

**Status:** architecture proposal with one tested reference slice. The bounded #936 wired-path proof (definition pins, stage artifacts/manifest, structural/chunk evaluation, chunker substitution and recovery) is implemented in #1134 (`docs/implementation/experiment-factory/vertical-slice-v1.md`); full semantic stages and general Factory contracts remain unimplemented/proposed. See #1132 for the gap assessment and #1133 for the vertical slice.

## Ontology research status

**Ontology status:** v0.3 merged; ADR-030–042 proposed; Phase 1 in progress. The [Domain Ontologies and Cross-Domain Semantic Mapping v0.3](docs/architecture/proposals/ontology-domain-mapping-v0.3.md) baseline is approved, not a finished specification or implementation claim. Proposal-local ONT-ADR-001–013 map to repository ADR-030–042; see the [ADR index](docs/architecture/decisions/INDEX.md).

The baseline separates a stable semantic core from replaceable mapping strategies. Experimental candidates are not canonical knowledge: only an explicit, audited promotion can create a governed mapping. The proposed cross-domain mapping subsystem is **not implemented**. Existing [Syntology ontology management](docs/architecture/syntology/ontology-management.md) and SHACL capabilities are distinct from this proposed subsystem.\n\nThe staged semantic workbench now has a proposed package contract: one versioned Ontology Pipeline Project, internally versioned artifacts, immutable project releases, exact project-plus-ontology-module run bindings, dependency-aware staleness, and explicit standards capability reporting. This is an architecture proposal, not an implementation claim; see the [Syntology project and release contract](docs/architecture/syntology/ontology-pipeline-project-contract.md) and [Syntology index](docs/architecture/syntology/INDEX.md).

## Core research areas

- **Structured ingestion:** preserve document structure, semantic chunks, citations, provenance, and security labels.
- **Hybrid retrieval and reasoning:** combine keyword and vector search with graph reasoning and ontology constraints.\n- **Domain ontology research:** preserve domain-owned concepts and context while comparing pluggable cross-domain mapping strategies against independent benchmarks.
- **Secure derived knowledge:** carry tenant and authorization constraints through transformations and projections.
- **Annotations and recalculation:** make definitions, dependencies, processing runs, and derived state explicit.
- **Analytics:** derive protected metrics from platform activity without creating a second source of truth or a security side channel.
- **Isolated AI execution:** keep expensive inference workloads behind stable contracts, with observable execution and failure behavior.

See the [implementation documentation](docs/implementation) and [research plans](docs/research) for scope, experiments, and evidence.

## Modules

| Module / plane | Responsibility |
| --- | --- |
| **Synvault** | Content storage and source adapters |
| **Synflux** | Acquisition, extraction orchestration, chunking, enrichment, and embedding |
| **Extraction engine (RAKG)** | `ExtractionEngineAdapter`: regex baseline + out-of-process Qwen3-4B vLLM; frozen gold evaluation |
| **Synquest** | BM25 and vector retrieval |
| **Relix** | Graph reasoning, GraphRAG, and graph connectors |
| **Syntology** | Ontology, SHACL validation, and versioning |
| **Synapt / Gateway / Planner** | API ingress, query planning, execution, synthesis, and reranking |
| **GPU execution plane** | Isolated model execution through the `synanton.gpu.v1` contract |
| **Annotations / Resolutor / Equalix** | Provenance and dependencies, impact analysis, recalculation planning, and controlled execution |
| **Analytics plane** | Events, analytical facts, aggregates, metrics, and reports |

This is a component map, not a roll-up of design status. Code or contracts may exist while a broader design plane remains incomplete. The authoritative per-design status and evidence are in [Architecture 1.0 §15](docs/architecture/synanton-platform-architecture-1.0.md#15-current-implementation-status).

## SCEP integration and canonical evidence

The production ingestion path consumes the Content Extractor's `DocumentPayload`
through the versioned SCEP contract. Platform owns the source-registration
context and must pass the registered immutable source version in the extraction
request (`ObjectReference.version`). The extractor uses that source identity
when producing document and canonical-text evidence.

Canonical text is a distinct evidence coordinate system:

- The `synanton.canonical-text` v1 projection identifies canonical UTF-8 text
  with a SHA-256 digest and canonical-text identity.
- Element ranges are half-open UTF-16 code-unit offsets into that canonical
  projection. They are not UTF-8 byte offsets into the original source.
- Original-source `SourceSpan` values remain a separate evidence type with
  UTF-8 byte offsets into immutable original bytes.
- Metadata preambles and comments may be present in the canonical projection
  without becoming semantic document elements.
- For tables, the TABLE element's declared canonical range is authoritative;
  nested row/cell ranges must remain within it. Platform does not synthesize a
  table range from descendant ranges.

Platform validates projection identity, digest, source identity, and range
bounds before canonical evidence can be consumed by semantic chunking. Missing
or inconsistent identity and invalid ranges fail closed. The chunker consumes
verified canonical ranges; it does not search text to reconstruct offsets,
translate original-source byte spans, or infer missing ranges.

Extraction success and canonical-evidence binding are separate outcomes. A
valid extraction payload does not imply that its evidence has been accepted or
that chunks have verified canonical offsets.

Platform production source sets are canonical-SCEP-only: Tika, PDFBox, and
Markdown document parsers are absent, PDFBox is removed from Platform
dependencies, and `checkNoPlatformDocumentExtraction` enforces the boundary.
The next SCEP gaps are PDF adapter parity and typed PDF source-location
provenance in the Content Extractor, plus offline PDF evidence validation.

```mermaid
flowchart LR
  A[Source registration] --> B[Platform extraction request]
  B -->|ObjectReference.version| C[Content Extractor]
  C --> D[DocumentPayload]
  D --> E[CanonicalTextEvidence validation]
  E -->|Valid| F[SemanticChunker]
  E -->|Invalid| G[Fail closed]
  F --> H[Chunks with canonical ranges]
```

## Security

The shared security contract spans [platform, UI, and security-provider](docs/security/security-model.md). Platform must fail closed on missing or untrusted tenant context and must not treat caller-supplied tenant headers as identity.

- Phase 1 demo-path rejection of caller-supplied tenant fields is documented; it is **not** proof of platform-wide enforcement.
- Platform-wide tenant enforcement—including row-level security, transaction-scoped tenant context, tenant-scoped repositories/cache keys, and cross-tenant denial tests—is tracked in [#339](https://github.com/synanton/platform/issues/339).
- Identity issuance/verification and client-side token isolation belong to adjacent projects; see the [security model](docs/security/security-model.md) for ownership and current scope.

## Quick start

Requirements and service-specific setup vary by demo. Start with the [development setup and demo documentation](docs/demos) and the [implementation index](docs/implementation).

### Local build

```bash
# Unit tests (no Docker required)
./gradlew test

# Acceptance tests (requires Docker)
./gradlew acceptanceTest
```

A local `./gradlew buildAll` runs live YDB suites and fails on five modules unless a YDB
PoC instance is running. CI starts one (`.github/workflows/gradle-build.yml`), so these are
expected failures on a bare machine, not a regression:

```text
# Expected failures locally without YDB:
#   synquest-ydb, synvault-ydb, synvault-migrate, synquest-lucene, synanton-bench-emitter
```

Local `buildAll` also requires `-PskipUi` until the `syntology-admin` UI build (tailwind/postcss) is fixed.

For the local ingestion demo, the repository includes a Docker Compose stack and sample documents. Follow the current [demo instructions](docs/demos) for the required services, profiles, and ingestion commands. Copy `.env.example` and configure secrets before starting services:

```bash
cp .env.example .env
```

### LLM extraction (RAKG Phase B, optional)

The extraction adapter calls an OpenAI-compatible vLLM endpoint. To run the LLM
path locally/homelab, deploy `vllm-extraction` from `gpu-runtime` and make the
Qwen3-4B weights available on the GPU node:

```bash
# gpu-runtime checkout; node3 needs /mnt/local-fast/models/qwen3-4b-instruct-2507
kubectl apply -f gpu-runtime/deployments/homelab/blueprints/vllm/extraction-llm.yaml
kubectl -n gpu-plane port-forward deploy/vllm-extraction 8000:8000
curl -s localhost:8000/v1/models   # {"data":[{"id":"qwen3-extraction", ...}]}
```

Synflux selects the engine with `EXTRACTION_PROVIDER=regex|llm` (default
`regex`) and calls `LLM_EXTRACTION_URL` (in-cluster:
`http://vllm-extraction.gpu-plane.svc.cluster.local:8000/v1`). The regex default
keeps ingestion working when the GPU plane is down. Preview the selected engine
without ingesting:

```bash
curl -s -X POST localhost:8090/api/v1/extraction/preview \
  -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"text":"Halcyon-7 requires a helium leak check."}'
```

See [ADR-022](docs/architecture/decisions/adr-022-extraction-engine-architecture.md)
and the [async extraction consumer design](docs/planning/extraction-consumer-phase2.md).

## Documentation

- [Experiment Factory architecture proposal](docs/architecture/experiment-factory-architecture.md) — proposed experiment, pipeline, component, run and evaluation model
- [Platform Architecture 1.0](docs/architecture/synanton-platform-architecture-1.0.md) — architecture decisions and implementation status
- [Architecture index and design history](docs/architecture/INDEX.md)
- [Documentation index](docs/INDEX.md) · [Documentation inventory](docs/DOCUMENTATION-INVENTORY.md)
- [Annotations, recalculation, analytics and reporting](docs/implementation/annotations-analytics-plane/INDEX.md)
- [Semantic chunking](docs/implementation/semantic-chunking/INDEX.md)
- [Structured content extraction](docs/implementation/content-extraction-plane/INDEX.md)
- [GPU execution plane](docs/implementation/gpu-execution-plane/INDEX.md)
- [Eventing and workflow plane](docs/implementation/eventing-workflow-plane/INDEX.md)
- [Platform API plane](docs/implementation/platform-api-plane/INDEX.md)
- [Vertical-slice acceptance and diagnostic runbook](docs/implementation/vertical-slice/INDEX.md)
- [Vector-engine selection and benchmark evidence](docs/architecture/vector-engine-selection.md) · [Retrieval evaluation plan](docs/research/retrieval-evaluation-benchmark-plan.md)
- [Extraction engine architecture (ADR-022)](docs/architecture/decisions/adr-022-extraction-engine-architecture.md) · [Extraction baseline report](docs/research/extraction-baseline-report.md)
- [Reverse-generated synthetic fixtures](docs/research/reverse-generated-synthetic-fixtures.md) — generate controlled source documents from independent expected semantic results.

## Detailed implementation baseline (2026-11-08)

The bullets below preserve the last detailed README-level implementation snapshot; they are not a live status report. The current default-branch baseline was `e6eb8b3` (2026-12-12). For current implementation state, use [Architecture 1.0 §15](docs/architecture/synanton-platform-architecture-1.0.md#15-current-implementation-status) and the dated evidence linked from each implementation plan. Do not infer that the README's snapshot date advances when unrelated commits land.

- **Hybrid search:** BM25 + Dense + RRF behind the decoupled
  [`SearchEngineAdapter`](java/synquest/src/main/java/org/synanton/synquest/search/SearchEngineAdapter.java)
  (ADR-021).
- **Zero-downtime indexing:** streamed/incremental projection with
  `SearcherManager.maybeRefresh()` and `updateDocument`; the previous ~40 s
  full-rebuild/503 window is gone.
- **Knowledge extraction:** the `ExtractionEngineAdapter` port separates the
  deterministic `RegexExtractorAdapter` baseline from the RAKG
  `LlmExtractionAdapter` (Phase B, landed) that calls out-of-process vLLM;
  `ExtractionRequested` is emitted atomically with `SourcePublished`; an async
  consumer (bounded, sequential) gates on `search_projected_at` and moves
  `PENDING → EXTRACTING → KNOWLEDGE_READY` while storing pre-Relix results.
  Validated mentions/relations are written to the isolated
  `:ExtractedMention` / `:EXTRACTED_RELATION` graph with a separate `graph_status`,
  verified-JWT Relix writes, and an independent retrying graph-commit consumer.
  Resolution contracts/persistence (PR #4a), the shared-index entity projection
  (PR #4b.1), verified candidate retrieval (PR #4b.2), and the evaluation-first
  resolution policy (PR #4b.3), durable `:RESOLVES_TO` (PR #4c.1), and canonical
  relation validation (PR #4c.2) and canonical `:REL` promotion with
  `:RelationEvidence` (PR #4c.3) and concurrency fencing (PR #4c.4) are landed; the
  independent resolution consumer and Cassandra↔Neo4j reconciliation are #4d.
- **Measured:** regex entity F1 **0.182** on the frozen 5-document gold; the Java
  adapter reproduces entity F1 **0.618** / relationship F1 **0.078** against the
  live cluster model (type 0.697; docs 3–5 still have zero relationship F1).
- **Operational:** automated vertical-slice E2E, outbox idempotency, tenant
  isolation, source-status endpoint, and incremental `SourceDeleted` projection
  are on `main`.

## Known limitations

- **LLM extraction is experimental.** The adapter reproduces 0.618 entity /
  0.078 relationship F1 on the frozen gold. The async consumer and validated
  mention-graph persistence are landed; canonical entity resolution and
  `:RESOLVES_TO` are PR #4. Coreference resolution is still pending; docs 3–5
  have zero relationship F1 (predicate/endpoint alignment).
- **Gold is smoke-scale:** 5 documents / 70 mentions / 44 relationships, no
  inter-annotator agreement yet.
- **Graph exploration is partial:** the search-result graph exists; entity-rooted
  expansion needs a reverse entity→chunk API (#508).
- **GPU plane:** TEI still uses a direct NetworkPolicy exception in the demo
  (#538).

## Tracked follow-ups

The following open issues were checked against the repository on 2026-12-17. They are bounded work items, not an exhaustive roadmap:

- **[#587 — Graph storage contracts](https://github.com/synanton/platform/issues/587):** implement graph storage contracts and adapter conformance.
- **[#538 — GPU gateway boundary](https://github.com/synanton/platform/issues/538):** route demo TEI access through the gateway/Envoy and remove the direct NetworkPolicy exception.
- **[#556 — Query-adaptive retrieval fusion](https://github.com/synanton/platform/issues/556):** evaluate and implement query-aware BM25/dense fusion; this remains a separately tracked retrieval improvement.

The former RAKG epic [#560](https://github.com/synanton/platform/issues/560) is closed. Do not use its historical phase checklist as a current open-work list.

## Project status

Synanton is an active research and engineering project, not a finished enterprise product. Designs 1.22–1.34 are integrated into Architecture 1.0 and approved at the design level; implementation is partial and varies by plane. The 1.27 eventing/workflow contract and 1.32 platform API contract are frozen, with implementation and acceptance work continuing. See the linked architecture status table and plane-specific implementation plans for the current source of truth rather than relying on a dated README snapshot.

## Related projects

- [**Ontony**](https://github.com/synanton/ontony) — ontology-specialized SLM and evidence-grounded extraction research; experimental, not a Platform runtime dependency.
- [**GraphLab**](https://github.com/synanton/graphlab) — source-scoped graph, provenance, ontology-projection, and retrieval research; experimental, not the Platform graph runtime.
- [**Books**](https://github.com/synanton/books) — engineering and research publications; documentation, not an implementation authority.
- **Resolutor** — dependency-aware impact analysis and recalculation planning
- **Equalix** — fair scheduling and resource-controlled execution
- **GPU Execution Plane** — isolated inference infrastructure
- **Structured Content Extractor** — deployment-neutral document extraction
- **Lucentrix / Commitix** — ingestion, search, durable execution, and workflow experiments

## Contact

- Research and general inquiries: research@synanton.org
- Security reports: security@synanton.org
