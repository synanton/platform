---
title: "Architecture"
status: "current"
last_reviewed: "2026-12-20"
---

# Architecture

**Purpose:** Long-lived design decisions, Architecture Decision Records (ADRs), and the current authoritative design document for the Synanton platform.
**Audience:** Architects, module owners, security engineers
**Last Updated:** 2026-12-20

`docs/VERSION` tracks the highest approved design number registered in this index (not a document-revision counter and not the current baseline pointer). The current baseline remains explicitly identified above; minor design numbers are not required to be contiguous. Designs 1.23–1.34 are registered below, so setting the highest approved design to 1.35 does not imply skipped or unpublished designs.

> **Experiment Factory (proposed integration architecture):** [`experiment-factory-architecture.md`](./experiment-factory-architecture.md) — proposed component/pipeline/experiment/run/evaluation model; not yet an approved contract or implementation claim.\n> **Synanton Platform Architecture 1.0 (capstone):** [`synanton-platform-architecture-1.0.md`](./synanton-platform-architecture-1.0.md) — the cumulative document showing how Designs 1.22–1.35 fit together. Read this first for the platform-wide picture; each plane document below remains authoritative for its own domain.
> **Current approved design (base):** [`synanton-design-1.22.md`](./synanton-design-1.22.md) (platform baseline)
> **v1.23 (approved design):** [`synanton-design-1.23.md`](./synanton-design-1.23.md) — classification-aware semantic search; **normative for security platform-wide**; enforcement remains in progress (#339)
> **v1.25 (approved, architecture-only; consolidates 1.24):** [`synanton-design-1.25.md`](./synanton-design-1.25.md) — annotations, derived knowledge, recalculation, analytics & reporting
> **v1.26–v1.33 (approved designs; implementation varies):** Content Cache ([1.26](./synanton-design-1.26.md), reference service/adapters in progress), Eventing and Workflow ([1.27](./synanton-design-1.27.md), EWP-1 complete through #393/#396; EWP-2 #394 first publisher slice in progress), Ingestion ([1.28](./synanton-design-1.28.md)), Identity/Tenant/Policy ([1.29](./synanton-design-1.29.md)), AI/Model Runtime ([1.30](./synanton-design-1.30.md)), Search and Retrieval ([1.31](./synanton-design-1.31.md)), Platform API ([1.32](./synanton-design-1.32.md), contracts frozen 2026-10-17 #246; generation-A in progress), Kubernetes Operator Readiness ([1.33](./synanton-design-1.33.md))
> **v1.34 (approved design; implementation not started):** [`synanton-design-1.34.md`](./synanton-design-1.34.md) — Temporal Versioned Knowledge and Retrieval; cross-plane temporal semantics owned by Ingestion (1.28) for source history, Knowledge (1.25) for derived knowledge, and Search (1.31) for temporal retrieval
> **v1.35 (approved; integrated by reference into Design 1.25 §§15/18):** [Graph Storage Abstraction and Logical Projection Architecture](./proposals/v1.35/graph-storage-abstraction-logical-projection-architecture.md) — normative detailed graph contract and capability model remain here; Neo4j is the current implementation, not an architectural dependency; see accepted [ADR-023](./decisions/adr-023-graph-storage-abstraction.md) and implementation work [#587](https://github.com/synanton/platform/issues/587)
> Extraction plane (Part IX): [`synanton-design-1.21.md`](./archive/synanton-design-1.21.md)
> GPU Execution Plane detail: [`synanton-design-1.20.md`](./archive/synanton-design-1.20.md)
> 1.19 is the merged baseline for unchanged core sections - **not** the live pointer.

## Quick Links

| Document | Description |
|----------|-------------|
| [ADR-044: Ontology-Grounded Chunk Extraction (OGCE)](./decisions/adr-044-ontology-grounded-chunk-extraction.md) | **Accepted (design); implementation pending** — JSONL extraction contract, ontology-derived schema, bounded segmentation and explicit partial coverage; all numerical gates provisional |
| [`synanton-platform-architecture-1.0.md`](./synanton-platform-architecture-1.0.md) | **Approved (architecture) — capstone** — cumulative Synanton Platform Architecture 1.0, integrating 1.22–1.35 |
| [Graph Storage Abstraction and Logical Projection Architecture](./proposals/v1.35/graph-storage-abstraction-logical-projection-architecture.md) | **Approved; integrated by reference into Design 1.25 §§15/18** - detailed graph contract and capability model; ADR-023; implementation #587 |
| [`synanton-design-1.34.md`](./synanton-design-1.34.md) | **Approved (architecture)** - temporal versioned knowledge and retrieval; version series, point-in-time retrieval, correction model (v1.34) |
| [`synanton-design-1.33.md`](./synanton-design-1.33.md) | **Approved (architecture)** - Kubernetes operator readiness and lifecycle contract (v1.33; no operator implementation) |
| [`synanton-design-1.32.md`](./synanton-design-1.32.md) | **Approved (architecture)** - stable Platform API and compatibility (v1.32) |
| [`synanton-design-1.31.md`](./synanton-design-1.31.md) | **Approved (architecture)** - lexical/vector/hybrid/graph retrieval and ranking (v1.31) |
| [`synanton-design-1.30.md`](./synanton-design-1.30.md) | **Approved (architecture)** - AI/model runtime execution contract (v1.30) |
| [`synanton-design-1.29.md`](./synanton-design-1.29.md) | **Approved (architecture)** - principal, federation, tenant membership, delegation (v1.29) |
| [`synanton-design-1.28.md`](./synanton-design-1.28.md) | **Approved (architecture)** - source identity, versioning, synchronization, deletion (v1.28) |
| [`synanton-design-1.27.md`](./synanton-design-1.27.md) | **Approved (architecture)** - events, commands, workflows, retries, recovery; the common execution fabric 1.28–1.31 depend on (v1.27) |
| [`synanton-design-1.26.md`](./synanton-design-1.26.md) | **Approved (architecture)** - content artifact storage/retrieval/lifecycle contract (v1.26) |
| [`synanton-design-1.25.md`](./synanton-design-1.25.md) | **Approved (architecture)** - annotations, derived knowledge, recalculation, analytics & reporting plane (v1.25, consolidates 1.24) |
| [`synanton-design-1.23.md`](./synanton-design-1.23.md) | **Approved (design)** - normative security and representation baseline; platform-wide data-layer enforcement is in progress (#339) |
| [`synanton-design-1.22.md`](./synanton-design-1.22.md) | **Current baseline** - semantic chunking + pointers to 1.21 extraction / 1.20 GPU / 1.19 baseline |
| [`archive/synanton-design-1.21.md`](./archive/synanton-design-1.21.md) | Structured Content Extraction Plane (Part IX) |
| [`archive/synanton-design-1.20.md`](./archive/synanton-design-1.20.md) | GPU Execution Plane (Part VIII) |
| [`archive/synanton-design-1.19.md`](./archive/synanton-design-1.19.md) | Superseded pointer; still the merged Parts I–VII baseline |
| [`syntology/ontology-management.md`](./syntology/ontology-management.md) | Syntology ontology management |
| [`decisions/`](./decisions/) | Architecture Decision Records (ADRs) |
| [ADR-023](./decisions/adr-023-graph-storage-abstraction.md) | **Accepted** - graph storage abstraction and logical projection contracts; implementation tracked by #587 |

| [External Engines and Stable Contracts](./external-engines-and-stable-contracts.md) | **Draft for review** — technology shortlist, adoption vocabulary, stable adapter principles, and open decisions; no new adoption approved. |

## Open Proposals

| Document | Status | Scope |\n|---|---|---|\n| [Experiment Factory architecture](./experiment-factory-architecture.md) | **Proposed direction — review required** | Cross-plane experiment definitions, replaceable components, pipeline composition, run evidence, evaluation and the #936 reference workload; reuses existing workflow and Processing Run authorities. |\n
| Document | Status | Scope |
|---|---|---|
| [Ontology-Grounded, Budget-Bounded LLM Extraction (OGCE)](./proposals/v1.36/ontology-grounded-chunk-extraction.md) | **Accepted (design) — ADR-044; implementation pending** | JSONL/per-line schema output, ontology-compiled extraction schemas, smaller extraction segments, fan-out budgets, and explicit partial-coverage semantics; numerical gates remain provisional. |
| [OGCE Schema Compiler Contract](./ogce-schema-compiler-contract.md) | **Contract for implementation (#827); #832 implementation separate** | Pinned ontology release -> canonical extraction schema artifact + digest, line schema, adapter seam, structured errors, test plan. |

## Research Architecture Baselines

| Document | Status | Scope |
|---|---|---|
| [Domain Ontologies and Cross-Domain Semantic Mapping v0.3](./proposals/ontology-domain-mapping-v0.3.md) | **Approved architectural baseline — specification remains open** | Stable semantic core, contextual interpretation, pluggable mapping strategies, candidate/governed-store separation, reproducible experiments; new subsystem implementation is not implied. |
| [Ontology research ADRs](./decisions/INDEX.md#ontology-and-cross-domain-mapping-adr-register) | **Proposed** — repository ADR-030–ADR-042 | Decision gates for ontology identity, context, mapping semantics/governance, strategy contracts and evaluation. |
| [Ontology Phase 1 design inputs](./proposals/ontology-domain-mapping/) | **Draft for ADR review** | Concept identity/namespace, context schema/conflicts and registry API contract; none is an accepted contract. |
| [Architecture baseline changelog](./CHANGELOG.md) | **Current history** | Immutable v0.1–v0.3 ontology research baseline history. |

## Sub-directories

| Directory | Purpose |
|-----------|---------|
| `syntology/` | Sub-domain design: Ontology Management |
| `decisions/` | ADRs for significant architectural choices |

## Design Version History

| Version | File | Status |
|---------|------|--------|
| 1.0 | [`synanton-platform-architecture-1.0.md`](./synanton-platform-architecture-1.0.md) | **Approved (architecture) — capstone**; integrates 1.22–1.35; see [ADR-011](./decisions/adr-011-platform-architecture-1.0.md) |
| 1.35 | [Graph Storage Abstraction and Logical Projection Architecture](./proposals/v1.35/graph-storage-abstraction-logical-projection-architecture.md) | **Integrated (normative parts incorporated into Design 1.25 §§15/18); detailed contract and capability model remain authoritative here**; ADR-023; implementation #587 |
| 1.34 | [`synanton-design-1.34.md`](./synanton-design-1.34.md) | Approved (architecture) - implementation not started; cross-plane temporal semantics (version series, correction model, temporal search eligibility); see [ADR-012](./decisions/adr-012-temporal-versioned-knowledge-retrieval.md) |
| 1.33 | [`synanton-design-1.33.md`](./synanton-design-1.33.md) | Approved (architecture) - Kubernetes operator readiness/lifecycle contract only, no operator implementation; see [ADR-010](./decisions/adr-010-kubernetes-operator-readiness.md) |
| 1.32 | [`synanton-design-1.32.md`](./synanton-design-1.32.md) | Approved (architecture); contracts frozen 2026-10-17 (#246); generation-A implementation in progress; see [ADR-009](./decisions/adr-009-platform-api-contract.md) |
| 1.31 | [`synanton-design-1.31.md`](./synanton-design-1.31.md) | Approved (architecture) - implementation not started; see [ADR-008](./decisions/adr-008-search-retrieval-plane.md) |
| 1.30 | [`synanton-design-1.30.md`](./synanton-design-1.30.md) | Approved (architecture) - implementation not started; see [ADR-007](./decisions/adr-007-ai-model-runtime-plane.md) |
| 1.29 | [`synanton-design-1.29.md`](./synanton-design-1.29.md) | Approved (architecture) - implementation not started; see [ADR-006](./decisions/adr-006-identity-tenant-policy-plane.md) |
| 1.28 | [`synanton-design-1.28.md`](./synanton-design-1.28.md) | Approved (architecture) - implementation not started; see [ADR-005](./decisions/adr-005-ingestion-plane.md) |
| 1.27 | [`synanton-design-1.27.md`](./synanton-design-1.27.md) | Approved (architecture); contract frozen 2026-10-17 (#247); EWP-1 complete through #393/#396; EWP-2 #394 first publisher slice in progress; common eventing/workflow fabric for 1.28–1.31; see [ADR-004](./decisions/adr-004-eventing-workflow-plane.md) |
| 1.26 | [`synanton-design-1.26.md`](./synanton-design-1.26.md) | Approved (architecture); Go reference service and Java adapters implemented to varying degrees, end-to-end adoption/validation remains in progress; see [ADR-003](./decisions/adr-003-content-cache-plane.md) |
| 1.25 | [`synanton-design-1.25.md`](./synanton-design-1.25.md) | Approved (architecture) - implementation phased (AAP-1/AAP-2 landed; annotations, recalculation, analytics/reporting; consolidates 1.24) |
| 1.23 | [`synanton-design-1.23.md`](./synanton-design-1.23.md) | Approved (design); normative security baseline; implementation/enforcement in progress |
| 1.22 | [`synanton-design-1.22.md`](./synanton-design-1.22.md) | **CURRENT baseline** |
| 1.21 | [`archive/synanton-design-1.21.md`](archive/synanton-design-1.21.md) | Extraction plane (Part IX; folded, archived) |
| 1.20 | [`archive/synanton-design-1.20.md`](archive/synanton-design-1.20.md) | GPU plane (folded, archived; still the Part VIII text) |
| 1.19 | [`archive/synanton-design-1.19.md`](archive/synanton-design-1.19.md) | Superseded as current; baseline for core modules |
| 1.18 | — | Superseded; no longer present in the current documentation tree |
| 1.17 | — | Superseded; no longer present in the current documentation tree |
| ≤1.16 | — | Superseded; no longer present in the current documentation tree |

## How to Contribute

To propose a design change: create a new proposal in `../proposals/vX.Y/`, get approval, then update the current design file here (and this `INDEX.md` plus `../VERSION`). Move only fully replaced documents to `../archive/architecture/`.
