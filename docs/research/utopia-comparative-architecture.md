# Utopia Comparative Architecture for Synanton Ontology and Knowledge-Graph Construction

**Status:** Research report for `synanton/platform#1060`; no production change.
**Investigation date:** 2026-12-01.
**Utopia snapshot:** `deeplethe/utopia` commit `04b5e2418d9b5e7370fc037c8c629b2e9c7cefa9`.
**License:** Apache-2.0 (`LICENSE`, workspace `license = "Apache-2.0"` in `Cargo.toml`).
**Method:** read-only source, docs, decision records, prompts, tests, and committed evidence. No provider calls, inference, GPU, K8S, production, ontology, Gold, or Utopia changes.

## 1. Executive assessment

Utopia's most reusable contribution is not its ontology format. It is a disciplined three-layer separation:

1. **Open graph** — what documents say, in the document's words, with quotes, names, type words, qualifiers, and time expressions.
2. **Ontology** — a small, human-approved vocabulary with definitions, structure, constraints, and competency questions.
3. **Typed graph** — facts materialised from open assertions through cached, versioned alignment decisions.

This is directly relevant to Synanton. It supports the same direction already emerging from Gold v2 and the semantic-only extraction contract: models propose interpretations, deterministic code owns evidence, and ontology binding is a separate lifecycle decision.

