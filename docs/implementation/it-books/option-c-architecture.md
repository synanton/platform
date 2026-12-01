# Option C: Evidence-Grounded Assertions and Versioned Ontology Alignment

**Status:** Proposed architecture for `synanton/platform#1062`. Design and offline-contract only.
**Inputs:** Utopia comparative report (`docs/research/utopia-comparative-architecture.md`, snapshot `04b5e241...`), Gold v2 policy, semantic-only extraction contract, V3 failure attribution.
**Non-goals:** production implementation, model inference, ontology changes, Gold mutation, or graph redesign.

## 1. Four lifecycles

| Layer | Owns | Must not own |
|---|---|---|
| Source interpretation | What the document appears to assert: exact surfaces, quotes, entities, relation phrases, qualifiers, modality, polarity, attribution, uncertainty, temporal words | Ontology classes/properties, canonical entity identity, accepted truth, graph facts |
| Evidence | Ontology-independent assertion records: assertion identity, canonical source identity, deterministic UTF-16 evidence, provenance, lifecycle, unresolved references | Semantic acceptance, ontology binding, entity resolution |
| Ontology interpretation | Versioned alignment of an assertion to a specific ontology release: classes, properties, relation direction, constraints, confidence, rationale, conflicts | Rewriting the source assertion or its evidence; entity identity; graph materialisation |
| Governed knowledge | Entity resolution, adjudication, accepted facts, temporal semantics, derived facts with explicit premises | Untraceable inference, model-authored evidence, silent overwrite of history |

An **ontology-independent assertion is not yet a knowledge-graph fact**. Re-alignability is the central property: the same immutable assertion/evidence set can be interpreted against multiple ontology releases without re-extracting the source.

## 2. Invariants

1. SCEP remains the only production parsing and canonicalization plane.
2. Canonical evidence is the versioned canonical-text projection with UTF-16 half-open ranges.
3. Models do not author offsets, hashes, source identities, assertion identities, ontology IDs, entity IDs, or graph fact IDs.
4. Every assertion is evidence-bound before it can be reviewed or aligned.
5. Alignment never mutates an assertion or its evidence.
6. An accepted assertion can have multiple alignment candidates, but materialisation must select an explicit, versioned alignment.
7. Lifecycle changes are append-only events; current state is a projection, not a destructive overwrite.
8. Governed graph facts retain the assertion, alignment, ontology release, evidence, and any inference premises that produced them.
9. Gold v2 and historical run artifacts remain immutable.
10. Provider profiles, budgets, manifests, and authorization remain separate from this architecture.

## 3. Architecture map

```mermaid
flowchart LR
  SCEP[SCEP canonical source] --> STP[STP release<br/>task scope and evidence contract]
  STP --> EX[Semantic extraction<br/>no ontology binding]
  EX --> BIND[Deterministic evidence binder]
  BIND --> A[Assertion store<br/>ontology-independent records]
  A --> ALIGN[Versioned alignment]
  O[Ontology / Syntology release] --> ALIGN
  A --> ER[Entity resolution]
  ALIGN --> MAT[Materialisation]
  ER --> MAT
  MAT --> K[Governed graph facts]
  K --> R[Reasoning / derived facts]
  R --> Q[Retrieval and graph views]
```

The source interpretation, assertion record, alignment, and graph fact are separate lifecycle objects with separate identities.

## 4. Assertion identity and schema

### 4.1 Identity

Proposed:

```text
assertionId = "syn:assertion:" + sha256(canonical_json({
  sourceDocumentId,
  sourceVersion,
  canonicalProjection: {projectionId, contractId, contractVersion, digest},
  sourceFormat,
  chunkId,
  evidence: {quote, subjectSpan, relationSpan, objectSpan},
  assertionPayload: {subject, relationPhrase, object/value, qualifiers, modality, polarity, attribution, uncertainty}
}))
```

- Stable across ontology alignment, entity resolution, graph materialisation, ontology release changes, and re-extraction when the source identity, evidence, and assertion payload are unchanged.
- Changes when the source version, evidence, or assertion payload changes.
- Does not include model provider, prompt version, extraction generation, ontology release, entity ID, alignment ID, or graph fact ID.
- Model/prompt/configuration provenance is recorded on the assertion record but is not identity-bearing.
- A changed source version produces a new assertion occurrence. A changed interpretation of the same immutable source occurrence preserves assertion identity.
- A correction that changes the source assertion is a **new assertion** with `supersedes` pointing to the prior assertion; the prior record remains.

### 4.2 Record

