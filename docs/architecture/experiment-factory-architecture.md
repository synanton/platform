# Synanton Experiment Factory — Architecture Proposal

> **Document type:** Cross-plane architecture proposal
> **Status:** Proposed direction for review; not an approved general platform contract. One bounded wired-path reference slice is implemented and tested (#1134): see [vertical slice v1](../implementation/experiment-factory/vertical-slice-v1.md). Full semantic pipeline stages and general Factory contracts remain deferred.
> **Scope:** Experiment definitions, pipeline composition, execution integration, evidence, evaluation and reproducibility
> **Related architecture:** [Platform Architecture 1.0](./synanton-platform-architecture-1.0.md), [Design 1.25](./synanton-design-1.25.md), [Design 1.27](./synanton-design-1.27.md), [Design 1.30](./synanton-design-1.30.md)
> **Reference workload:** [#936 — Synthetic Ingestion Benchmark v1](https://github.com/synanton/platform/issues/936)

---

## 1. Purpose

Synanton should become a **factory for making factories**: a platform in which teams can define, compose, execute, compare and reproduce end-to-end experiments from replaceable implementations.

The objective is not to create another generic workflow engine or to centralize every domain capability. It is to make the existing platform contracts usable as a coherent experimental system.

The key principle is:

> **A complete experiment is defined and evaluated as a whole; each processing stage remains an independently replaceable black box behind an explicit contract.**

The first goal is to prove composition and controlled substitution, not to maximize extraction quality or introduce a new orchestration stack.

This document is a proposal. It does not imply that the Experiment Factory, its manifests, APIs, artifact store or UI have been implemented or approved.

## 2. Concepts and boundaries

The following concepts are distinct and must not be collapsed into a single workflow definition.

| Concept | Meaning | Identity / versioning |
|---|---|---|
| **Component** | Replaceable implementation of one logical capability | Component ID, implementation/version, contract version |
| **Pipeline** | Directed composition of components, artifact bindings and execution policies | Immutable pipeline definition and version |
| **Experiment** | Question/hypothesis, pinned dataset, pipeline, variants and evaluation plan | Immutable experiment definition and revision |
| **Run** | One attempted execution of an experiment | Run identity, attempts, stage outcomes and evidence |
| **Artifact** | Immutable input, intermediate or output evidence | Content digest, media/schema type and provenance |
| **Evaluation** | Measurement and adjudication of stage and end-to-end outcomes | Evaluator version, metric definitions and gold-set identity |

A pipeline is not an experiment: it describes how work is composed. An experiment adds the controlled inputs, variants and evaluation plan that make a result interpretable.

A run is not the definition: it records what actually happened, including retries, deviations, partial completion and failures.

## 3. Logical architecture

```mermaid
flowchart TB
  Author[Researcher / engineer] --> Definition[Experiment definition]
  Definition --> Pipeline[Versioned pipeline DAG]
  Definition --> Dataset[Pinned dataset / source revision]
  Definition --> Variants[Component and configuration variants]
  Pipeline --> Coordinator[Platform execution coordination]
  Dataset --> Coordinator
  Variants --> Coordinator
  Coordinator --> Components[Replaceable component adapters]
  Components --> Artifacts[Content-addressed artifacts]
  Coordinator --> Run[Run manifest and attempt history]
  Artifacts --> Evaluation[Stage and end-to-end evaluation]
  Run --> Evaluation
  Evaluation --> Compare[Variant comparison]
  Compare --> Publish[Reproducible report / Books]
```

The Factory is a control and evaluation layer around existing capabilities. It selects and binds implementations, supplies pinned inputs, coordinates the run, captures evidence and evaluates outcomes.

It does not own the domain meaning of the work performed by components.

## 4. Ownership

| Area | Authority |
|---|---|
| Experiment and pipeline definitions, experiment variants, evaluation plans | Proposed Platform Experiment Factory capability |
| Workflow state, retries, recovery, idempotency, durable coordination | Existing Eventing / Workflow and Equalix responsibilities (Design 1.27 and Design 1.25) |
| Processing-run identity and knowledge-processing provenance | Existing Knowledge / Processing Run model (Design 1.25) |
| Source identity and immutable source revisions | Existing ingestion/source authority |
| Ontology identity, project revisions, releases and bindings | Syntology / Platform authority |
| Model identity and model execution semantics | Platform model contract (Design 1.30); runtime owns physical execution |
| Semantic interpretation, candidate generation and specialized structure handlers | Ontony |
| Graph construction, graph projections, retrieval and comparison | GraphLab and the Platform graph/knowledge contracts, according to their existing ownership |
| Experiment publications and technical explanations | Books |

The Factory must not create competing authorities for processing runs, workflow state, ontology releases, model execution, graph lifecycle or provenance.

Ontony and GraphLab are independent research projects and should be integrated through versioned component contracts/adapters, not made mandatory runtime dependencies of Platform.

## 5. Component contract

A component registration should identify at least:

- logical capability and component identity;
- implementation name, version and immutable source/build identity where available;
- input and output schemas, including schema versions;
- configuration schema and defaults;
- execution requirements and declared capabilities;
- determinism/reproducibility class;
- side-effect and idempotency behavior;
- security context and tenant/classification requirements;
- provenance and artifact-emission requirements;
- error, partial-result, rejection, skip and abstention semantics.

The contract describes observable behavior, not implementation technology. Two implementations are interchangeable only when they satisfy the same logical contract and the pipeline's declared compatibility requirements.

A component may be deterministic, configuration-reproducible, or nondeterministic. These are distinct claims and must be declared rather than inferred from a successful run.

## 6. Pipeline contract

A pipeline is a versioned directed acyclic graph unless a future design explicitly introduces bounded iterative semantics.

It describes:

- component nodes and immutable implementation references;
- typed input/output ports and artifact bindings;
- dependency edges and fan-out/fan-in;
- parallel execution where dependencies permit;
- conditional routing, including explicit abstention and rejection paths;
- variant branches and substitution points;
- retry, timeout, cancellation and failure policies;
- checkpoint and resume boundaries;
- security propagation and tenant boundaries;
- stage-level and end-to-end evaluation hooks.

A pipeline definition does not prescribe a specific broker, workflow engine, container runtime, language, GPU vendor or storage backend.

Cycles, unbounded agent loops, hidden side effects and implicit data dependencies are out of scope for v0.

## 7. Experiment definition

An experiment definition should pin:

```yaml
experiment:
  id: synthetic-ingestion-v1
  revision: 1
  question: "Can interchangeable extraction components preserve downstream behavior?"
  dataset:
    id: it-books-synthetic-v1
    revision: "<immutable-dataset-revision>"
    manifest_digest: "sha256:<digest>"
  pipeline:
    id: it-books-ingestion
    revision: "<immutable-pipeline-revision>"
  variants:
    - id: regex-baseline
      components:
        semantic-extractor: "<implementation-ref>"
    - id: alternate-extractor
      components:
        semantic-extractor: "<implementation-ref>"
  evaluation:
    plan: "<evaluation-plan-ref>"
    gold_manifest_digest: "sha256:<digest>"
```

This is an illustrative shape, not a frozen schema. Exact identity syntax, canonicalization, signing and persistence are contract-design work.

All semantically relevant configuration must be pinned: component versions, model and prompt identities, schema/ontology release references, thresholds, preprocessing versions and evaluator definitions. Mutable tags such as `latest` are not sufficient for a reproducible experiment.

## 8. Run manifest and evidence

A run manifest should distinguish requested configuration from observed execution.

At minimum it records:

- experiment, pipeline, dataset and evaluation-plan revisions;
- component implementation and contract versions;
- configuration and model/prompt/schema identities;
- run, stage and attempt identities;
- input and output artifact references and content digests;
- start/end times and execution/runtime identity;
- stage status, diagnostics, retries and deviations;
- metrics, resource usage and evaluator version;
- links to the existing Processing Run and workflow execution records, where applicable.

Artifacts should be immutable and content-addressed. Large payloads should be referenced through the existing content/artifact storage boundary rather than copied into workflow state or event payloads.

The Factory may define the experiment-level manifest, but it must link to—not replace—the authoritative Processing Run, workflow, source, model and knowledge provenance records.

## 9. Outcome semantics

A successful transport response is not equivalent to a successful stage, and a successful stage is not equivalent to an accepted knowledge assertion.

The run model must preserve at least:

- `SUCCEEDED`: stage completed according to its contract;
- `PARTIAL`: stage produced explicitly incomplete output;
- `ABSTAINED`: stage intentionally declined to decide;
- `REJECTED`: output failed deterministic admission or policy validation;
- `SKIPPED`: routing or declared policy intentionally bypassed the stage;
- `FAILED`: stage did not complete;
- `CANCELLED`: execution was cancelled.

Exact enum values remain to be designed. The normative requirement is that these outcomes are not collapsed into a generic success/failure flag.

An abstention, rejection or partial output must not silently become accepted graph knowledge. Downstream routing must be explicit and auditable.

## 10. Evaluation and comparison

Evaluation occurs at two levels:

1. **Stage evaluation** measures a component's own contract: schema validity, coverage, precision/recall, evidence validity, latency, cost and failure behavior as relevant.
2. **End-to-end evaluation** measures the complete experiment outcome: correctness, completeness, provenance, security, retrieval quality, operational recovery, cost and reproducibility.

The Factory must not optimize a component metric at the expense of the complete system. Comparisons must pin the same dataset revision, gold manifest, pipeline context and evaluation definition unless the experiment explicitly varies one of them.

Human adjudication and deterministic controls remain first-class evaluation inputs. Model-generated judgments must not be treated as independent ground truth.

## 11. Reference pipeline: IT Books Synthetic Ingestion Benchmark v1

The first reference workload should be [#936](https://github.com/synanton/platform/issues/936), using the controlled synthetic IT Books fixture and gold manifest.

Proposed stage sequence:

1. Source registration and immutable source revision.
2. Structural extraction and canonical evidence validation.
3. Semantic extraction: mentions, types and relation candidates.
4. Entity/relation resolution, preserving ambiguity and unresolved states.
5. Deterministic semantic admission against ontology and policy constraints.
6. Graph construction and governed persistence.
7. Graph/search projection and retrieval.
8. Stage and end-to-end evaluation.

Use existing implementations and deterministic reference/test components. The first milestone should prove that the pipeline is executable, inspectable and reproducible.

The key substitution test is to replace one semantic-extraction implementation while keeping the downstream resolver, admission, graph construction, projection and evaluation contracts unchanged.

The larger two-book demo (#892) can become a subsequent acceptance workload. Existing synthetic ingestion evidence (including #974) is useful input, but does not by itself prove that the full #936 pipeline or cross-project experiment lifecycle is complete.

## 12. Relationship to existing work

The Factory is an integration of existing responsibilities, not a replacement for them.

| Existing work | Relationship |
|---|---|
| [#859 — six-layer vertical slice](https://github.com/synanton/platform/issues/859) | Existing broad integration/discovery initiative; reconcile scope before creating a parallel parent or implementation stream |
| [#936 — synthetic ingestion benchmark v1](https://github.com/synanton/platform/issues/936) | First controlled end-to-end reference workload |
| [#394 — EWP-2 reliable event publication](https://github.com/synanton/platform/issues/394) | Underlying event-publication prerequisite; not a complete workflow or experiment engine |
| [#634 — Knowledge Operations Foundation](https://github.com/synanton/platform/issues/634) | Existing knowledge lifecycle, processing and projection authority to reuse |
| [#892 — IT Books Knowledge Engineering Demo](https://github.com/synanton/platform/issues/892) | Larger downstream acceptance demonstration |
| Ontony semantic pipeline | Component provider and experiment subject; negative and positive evaluation evidence both matter |
| GraphLab experiments | Graph/query/projection component providers and independent evaluation workloads |

Before implementation tickets are split, perform a bounded architecture-to-implementation gap assessment. Inventory existing run identities, workflow APIs, artifact stores, contracts, adapters and test fixtures. Record each item as reusable, requiring an adapter, or genuinely missing.

## 13. Delivery sequence

1. **Gap assessment:** map the existing Platform, Ontony and GraphLab contracts and operational capabilities to the reference pipeline. Reconcile #859, #936, #394, #634 and #892.
2. **Factory v0 contract:** define component, pipeline, experiment, artifact, run-manifest and evaluation contracts. Keep the scope small and reuse existing authorities.
3. **Runnable #936 pipeline:** compose existing implementations and deterministic test doubles into one end-to-end run.
4. **Substitution and comparison:** provide at least two conformant implementations for one stage and prove downstream stages remain unchanged.
5. **Replay and recovery:** prove manifest-driven replay, idempotent retry, checkpoint/resume and explicit partial/failure handling.
6. **Cross-project templates:** add Ontony and GraphLab templates only after the common integration seam is demonstrated.

Do not create independent implementation tickets for orchestration, manifests, artifact storage and component registration until the gap assessment proves those capabilities are absent from existing work.

## 14. v0 acceptance criteria

- [ ] One immutable experiment definition pins dataset, pipeline, component variants and evaluation plan.
- [ ] Every stage has a versioned input/output contract.
- [ ] The complete #936 pipeline executes through existing coordination and processing-run authorities.
- [ ] At least one stage has two interchangeable implementations.
- [ ] Substituting that implementation does not require downstream contract changes.
- [ ] Stage inputs and outputs are inspectable immutable artifacts with content digests.
- [ ] Run manifest captures requested configuration and observed deviations.
- [ ] Failure, partial, abstention, rejection and skip outcomes remain distinguishable.
- [ ] No non-accepted candidate can silently become governed graph knowledge.
- [ ] Stage-level and end-to-end evaluation are both reported.
- [ ] A run can be replayed from its pinned manifest within its declared determinism limits.
- [ ] Integration tests cover the full pipeline, substitution, retries and failure recovery.
- [ ] Existing tenant/security boundaries and domain authorities remain intact.
- [ ] Architecture status distinguishes proposal, implementation, merged code and operationally verified capability.

## 15. Non-goals

Experiment Factory v0 does not:

- replace Design 1.27 workflow coordination or Design 1.25 Processing Runs/Resolutor/Equalix;
- introduce a second provenance, ontology, graph or model-runtime authority;
- require Ontony or GraphLab as Platform runtime dependencies;
- become a general-purpose BPMN, agent-loop or arbitrary workflow product;
- mandate Kubernetes, Kafka, Temporal, a specific artifact store or a specific language;
- require every component to be an LLM or a remotely deployed service;
- claim bit-identical replay for nondeterministic hardware/model execution;
- make a benchmark result a production-readiness certification.

## 16. Open decisions

The gap assessment and contract review must resolve:

- whether experiment definitions are Platform resources or a separately versioned research package;
- the relationship between experiment run identity and Processing Run identity;
- artifact storage/retrieval API reuse and retention policy;
- schema and manifest canonicalization/signing;
- component discovery/registration versus explicit pinned references;
- policy for secrets and sensitive configuration in manifests;
- evaluator trust, human adjudication and gold-set governance;
- cancellation, partial results and compensation across multi-stage runs;
- which current workflow capabilities are implemented and safe to depend on.

These decisions should be made from implementation evidence, not from assumptions about approved architecture documents.