The strongest reuse candidate is **Option C: hybrid STP-guided extraction with ontology-independent assertion records and separately versioned alignment**. Option B (Utopia's open extraction plus post-hoc alignment) is the proven architectural baseline; Option A (ontology-guided extraction) should be used narrowly and not as the default.

Utopia does **not** solve Synanton's canonical evidence, Gold governance, provider-neutral evaluation, or Syntology release model. Those remain Synanton responsibilities.

## 2. Repository snapshot

| Field | Value |
|---|---|
| Repository | `deeplethe/utopia` |
| Commit | `04b5e2418d9b5e7370fc037c8c629b2e9c7cefa9` |
| License | Apache-2.0 |
| Language/runtime | Rust 2021 workspace, version `0.1.0` |
| Workspace crates | `utopia-core`, `utopia-store`, `utopia-server`, `utopia-extract`, `utopia-ingest`, `utopia-reason`, `utopia-search`, `utopia-llm`, `utopia-cli` |
| Key assigned files | All present at this revision: `open.rs`, `align.rs`, `phrase_align.rs`, `ontology_agent.rs`, `resolution.rs`, `temporal.rs`, `graph.rs`, `provenance.rs`, `utopia-reason/src/ontology.rs`, model/settings modules |
| Historical benchmark evidence | Present in decision records; not reproduced in this investigation |

The investigation was read-only. No Utopia branch, commit, issue, PR, or artifact was created.

## 3. Architecture map

```mermaid
flowchart LR
  S[Sources: files, OCR, transcripts] --> I[Ingest and readers]
  I --> C[Chunks with origin/provenance]
  C --> E[Open extraction<br/>no ontology in prompt]
  E --> OG[Open graph<br/>entities, statements, names,<br/>time expressions, evidence quotes]
  OG --> ER[Entity resolution<br/>deterministic candidates + review/adjudication]
  OG --> KW[Kind-word alignment<br/>word to class]
  OG --> PA[Phrase/signature alignment<br/>phrase + endpoint classes to property]
  KW --> TG[Typed graph<br/>materialised facts]
  PA --> TG
  O[Ontology<br/>human-approved] --> KW
  O --> PA
  OG --> OA[Ontology agent<br/>unbound shapes + competency questions]
  OA --> O
  TG --> R[Reasoning / derived facts]
  R --> Q[Retrieval and chat]
```

The real boundaries in code, not only in design prose:

- Extraction is ontology-independent. `crates/utopia-server/src/extraction.rs:3-8` states that every document enters `run_open` and there is no second ontology-guided path. Its prompt explicitly excludes document date, type/relationship lists, and ontology (`crates/utopia-extract/src/open.rs:255-280`).
- The open graph is not the typed graph. Open extraction returns entities, statements, names, and time entries (`open.rs:52-106`), and writes open statements/evidence (`crates/utopia-server/src/extraction_open.rs:277-680`).
- Alignment is a separate operation over signatures. Kind words are bound to classes (`align.rs:62-93`); relation phrases plus subject/object classes are bound to properties (`phrase_align.rs:132-181`); decisions are cached by signature with a basis fingerprint (`docs/decisions/0053-a-phrase-decision-records-the-inputs-it-considered.md:37-70`).
- Typed graph materialisation is computed from open statements and alignment decisions; it is not written by extraction (`docs/decisions/0044-the-ontology-is-a-view-over-what-documents-say.md:46-69`).
- Ontology proposals are proposed from unbound signatures and judged by competency questions (`docs/decisions/0061-the-ontology-is-proposed-from-the-open-graph-and-judged-by-its-questions.md:13-31`; `ontology_agent.rs:119-150`).
- Entity resolution is interleaved with open-graph write and independently adjudicated. `resolve_mention` and name-based resolution run during extraction application (`crates/utopia-store/src/resolution.rs:324`, `:498`), while uncertain pairs enter a separate review/adjudication path (`adjudication.rs:172`, `:252`).

## 4. File-level evidence matrix

| Area | Exact source | Implemented behavior | Tests / evidence | Status and confidence |
|---|---|---|---|---|
| Open extraction schema | `crates/utopia-extract/src/open.rs:52-106` | `OpenEntity`, `OpenStatement`, `OpenName`, `OpenExtraction`; statements carry quote, subject, phrase, object/value, qualifiers, time, end | `open.rs:695-...` parser and truncation tests | Implemented and tested; high |
| Open extraction prompt | `crates/utopia-extract/src/open.rs:108-209` | Compact JSON arrays `e/s/n/t`; no ontology, no document date; quotes required | `open.rs:1213-1249` asserts no ontology/date | Implemented; high |
| Open extraction orchestration | `crates/utopia-server/src/extraction_open.rs:103-126`, `:1019-1182` | One call per chunk; parse; apply; track unextracted chunks | `extraction_open_*_tests.rs` | Implemented and tested; high |
| Quote/evidence validation | `crates/utopia-server/src/extraction.rs:109-120`; `extraction_open.rs:517-548`, `:800-...` | `span_in_quote`, quote locate, character offsets, quote/value checks | `extraction.rs:435-444`; `extraction_open.rs:1355-1399` | Implemented; high |
| Open graph writes | `crates/utopia-store/src/graph.rs:294`, `:1103` | `insert_fact`, `insert_open_statement`; evidence, qualifiers, time | `graph.rs` tests; migrations | Implemented; high |
| Kind-word alignment | `crates/utopia-extract/src/align.rs:62-93`, `:102-140`, `:175-190` | Class candidates with labels/definitions; model chooses one or null; cached by word | `type_alignment_tests.rs` | Implemented and tested; high |
| Phrase/signature alignment | `crates/utopia-extract/src/phrase_align.rs:132-181`, `:202-266`, `:269-290` | Phrase + endpoint classes + examples/quotes; property choice, direction, state marks; null/no-match | `phrase_alignment_tests.rs`, `phrase_alignment_declared_tests.rs` | Implemented and tested; high |
| Alignment basis/caching | `docs/decisions/0053-...:37-70`; `phrase_bindings` store | Fingerprints endpoints, hierarchy, candidate set and `updated_at`; human decisions not re-evaluated | Decision record plus store tests | Implemented; high |
| Ontology proposals | `crates/utopia-extract/src/ontology_agent.rs:119-150`; `crates/utopia-server/src/ontology_agent.rs:212-...` | Proposes smallest set of classes/properties/rules for unbound shapes and questions; no automatic adoption | `ontology_agent_tests.rs` | Implemented and tested; high |
| Competency questions | `crates/utopia-extract/src/question_agent.rs:46-...`; `docs/decisions/0061...:13-31` | Questions proposed/accepted; ontology judged by questions; regression cases on adoption | `ontology_agent_tests.rs`, question routes | Implemented; high |
| Entity resolution | `crates/utopia-store/src/resolution.rs:324`, `:498`, `:914`, `:2194`, `:2550` | Name keys/stems/aliases, embeddings, type/kin/disjoint checks, reviews, reversible merge | `resolution.rs:2806-...` tests | Implemented and tested; high |
| LLM entity adjudication | `crates/utopia-server/src/adjudication.rs:17-19`, `:172`, `:252`; `crates/utopia-extract/src/lib.rs:260-335` | Batched grey-zone pairs; auto at confidence 0.8; second look; merge/keep | `adjudication_identity_tests.rs`, `namesake_decision_measurements.rs` | Implemented and tested; high |
| Temporal graph | `crates/utopia-store/src/temporal.rs:34-...`, `:70-...`, `:395`, `:854`; `graph.rs:334-...` | Valid time, attestation time, record axis, supersedes, unknown ends, conflicts | `temporal.rs:1799-...`; migration tests | Implemented and tested; high |
| Derived facts/provenance | `crates/utopia-store/src/graph.rs:1437-1500`; `crates/utopia-reason/src/ontology.rs:91` | Derived edges with rule and premise fact IDs; ontology defect checks | `utopia-reason` tests; graph tests | Implemented and tested; high |
| Source provenance | `crates/utopia-ingest/src/provenance.rs:11-71` | Stated/OCR/transcribed/described origin, model, anchor; one origin per chunk | ingest tests | Implemented; high |
| Model routing | `docs/decisions/0067...:3`, `:13-27`; `crates/utopia-core/src/models.rs:509-540`; `llm_util.rs:12-24` | Design defines six tasks and profiles; current code still has one chat model, one embedding model and one global reasoning effort | No `model_for` symbol found | **Documented-only / not implemented**; high |
| Structured output | `open.rs:590`; `align.rs:175`; `phrase_align.rs:269`; `ontology_agent.rs:303` | Prompts request JSON; local tolerant parsers/repair handle malformed/truncated output | Parser tests | Prompt-only; provider enforcement not proven; high |
| Tests | `crates/utopia-extract/src/open.rs:695+`; `ontology_agent_tests.rs`; `resolution.rs:2806+`; `temporal.rs:1799+`; `utopia-reason` tests | Broad unit/integration coverage around parsers, decisions, merges, timelines, ontology defects | Repository tests | Tested; not executed in this investigation |

## 5. Prompt and model catalog

The repository uses one OpenAI-compatible chat client (`crates/utopia-llm/src/lib.rs:1-13`). All task prompts below are constants or constructed messages; **no per-task model routing is implemented** despite decision 0067. The workspace has one `chat_model`, one `embed_model`, and one `chat_reasoning_effort` (`crates/utopia-core/src/models.rs:509-540`; `llm_util.rs:12-24`).

| Task | Prompt / call site | Output contract | Model/config | Structured output enforcement | Deterministic validation |
|---|---|---|---|---|---|
| Open assertion extraction | `OPEN_SYSTEM` `open.rs:108-209`; call `extraction_open.rs:103-126` | Compact JSON `{e,s,n,t}` arrays; quotes, type words, statements, names, time | Workspace chat model, global reasoning effort | Prompt-only; local parser and repair `open.rs:590`; no `response_format` call site | Quote-in-chunk, span/value checks, duplicate/skipped accounting |
| Time interpretation | `INTERPRETATION_SYSTEM` `time.rs:360`; callers in time resolution | JSON time interpretation; words retained, no computed dates in extraction | Workspace chat model | Local parse | Time words located in chunk/quote |
| Kind-word/class alignment | `KIND_WORD_SYSTEM` `align.rs:62-93`; batch builder `:102-140` | `{"b":[[id,class_key_or_null]]}` | Workspace chat model | Local tolerant parser `:175-190` | Candidate-key validation, inheritance shown, null/no-match |
| Phrase/property alignment | `PHRASE_SYSTEM` `phrase_align.rs:132-181`; batch builder `:202-266` | `{"b":[[id,property_key_or_null,direction_or_null,marks_or_null]]}` | Workspace chat model | Local tolerant parser `:269-290` | Candidate validation, direction, state marks, inheritance |
| Ontology proposal | `SYSTEM` `ontology_agent.rs:119-150`; server batch `ontology_agent.rs:212-...` | `{"p":[proposal...],"existing":[...]}` | Workspace chat model | Local parser `ontology_agent.rs:303+`; no adoption | Shape IDs, keys, domains/ranges, questions, regression cases |
| Competency questions | `SYSTEM` `question_agent.rs:46-...` | Proposed questions | Workspace chat model | Local parse | Deduplication and acceptance via store/API |
| Errata/confirmation | `ERRATA_SYSTEM` `errata.rs:34`; `CONFIRM_SYSTEM` `:252` | Review/retract/revise/add; confirmation | Workspace chat model | Local parse | Document quote and fact checks |
| Implication rules/readings | `RULE_SYSTEM` `implication.rs:36`; `READING_SYSTEM` `:205` | Rule/reading proposals | Workspace chat model | Local parse | Rule validation and cached readings |
| Entity adjudication | `build_adjudication_messages` `lib.rs:260-335`; call `adjudication.rs:252` | Batch verdicts merge/keep and confidence | Workspace chat model | Local parse/repair | Precedents, execution gate, reversible merge |
| Chat/answer | `api/chat.rs:328`, `:612`; `api/chat_finalization.rs:12` | Conversation/answer text | Workspace chat model | Provider-dependent | Retrieval/evidence boundaries |
| OCR | `readers/ark_ocr.rs:48` | OCR transcription | OCR model/provider | Provider-dependent | Page/anchor provenance |

Important negative findings:

- The prompt constants request JSON but do not send a provider structured-output/schema parameter in the traced extraction/alignment/ontology call sites. Output is validated locally and repaired tolerantly. This is **not** equivalent to provider-enforced generation.
- Decision 0067's six task profiles are accepted design, but no `model_for` function or task-profile schema is implemented in this snapshot.
- `chat_reasoning_effort` is global for all calls (`models.rs:537-540`; `utopia-llm/src/lib.rs:549-559`), not per task.

## 6. Comparative matrix

| Concern | Utopia at snapshot | Synanton current / fixed boundary | Proposed Synanton direction |
|---|---|---|---|
| Canonical source | Rust ingest/readers produce chunks with origin and anchors (`provenance.rs:11-71`) | SCEP owns canonical extraction and versioned projection; models never author offsets | Keep SCEP as sole parser; Utopia's chunk provenance is an adaptation input, not a replacement |
| Extraction contract | Open assertions only, no ontology in prompt (`extraction.rs:3-8`; `open.rs:108-209`) | Gold v2 + semantic-only extraction + contextual evidence quotes (#1029/#1037); V3 still failed occurrence completeness | Keep open assertion records; add a versioned STP contract for task scope and semantics |
| Evidence | Quote required, located in chunk, character offsets (`extraction_open.rs:517-548`) | Canonical UTF-16 half-open evidence; deterministic binder; ambiguity explicit | Preserve Synanton evidence; do not adopt character/byte offset model |
| Ontology | Human-approved; proposals from unbound shapes and questions; definitions load-bearing (`0061:13-31`) | Immutable Syntology releases; ontology validation; STP compiler direction | Adapt competency questions, proposals, regression cases; keep Syntology as canonical ontology |
| Alignment | Post-hoc signature alignment, cached with basis fingerprint (`0053:37-70`) | Not yet a production open-assertion alignment layer | Adapt signature/basis caching and separate alignment release |
| Typed graph | Materialised from bindings/rules; facts marked implied (`0044:58-69`) | Graph projection with provenance; no production typed fact pipeline yet | Materialise typed graph from open assertions + alignment version; never write from model directly |
| Entity identity | Deterministic keys/stems/aliases, embeddings, reviews, reversible merges (`resolution.rs:324`, `:2194`, `:2550`) | Resolver and A8 planned; no irreversible merges | Adapt candidate/scoring and reversible merge audit; preserve mention/assertion/entity distinction |
| Temporal semantics | Valid, attested, recorded axes; supersedes; open conflicts (`temporal.rs:34-...`; `graph.rs:334-...`) | Immutable source/canonical identity; future temporal graph | Adapt three-axis model and conflict queue; validate against Synanton provenance |
| Reasoning | OWL2 defect checks (`utopia-reason/src/ontology.rs:91`); derived facts with premises (`graph.rs:1455-1481`) | Ontology validation + future reasoning | Adapt derived-fact premise/provenance; keep Syntology validation |
| Model operations | One chat model, global reasoning; routing documented-only (`0067:3`; `models.rs:509-540`) | Provider-neutral harness, caps, manifests, authorization; GPU-5/GPU-7 separate | Keep Synanton harness; do not copy Utopia's single-model settings |
| Evaluation | Decision-record benchmarks, entity-resolution measurements, no embedded Gold v2 harness | Gold v2 adjudicated baseline, deterministic replay, frozen runs | Add offline A/B/C experiment; no model run without separate approval |

## 7. Reuse classification

### Reuse as-is conceptually

- **Open assertion layer**: entities, statements in the document's phrase, quotes, qualifiers, time words, names. This is the strongest match to Synanton's semantic-only extraction and Gold v2 occurrence model.
- **Signature-based post-hoc alignment**: bind shape `(phrase, subject class, object class or value)` to a property or class, with null/no-match and a basis fingerprint.
- **Competency questions as ontology acceptance criteria**: an element earns its place by helping answer a question.
- **Reversible entity merges with audit**: merge direction, source/target identity, revert path, and review evidence.
- **Three temporal axes**: valid time, attestation time, and record time are distinct problems.
- **Derived facts with premises**: inference output retains rule and premise fact IDs.

### Adapt

- **Evidence validation**: Utopia's quote + character spans map well to Synanton's quote binder, but must use canonical UTF-16 and fail closed.
- **Ontology proposals**: adapt proposal payload, rationale, example statements, signatures, questions, regression cases; keep Syntology validation and immutable releases.
- **Typed graph versioning**: add explicit ontology/alignment release identity to materialised facts and recompute boundaries.
- **Entity resolution**: adapt deterministic candidate generation and review stages, but preserve Synanton mention/assertion/entity lifecycle separation.
- **Temporal conflict queue**: adapt "unknown end", supersedes, and conflict review with Synanton's provenance model.

### Reject

- Replacing Syntology or Synanton's ontology releases with Utopia's ontology format or tables.
- A single workspace-wide chat model with global reasoning as the only routing model.
- Prompt-only JSON as if it were provider-enforced structured output.
- Post-hoc-only alignment as a complete substitute for all STP-guided extraction; it loses implicit/typed facts in measured prototypes.
- Automatic irreversible entity merges or automatic ontology adoption.
- Model-authored offsets, hashes, source identity, or provenance.

### Investigate further

- Multi-ontology documents and per-document ontology selection.
- Negation, modality, attribution, conditionality, and conflicting assertions.
- Temporal reasoning over valid/attestation/record axes at Synanton scale.
- Derived-fact provenance and contradiction handling under ontology evolution.
- How an STP release and an ontology release compose without forcing re-extraction.

## 8. Gap analysis

| Gap | Utopia position | Synanton implication |
|---|---|---|
| Assertion lifecycle | Open statements, facts, evidence, supersedes, conflicts; negation/modality partly represented through qualifiers/status rather than formal logic | Synanton needs an explicit assertion lifecycle distinct from facts and model candidates |
| Ontology alignment | Strong signature cache and human decisions | Synanton lacks a production signature workbench and alignment release identity |
| Entity identity | Strong deterministic/resolution/audit path | Synanton must preserve mention vs assertion participant vs canonical entity separation |
| Temporal semantics | Three axes, supersedes, unknown ends, conflicts | Synanton must adapt to immutable source/canonical versioning |
| Competency questions | Implemented proposal/acceptance/regression loop | Synanton can reuse as ontology-release acceptance, but must bind to Syntology |
| Graph provenance | Evidence, derived premises, source origin | Synanton needs provider/model provenance separated from evidence identity |
| Canonical evidence | Character offsets and quote location | Synanton must keep UTF-16 canonical binder and deterministic fail-closed validation |
| Model operations | Single model/global effort; routing not implemented | Synanton's manifest/authorization harness is ahead; do not regress it |
| Evaluation | Decision-record measurements; no Gold v2 harness | Synanton Gold v2/replay remains the authoritative evaluation path |

## 9. Proposed conceptual models A, B, C

The Option C design contract is developed in
[`docs/implementation/it-books/option-c-architecture.md`](../implementation/it-books/option-c-architecture.md).

### A. Ontology-guided extraction

```mermaid
flowchart LR
  STP[STP / ontology slice] --> P[Prompt with ontology]
  P --> M[Model emits typed facts]
  M --> V[Evidence validation]
  V --> TG[Typed graph]
```

The model sees the ontology and writes facts already bound to classes/properties. Pros: fewer post-hoc alignment decisions; direct typed output; useful for narrow, stable, deterministic tracks. Cons: measured faithfulness loss when properties are in the prompt; binding errors induced by candidate lists; ontology change requires re-extraction; implicit facts are not represented; provider/runtime coupling.

Utopia's historical measurements argue against making this the default: open statements were 97.9–98.6% judged as stated, while bound facts were 74.4–79.8%; binding after the fact recovered 5.6% of gold facts against 15.3% for bound extraction (`docs/decisions/0044-...:19-40`). The measurements are historical and not reproduced here.

### B. Ontology-independent assertions followed by alignment

```mermaid
flowchart LR
  STP[No ontology in extraction] --> M[Open assertion extraction]
  M --> OG[Open graph with evidence]
  OG --> AL[Post-hoc signature alignment]
  AL --> TG[Typed graph]
  O[Ontology] --> AL
```

This is Utopia's implemented default. Pros: extraction is stable across ontology versions; statements remain faithful to source; alignment is cached and independently versioned; ontology change re-aligns only affected signatures; typed graph can be recomputed. Cons: alignment loses implicit facts; post-hoc binding cost; signatures need a review workbench; ontology-independent extraction may not know which distinctions matter.

### C. Hybrid STP-guided extraction with independently versioned alignment

```mermaid
flowchart LR
  SCEP[SCEP canonical source] --> STP[Semantic Task Profile<br/>task scope, evidence contract,<br/>candidate vocabulary, no property binding]
  STP --> M[Semantic-only extraction]
  M --> B[Deterministic evidence binder]
  B --> OG[Open assertion store<br/>ontology-independent]
  OG --> AL[Versioned alignment<br/>signature decisions]
  O[Ontology release] --> AL
  AL --> TG[Typed graph materialisation]
  TG --> G[Graph projection / retrieval]
  O --> STP
  GOLD[Gold v2 / evaluator] -. evaluates .-> M
```

Recommended boundary:

- STP guides **what kind of task** is being done, which track/scope, which evidence contract, and which candidate vocabulary may help. It does not write property bindings on the model's behalf.
- The model still emits semantic assertions with exact source surfaces/quotes, not offsets or ontology IDs.
- The deterministic binder establishes canonical evidence and stores open assertions.
- Alignment is a separate operation with its own version and cache; it binds signatures to the ontology and materialises typed facts.
- Typed facts retain both the open assertion/evidence identity and the alignment/ontology release that produced them.
- Gold v2/evaluator scores semantic quality, evidence binding, and alignment separately.

Why C: it keeps Utopia's strongest measured boundary (open, faithful assertions; ontology-independent extraction), uses STP to reduce the alignment/recall gap for known tasks, and prevents ontology evolution from forcing re-extraction. Option A remains appropriate only for structural/metadata tracks where deterministic structure or a narrow closed vocabulary makes ontology-guided extraction reliable.

## 10. Controlled experiment proposal (offline design only)

**Question:** Does STP-guided extraction preserve Synanton evidence and improve occurrence/type recall without forcing ontology binding at write time, compared with open extraction and ontology-guided extraction?

**Scope:** Gold v2 revision 3 lexical set (50 occurrences, 44 positive), plus synthetic structural/metadata and adversarial cases. Frozen GLM/Luna runs are baselines; Gold rev3 is immutable. No inference in the first experiment.

**Design:**

1. Offline replay of the three contracts using synthetic model outputs or frozen outputs:
   - A: ontology-slice-guided candidates/typed facts.
   - B: open assertions then signature alignment.
   - C: STP-guided open assertions, then versioned alignment.
2. Fix corpus, chunking, evidence binder, evaluator, and Gold digest across arms.
3. Vary only the extraction/alignment contract.
4. Use deterministic regex and frozen V3 Luna output as controls.

**Metrics:**

- occurrence recall and additional-occurrence recall;
- exact-surface accuracy;
- type accuracy;
- evidence resolution and ambiguity;
- alignment signature precision/recall/no-match;
- typed-fact precision/recall against Gold;
- unscored/unannotated candidates;
- re-extraction vs re-alignment counts on an ontology change;
- competency-question answers where available;
- token/cost/latency only if inference is separately authorized.

**Artifacts:** prompts, schemas, STP/ontology versions, evidence binder version, Gold digest, evaluator version, manifests, raw candidates, evaluated output, checksums.

**Stop/go:** If offline A/B/C cannot preserve evidence or improve recall without unacceptable over-production, do not run inference. If C passes offline, prepare a separate provider preflight and explicit authorization. No experiment is executed by this report.

## 11. Risks and open decisions

- **Multi-ontology documents:** which ontology/STP applies to a chunk, and whether alignment can change per document.
- **Conflicting assertions:** open statements may contradict; alignment must not erase conflict.
- **Negation, modality, attribution, conditionality:** qualifiers are not formal semantics; typed graph needs an explicit representation.
- **Temporal facts:** valid/attestation/record axes need Synanton identity/versioning rules.
- **Ontology evolution:** independent alignment version is essential; re-extraction must not be the default.
- **Entity identity:** merge/split must remain reversible and auditable; mention, assertion participant, and canonical entity are distinct.
- **Evidence:** UTF-16 canonical binding and quote validation stay Synanton-owned.
- **Model operations:** do not regress to a single global model; preserve provider profiles, caps, manifests, and authorization.
- **Benchmark contamination:** do not tune STP/Gold on the same frozen evaluation; separate prompt-contract tests from model-quality tests.
- **Gold expansion:** unmatched candidates may be valid unannotated knowledge; do not relabel them as false positives without adjudication.

## 12. Implementation recommendations

1. **Synanton open assertion schema + evidence binder** — extend the semantic-only contract to open assertions with exact surfaces, quotes, qualifiers, and time words; no ontology IDs.
2. **Gold v2 expansion and policy resolution** — exact surfaces, repeated occurrences, combined expressions, and type-policy conflicts before further model runs.
3. **STP compiler** — versioned task profile for structural/metadata/lexical tracks; scope, evidence contract, candidate vocabulary, no property binding.
4. **Alignment workbench** — signature identity, basis fingerprint, null/no-match, human override, versioned alignment release.
5. **Competency questions and regression cases** — ontology proposals and release acceptance, adapted to Syntology.
6. **Entity resolution** — deterministic candidates, review/adjudication, reversible merge/split, identity lineage.
7. **Temporal/provenance graph** — valid/attestation/record axes and derived-fact premises.
8. **Offline A/B/C experiment** — only after the above boundaries are tested; then separately preflight any inference.

No production implementation, ontology change, Gold mutation, provider call, GPU allocation, K8S operation, or Utopia modification is part of this report.

## 13. Source index

Primary Utopia references:

- `crates/utopia-extract/src/open.rs:52-106`, `:108-209`, `:255-280`, `:590`
- `crates/utopia-server/src/extraction.rs:3-8`, `:109-120`, `:177-...`
- `crates/utopia-server/src/extraction_open.rs:103-126`, `:277-680`, `:800-...`, `:1019-1182`
- `crates/utopia-extract/src/align.rs:62-93`, `:102-140`, `:175-190`
- `crates/utopia-extract/src/phrase_align.rs:132-181`, `:202-266`, `:269-290`
- `crates/utopia-extract/src/ontology_agent.rs:119-150`, `:152-260`, `:303-...`
- `crates/utopia-extract/src/question_agent.rs:46-...`
- `crates/utopia-extract/src/errata.rs:34`, `:252`
- `crates/utopia-extract/src/implication.rs:36`, `:205`
- `crates/utopia-extract/src/time.rs:360`
- `crates/utopia-extract/src/lib.rs:260-335`
- `crates/utopia-server/src/type_resolution.rs:647`
- `crates/utopia-store/src/resolution.rs:324`, `:498`, `:914`, `:2194`, `:2550`
- `crates/utopia-server/src/adjudication.rs:17-19`, `:172`, `:252`
- `crates/utopia-store/src/temporal.rs:34-...`, `:70-...`, `:395`, `:854`
- `crates/utopia-store/src/graph.rs:294`, `:1103`, `:1437-1500`
- `crates/utopia-reason/src/ontology.rs:91`
- `crates/utopia-ingest/src/provenance.rs:11-71`
- `crates/utopia-core/src/models.rs:509-540`
- `crates/utopia-server/src/llm_util.rs:12-24`
- `crates/utopia-llm/src/lib.rs:1-13`, `:443-...`, `:549-559`

Decision/design references:

- `docs/decisions/0044-the-ontology-is-a-view-over-what-documents-say.md:19-69`
- `docs/decisions/0053-a-phrase-decision-records-the-inputs-it-considered.md:37-70`
- `docs/decisions/0061-the-ontology-is-proposed-from-the-open-graph-and-judged-by-its-questions.md:13-31`
- `docs/decisions/0067-each-task-chooses-its-model.md:3`, `:13-27`
- `docs/design/extraction.md`
- `docs/design/ontology.md`
- `docs/design/identity.md`

All Utopia references are to commit `04b5e2418d9b5e7370fc037c8c629b2e9c7cefa9`. Historical measurements are quoted from decision records and were not rerun.