```json
{
  "assertionId": "syn:assertion:...",
  "source": {
    "documentId": "...",
    "sourceVersion": "...",
    "canonicalProjection": {"projectionId": "...", "contractId": "...", "contractVersion": "1", "digest": "sha256:..."},
    "chunkId": "..."
  },
  "evidence": {
    "quote": "...",
    "assertionSpan": [start, end],
    "subjectSpan": [start, end],
    "relationSpan": [start, end],
    "objectSpan": [start, end]
  },
  "assertion": {
    "subject": {"surface": "...", "mentionId": "..."},
    "relationPhrase": "...",
    "object": {"kind": "entity", "surface": "...", "mentionId": "..."},
    "value": null,
    "qualifiers": {},
    "modality": "ASSERTED",
    "polarity": "POSITIVE",
    "attribution": null,
    "uncertainty": null,
    "timeExpressions": []
  },
  "producer": {"kind": "MODEL", "id": "...", "generation": "...", "configurationDigest": "sha256:..."},
  "lifecycle": {"status": "CANDIDATE", "supersedes": null, "events": []}
}
```

`subject.mentionId` and `object.mentionId` identify textual mentions, not canonical entities. Ontology class/property IDs are absent. The record may carry `normalizedMeaning` as derived metadata only if it is explicitly not identity-bearing.

## 5. Lifecycle transitions

States:

- `CANDIDATE` — produced by extraction, evidence not yet validated.
- `REVIEWED` — evidence valid and a review has occurred; not necessarily accepted.
- `ACCEPTED` — human/system accepts the assertion as a faithful source assertion.
- `REJECTED` — not accepted as a source assertion.
- `DISPUTED` — conflicts or unresolved evidence/interpretation prevent acceptance.
- `SUPERSEDED` — replaced by a later assertion; retained with lineage.
- `RETRACTED` — withdrawn; retained with reason.

Allowed transitions are append-only events:

```mermaid
stateDiagram-v2
  [*] --> CANDIDATE
  CANDIDATE --> REVIEWED: evidence_validated
  CANDIDATE --> REJECTED: evidence_invalid
  REVIEWED --> ACCEPTED: human_accept
  REVIEWED --> REJECTED: human_reject
  REVIEWED --> DISPUTED: conflict
  ACCEPTED --> DISPUTED: conflict
  ACCEPTED --> SUPERSEDED: correction
  ACCEPTED --> RETRACTED: retraction
  DISPUTED --> ACCEPTED: resolution
  DISPUTED --> REJECTED: resolution
  DISPUTED --> SUPERSEDED: correction
```

No state transition overwrites the prior state or evidence. Each transition is an event with actor, timestamp, reason, and optional replacement assertion ID.

## 6. Alignment records and multiple ontologies

Proposed identity:

```text
alignmentId = "syn:alignment:" + sha256(canonical_json({
  assertionId,
  ontologyRelease: {ontologyId, releaseId, releaseDigest},
  stpRelease: {stpId, version, digest},
  alignmentRelease: {alignmentId, version, digest},
  alignmentPolicyVersion,
  interpretation: {subjectClass, property, direction, objectClass/value, constraints}
}))
```

Alignment record fields:

- assertion ID;
- ontology release identity and digest;
- STP release identity and digest;
- alignment release/version and digest;
- subject class, property, direction, object class/value, constraints;
- confidence, rationale, and basis fingerprint;
- status: `CANDIDATE`, `ACCEPTED`, `REJECTED`, `DISPUTED`, `SUPERSEDED`;
- execution provenance: alignment producer kind/id, configuration digest, run ID, timestamps;
- reviewer, timestamps, supersedes, and conflicts;
- evidence references copied from the assertion, never rewritten.

Rules:

1. One assertion may have multiple alignment records across ontology releases.
2. Within one ontology release and alignment policy, an accepted alignment is unique; incompatible candidates become `DISPUTED`.
3. Multiple valid interpretations across different ontology releases are not contradictions. They are separate alignment records and separate graph views.
4. A no-match/unresolved alignment is stored, not omitted.
5. A new ontology release creates new alignment records; the assertion and evidence remain unchanged.
6. A new alignment execution never overwrites an older record; it adds a new alignment run/provenance entry.
7. Materialisation selects an explicit ontology release + alignment release pair.

This supports mixed-ontology documents without duplicating source evidence.

## 7. Temporal semantics

Four times must be distinct:

| Time | Meaning |
|---|---|
| Valid time | When the asserted relationship or state holds in the world |
| Attested time | When the source document says it holds, or the source's stated date |
| Recorded time | When Synanton recorded the assertion or accepted it |
| Interpretation time | When a particular alignment/ontology release interpreted the assertion |

- Temporal corrections are new assertions/alignment events linked by `supersedes`; they do not rewrite prior evidence.
- `validTime` may be a point, interval, unknown, or open interval; precision is explicit.
- `attestedTime` belongs to the source assertion; `recordedTime` belongs to Synanton's evidence/acceptance event; `interpretationTime` belongs to the alignment release.
- A graph fact carries valid, attested, recorded, and interpretation provenance.

## 8. Materialisation contract

A graph fact may be produced only when:

1. the assertion has valid canonical evidence and `ACCEPTED` assertion lifecycle;
2. an alignment for the selected ontology release is `ACCEPTED`;
3. entity resolution has resolved participants, or the object is an accepted literal;
4. the selected ontology/alignment releases are explicit and immutable;
5. the materialisation policy permits the alignment and temporal range.

Fact record:

```json
{
  "factId": "syn:fact:...",
  "assertionId": "syn:assertion:...",
  "alignmentId": "syn:alignment:...",
  "ontologyRelease": {"releaseId": "...", "releaseDigest": "sha256:..."},
  "alignmentRelease": {"version": "...", "digest": "sha256:..."},
  "subjectEntityId": "...",
  "propertyId": "...",
  "objectEntityId": "...",
  "objectValue": null,
  "validTime": {"from": "...", "to": "...", "precision": "..."},
  "attestedTime": "...",
  "recordedTime": "...",
  "interpretationTime": "...",
  "evidence": ["..."],
  "derived": false,
  "premises": [],
  "status": "ACCEPTED"
}
```

Derived facts additionally carry the rule ID and premise assertion/fact IDs. Every derived fact remains traceable to its evidence and interpretation release. No untraceable inferred fact is permitted. Rejected or disputed assertions/alignments cannot be premises; only accepted premises under the selected ontology/alignment release may contribute.

## 9. Re-alignability acceptance test

The primary acceptance test:

> The same immutable assertion/evidence set is interpreted against two ontology releases, with no source re-extraction, and every resulting fact remains traceable to the same assertions and evidence.

Offline fixtures must cover:

1. Re-alignment across two ontology versions.
2. Multiple valid alignment candidates for one assertion across ontologies.
3. Incompatible alignments within one ontology release → `DISPUTED`, not silent selection.
4. No-match/unresolved alignment retained.
5. Temporal correction and supersession without evidence loss.
6. Entity-resolution ambiguity preventing materialisation.
7. Derived fact with explicit premises.
8. Evidence digest preservation across re-alignment.

These are contract tests, not model-quality tests.

## 10. A/B/C experiment design

No inference is executed here.

| Arm | Contract |
|---|---|
| A | Ontology-guided extraction: ontology slice in the prompt; model emits typed facts |
| B | Ontology-independent assertions then post-hoc alignment |
| C | STP-guided extraction with ontology-independent assertions and separately versioned alignment |

Controlled design:

- Fix source, chunks, canonical evidence, evaluator, and Gold digest.
- Use adjudicated Gold v2 for regression scoring, but keep exhaustive candidate discovery separate from the limited Gold inventory.
- Use synthetic or frozen extraction outputs for the first offline comparison; no provider calls.
- Measure semantic coverage, occurrence recall, additional-occurrence recall, exact-surface accuracy, type accuracy, evidence validity, ambiguity, alignment quality, graph fact precision/recall, operational complexity, and re-alignment/re-extraction counts.
- Do not compare only one F1; report evidence, interpretation, and knowledge separably.

Stop/go: C must preserve evidence and improve interpretation without unacceptable over-production before a model preflight is proposed.

## 11. Open decisions and risks

- Exact assertion identity inputs and correction semantics.
- Event-log storage and projection consistency.
- Review ownership and allowed human/model transitions.
- Multi-ontology selection per document/chunk and per graph view.
- Entity-resolution linkage and irreversible-merge safeguards.
- Temporal precision, unknown endpoints, and conflict adjudication.
- Derived-fact rule language and premise retention.
- STP/ontology/alignment release coordination.
- Migration from current graph projection without parallel truth.
- Gold expansion and candidate-discovery separation.

## 12. Implementation sequence (design-gated)

1. Assertion schema + lifecycle state machine.
2. Alignment schema + ontology/STP/alignment release identities.
3. Offline re-alignment fixtures and contract tests.
4. Materialisation contract + fact provenance.
5. A/B/C offline comparison.
6. Review architecture; only then propose incremental implementation issues.

## 13. Executable conformance suite

The design invariants are executable in `tools/knowledge-annotation/option_c_contract.py`
and `test_option_c_contract.py`:

- assertion identity is independent of model/prompt/generation and changes with source version;
- evidence is unchanged by lifecycle transitions;
- re-alignment across ontology versions preserves assertion identity;
- alignment reruns retain identity and separate run provenance;
- same-release incompatible accepted interpretations are conflicts;
- cross-release interpretations are distinct;
- derived facts require accepted premises and an accepted alignment.

These are contract tests, not production code or model-quality tests.

No production code, ontology change, Gold mutation, model inference, provider spend, GPU, or K8S operation is part of this design task.
