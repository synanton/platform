# V6-B Resolver Input Contract — Eligible Mentions and Producer Boundaries

**Status:** Draft for owner review. Contract/design only.
**Issue:** [#997](https://github.com/synanton/platform/issues/997)
**Parent:** [#996 — V6-B preparation](https://github.com/synanton/platform/issues/996)
**Contract version:** `v6b-resolver-input-v1`
**Date:** 2026-11-28
**Scope:** IT Books `synthetic-ingestion-v1`, V6-B canonical-resolution input eligibility.

**Hard status:** V6-A remains **FAILED**. V6-B execution is **NOT AUTHORIZED**. This draft does not authorize a run, production wiring, persistence changes, or resolution promotion.

**Normative language:** `MUST`, `MUST NOT`, `SHOULD`, `SHOULD NOT`, and `MAY` are used as defined in RFC 2119.

---

## 1. Purpose and boundary

This contract defines exactly which extracted records may enter V6-B canonical resolution and how ineligible records are disposed of **before** resolution.

It defines:

- the authoritative input population;
- the accepted record type and required fields;
- eligibility by producer track and semantic type;
- pre-resolution handling of invalid, unclassified, ambiguous, out-of-scope, and duplicate candidates;
- the boundary between authoritative V6-B input and exploratory replay;
- stable mention identity and idempotency;
- a machine-readable input schema and examples;
- acceptance mapping and no-authorization constraints.

It does **not** define:

- candidate ranking, match thresholds, or final `RESOLVED` / `AMBIGUOUS` / `UNRESOLVED` policy — owned by #998;
- evidence, identity, ontology-release, or provenance acceptance beyond the input fields needed here — owned by #999;
- resolver implementation, test harness, or fixtures — owned by #1000;
- exploratory replay — owned by #1001;
- V6-B acceptance criteria or execution preflight — owned by #1002;
- production consumer wiring, activation flags, persistence schema, graph writes, relation promotion, ontology validation, or retrieval.

The contract is evaluation-facing. It does not specify where code lives or how a resolver is activated.

---

## 2. Terms and references

### 2.1 Terms

| Term | Meaning |
|---|---|
| Candidate | An extracted record produced by a provider and evaluated by V6-A. A candidate is not automatically an accepted mention. |
| Accepted mention | A mention explicitly enumerated as `ACCEPTED` in a V6-A acceptance manifest bound to the same source, canonical projection, extraction input, span, and semantic type. |
| Eligible record | A `V6BMentionInputRecord` that passes every admission rule in this contract. |
| Authoritative V6-B input | An input whose records are all V6-A-accepted eligible lexical mentions. Only this input may contribute to a V6-B acceptance claim. |
| Experimental replay | A separate, non-authoritative use of captured candidates, including V6-A3 captures. It is not V6-B input and cannot satisfy V6-B prerequisites. |
| Canonical projection | The SCEP `canonical-text` projection with contract `synanton.canonical-text`, version `1`, UTF-8 encoding, NFC normalization, LF line endings, and lossless outcome. |
| Canonical half-open UTF-16 span | A range `[start, end)` measured in UTF-16 code units over the canonical projection text, where `start` is inclusive and `end` is exclusive. |
| Mention identity | The stable identity of a source occurrence. It is not a canonical entity identity. |
| Canonical identity | A resolver-assigned canonical entity identity. It is not a mention identity and MUST NOT be used as one. |
| Producer track | The producer responsible for the record: structural, metadata, lexical, table structure, relation, or unknown. |
| Semantic type | The V6-A-accepted ontology/type label for the mention, not a fresh provider proposal. |
| Evidence-valid | The record’s source identity, canonical projection identity/digest, span bounds, surface slice, extraction execution/generation, and V6-A acceptance binding are all present and consistent. |
| Input disposition | The pre-resolution decision: `ACCEPTED`, `DUPLICATE`, `REJECTED`, `EVIDENCE_INVALID`, or `NOT_ELIGIBLE`. |
| Resolver outcome | The post-admission resolution decision owned by #998: `RESOLVED`, `AMBIGUOUS`, or `UNRESOLVED`. |

### 2.2 Normative references

- `evaluation/it-books/synthetic-ingestion-v1/gold/manifest.json`
- `evaluation/it-books/synthetic-ingestion-v1/investigations/v6a3/README.md`
- `tools/it-books-synthetic/v6a_eval.py`
- `tools/it-books-synthetic/V6A_EVALUATOR.md`
- `docs/implementation/it-books/synthetic-ingestion-run-v6a-preflight.md`
- `evaluation/it-books/synthetic-ingestion-v1/results/run-v6a3/`
- `java/extraction-contract/src/main/proto/synanton/extraction/v1/extraction_payload.proto`
- `java/synflux/src/main/java/org/synanton/synflux/chunking/CanonicalTextEvidence.java`
- `docs/implementation/it-books/p1-structural-contract.md`
- `docs/planning/extracted-mention-graph-contract.md`
- `docs/implementation/it-books/a8-deterministic-resolution.md`
- `docs/implementation/content-extraction-plane/source-span-consumer-migration.md`
- Issues #996, #997, #998, #999, #1000, #1001, #1002.

---

## 3. Authoritative V6-B input versus experimental replay

### 3.1 Mode boundary

| Mode | Is this V6-B input? | V6-A acceptance required? | Authoritative? | Permitted use |
|---|---|---|---|---|
| `AUTHORITATIVE` | Yes | Yes, per mention | Yes | V6-B contract/acceptance work |
| `EXPERIMENTAL_REPLAY` | No | No | No | Offline #1001 replay of immutable V6-A3 captures only, clearly labelled non-authoritative |

V6-B itself has **one authoritative mode**. It has no experimental acceptance mode.

A separate experimental replay profile exists only to satisfy #996’s allowance for non-authoritative, offline exploration. Its outputs:

- MUST be labelled `EXPERIMENTAL_NON_AUTHORITATIVE`;
- MUST NOT be described as V6-B results or V6-B acceptance;
- MUST NOT be used to satisfy V6-B input prerequisites;
- MUST NOT promote, persist, or graph any canonical identity;
- MUST NOT contribute to scoring, gold, ontology, or historical artifacts.

### 3.2 Authoritative population

An authoritative V6-B input MUST contain only records that satisfy **all** of the following:

1. The record is enumerated in a V6-A acceptance manifest whose `gateStatus` is `PASS`.
2. The acceptance manifest is bound to the same source document/version/digest, canonical projection identity/digest, extraction input, and evaluation mode.
3. The record’s `mentionId`, canonical span, surface, and semantic type match the manifest’s accepted entry exactly.
4. The record’s producer track is `LEXICAL`.
5. The record’s semantic type is in the V6-B v1 allowlist.
6. The record’s evidence is valid.
7. The record’s identity is stable and non-conflicting.

A V6-A overall `PASS` alone is **not sufficient**. V6-B MUST require per-mention enumeration, because a passing selected-occurrence evaluation may still contain unclassified or unaccepted candidate noise.

### 3.3 Experimental replay population

Experimental replay MAY use immutable V6-A3 captures or other non-authoritative candidates, but:

- it MUST set an explicit non-authoritative label;
- it MUST preserve the V6-A3 artifact unchanged;
- it MUST report every ineligible record with an explicit reason;
- it MUST NOT treat exploratory outcomes as V6-B outcomes;
- it MUST NOT use exploratory outcomes as evidence that V6-A passed.

See §11 for the V6-A3 statement.

---

## 4. Accepted input record type and required fields

### 4.1 Record type

The accepted record is `V6BMentionInputRecord`, contained in a `V6BResolverInput` envelope.

A record is a **typed, evidence-bound lexical mention**, not a raw provider candidate.

### 4.2 Required and optional fields

**Normative evidence authority:** [`evidence-provenance.md`](evidence-provenance.md) §§3, 5, and 6 defines the single authoritative evidence/provenance schema. The table and illustrative schema in this section are a presentation subset for input eligibility. Authoritative records MUST satisfy the complete evidence contract. If this section and `evidence-provenance.md` differ, `evidence-provenance.md` is normative.

| Group | Required fields | Optional fields | Contract meaning |
|---|---|---|---|
| Envelope | `schemaVersion`, `inputMode`, `run`, `inputDigest`, `mentions` | `resolutionContext` | Input identity and shared run binding. |
| Run | `runId`, `tenantId`, `source`, `canonicalProjection`, `extraction`, `v6aAcceptance` | — | Authoritative run, source, projection, extraction, and V6-A acceptance binding. |
| Mention identity | `mentionId`, `surface`, `semanticType`, `producerTrack` | `surfaceDigest` | Stable occurrence identity and accepted semantics. |
| Source | `source.tenantId`, `source.connectorId`, `source.sourceId`, `source.resourceId`, `source.documentId`, `source.versionId`, `source.digest`, `source.mediaType`, `source.registeredVersionVerified` | `source.sourceRevision` | Full registered source identity per `evidence-provenance.md` §3.1. |
| Canonical projection | `projectionId`, `contractId`, `contractVersion`, `format`, `outcome`, `digest`, `canonicalTextId`, `encoding`, `normalization`, `normalizationProfile`, `normalizationVersion`, `lineEndings` | — | Canonical projection identity and digest. |
| Span | `start`, `end`, `unit`, `coordinateSpace`, `boundary`, `normalization`, `lineEndings` | — | Canonical half-open UTF-16 span. |
| Extraction | `executionId`, `generation`, `provider`, `providerVersion`, `engine`, `engineVersion` | `providerRecordId`, `modelId`, `promptVersion`, `schemaVersion`, `schemaDigest`, `extractedAt` | Full extraction provenance per `evidence-provenance.md` §§3.5, 5. |
| Ontology | `ontologyId`, `releaseId`, `releaseDigest` | `environmentDeviation` | Explicit pinned ontology release, no default fallback. |
| Provenance | configuration digest, matching policy, normalization policies, source/canonical/execution identities | — | See `evidence-provenance.md` §§5–6. |
| V6-A acceptance | `decision`, `acceptanceId`, `evaluatorVersion`, `acceptanceManifestDigest`, `acceptedSpan`, `acceptedType`, `evidenceValid` | — | Per-mention V6-A acceptance binding. |
| Context | — | `text`, `window.start`, `window.end`, `chunkId`, `sectionPath` | Optional context. It cannot rescue invalid evidence or expand eligibility. |
| Integrity | — | `recordDigest` | Optional canonical record digest for deduplication and audit. |

### 4.3 Field invariants

The following are normative:

1. `surface` MUST equal the canonical projection slice `canonicalText[start:end]` in UTF-16 code units.
2. `surface` MUST NOT be trimmed, case-folded, normalized away from the canonical slice, or reconstructed from provider text.
3. `span.end` MUST be greater than `span.start`; the span MUST be in bounds and non-empty.
4. `span.unit` MUST be `UTF16_CODE_UNIT`; `span.coordinateSpace` MUST be `CANONICAL_TEXT`; `span.boundary` MUST be `HALF_OPEN`.
5. `span.normalization` MUST be `NFC`; `span.lineEndings` MUST be `LF`.
6. `canonicalProjection.digest` MUST match the canonical projection bytes and MUST equal the `canonicalTextId` digest component.
7. `canonicalProjection.canonicalTextId` MUST equal `ct-v1:` followed by `canonicalProjection.digest`.
8. The mention-level `source` and `canonicalProjection` MUST equal the run envelope values. Repetition is required for record self-containment and tamper detection.
9. `semanticType` MUST equal `v6a.acceptedType`. It is the accepted type, not a fresh proposal.
10. `producerTrack` MUST be `LEXICAL` in authoritative mode.
11. `extraction.executionId` and `extraction.generation` MUST be present and MUST match the acceptance manifest’s extraction binding.
12. `v6a.decision` MUST be `ACCEPTED`; `v6a.evidenceValid` MUST be `true`.
13. `v6a.acceptanceManifestDigest` MUST equal `run.v6aAcceptance.acceptanceManifestDigest`.
14. `v6a.acceptedSpan` MUST equal the record’s `span`; `v6a.acceptedType` MUST equal `semanticType`.
15. `context`, if present, MUST be consistent with the canonical projection and MUST NOT be used to establish eligibility, identity, span, or type.
16. Unsupported units, source-byte offsets supplied as canonical offsets, search-derived offsets, or guessed offsets MUST be rejected. No text search or reparse may reconstruct a missing span.

### 4.4 V6-A acceptance manifest

The authoritative input depends on an evaluation-only `V6AAcceptanceManifest` with at least:

| Field | Meaning |
|---|---|
| `schemaVersion` | `v6a-acceptance-v1` |
| `gateStatus` | Must be `PASS`. |
| `evaluatorVersion` | Exact V6-A evaluator version. |
| `evaluationRunId` | V6-A evaluation run identity. |
| `mode` | `SELECTED_OCCURRENCE` or `EXHAUSTIVE_OCCURRENCE`. |
| `sourceDigest` | Bound source digest. |
| `canonicalProjectionDigest` | Bound canonical projection digest. |
| `extractionInputDigest` | Digest of the extraction candidate set evaluated. |
| `acceptedMentions[]` | Enumerated accepted records: `acceptanceId`, `mentionId`, `surface`, `semanticType`, `span`. |
| `manifestDigest` | SHA-256 over canonicalized manifest content excluding this field. |

The acceptance manifest is a new evaluation artifact. It is not a persistence-schema change and MUST NOT be used as a production identity authority.

A non-normative shape example:

```json
{
  "schemaVersion": "v6a-acceptance-v1",
  "gateStatus": "PASS",
  "evaluatorVersion": "v6a-layered-v1",
  "evaluationRunId": "synthetic-ingestion-v1-run6b-example-v6a",
  "mode": "SELECTED_OCCURRENCE",
  "sourceDigest": "sha256:db4f2e992df82deb62578b0245eed4e99c04cb6bc16c88674820fbcb73add063",
  "canonicalProjectionDigest": "sha256:5b26f0b3e7708d4f9ec57bbc7134ed5144a4d9674a044b50ac188731f4ed30cf",
  "extractionInputDigest": "sha256:1111111111111111111111111111111111111111111111111111111111111111",
  "acceptedMentions": [
    {
      "acceptanceId": "v6a:accept:example:consensus",
      "mentionId": "v6b:mention:0000000000000000000000000000000000000000000000000000000000000000",
      "surface": "Consensus",
      "semanticType": "Concept",
      "span": {
        "start": 1489,
        "end": 1498,
        "unit": "UTF16_CODE_UNIT",
        "coordinateSpace": "CANONICAL_TEXT",
        "boundary": "HALF_OPEN",
        "normalization": "NFC",
        "lineEndings": "LF"
      }
    }
  ],
  "manifestDigest": "sha256:2222222222222222222222222222222222222222222222222222222222222222"
}
```

The example is illustrative only. It is not a V6-A result, not an acceptance record, and does not indicate that V6-A passed.

---

## 5. Eligibility by producer track and semantic type

### 5.1 Producer track eligibility

| Producer track | Authoritative eligibility | Rationale |
|---|---|---|
| `LEXICAL` | Eligible, subject to all other rules | Lexical mention extraction is the V6-B input scope. |
| `STRUCTURAL` | Ineligible by default | Book, Chapter, Section, Appendix, and heading records are structure, not lexical mentions. |
| `METADATA` | Ineligible by default | Author, Edition, Document ID, license/source/version labels, and metadata values are not lexical mentions. |
| `TABLE_STRUCTURE` | Ineligible by default | Table structure and table-heading terms require a separately approved table-aware policy. |
| `RELATION` | Ineligible | Relation candidates are not mentions and remain `NOT_EVALUATED` for V6-B input. |
| `UNKNOWN` | Ineligible | Unknown producer ownership must not enter lexical resolution. |

Structural `Book`, `Chapter`, and `Section` records and metadata records are excluded unless a **separately approved resolver use case explicitly includes them**. The presence of a `Book` or `Author` concept in a resolver catalog does not make a structural or metadata record eligible.

A separately approved use case MUST name:

- the exact record types and producer tracks;
- required fields and evidence;
- the canonical resolution target and eligibility criteria;
- why lexical resolution cannot satisfy the use case;
- the acceptance and audit artifact.

Approval MUST be recorded before implementation. No exception may use V6-A3 as authority.

### 5.2 Semantic type eligibility

V6-B v1 authoritative allowlist:

| Semantic type | Eligibility | Notes |
|---|---|---|
| `Concept` | Eligible | Primary lexical domain type. |
| `Algorithm` | Eligible | Lexical/domain type with explicit V6-A type acceptance. |
| `Book` | Ineligible | Structural/metadata producer; excluded by default. |
| `Chapter` | Ineligible | Structural producer; excluded by default. |
| `Section` | Ineligible | Structural producer; excluded by default. |
| `Author` | Ineligible | Metadata producer; excluded by default. |
| `Identifier` | Ineligible | Not a semantic knowledge mention in V6-B scope. |
| `Metric` | Ineligible | Not a semantic knowledge mention in V6-B scope. |
| `UNKNOWN` or blank | Ineligible | Must not enter resolution. |
| Other A1 types (`DataStructure`, `Database`, `DistributedSystem`, `Topic`, `Definition`) | Not enabled in v1 | May be added only by an approved resolver use case and a contract-version bump. |

### 5.3 Normative admission predicate

A record is eligible for authoritative V6-B input only if all are true:

1. `inputMode == AUTHORITATIVE`.
2. `run.v6aAcceptance.gateStatus == PASS`.
3. `run.v6aAcceptance.acceptanceManifestDigest` is present and matches the actual manifest.
4. The record’s `mentionId` is enumerated in `acceptedMentions`.
5. `v6a.decision == ACCEPTED` and `v6a.evidenceValid == true`.
6. `producerTrack == LEXICAL`.
7. `semanticType` is in the v1 allowlist.
8. Source and canonical projection identities are present, internally consistent, and match the run envelope.
9. The span is in bounds, half-open, UTF-16, and its canonical slice equals `surface`.
10. `mentionId` recomputes exactly from the formula in §8.
11. No unresolved identity or type conflict exists.
12. No structural, metadata, table-structure, relation, unclassified, or ambiguous record is present.

If any admission predicate fails, the record is not eligible. In authoritative mode, the whole input is rejected under §6.5.

---

## 6. Pre-resolution handling of candidate categories

### 6.1 V6-A tracks

| V6-A track | V6-B treatment |
|---|---|
| Structural | Validates structure/context only. Its records are not mention inputs. `Book`/`Chapter`/`Section` are excluded by default. |
| Metadata | Not a lexical mention source. Metadata labels and values are excluded by default. |
| Lexical | The only source of eligible V6-B mentions. |
| Provenance | A `PASS` is a precondition for authoritative input; provenance fields are validated per record. |
| Cross-track | A `PASS` is a precondition; metadata/structural leakage and duplicates must be absent. |
| Overall | Must be `PASS` for authoritative V6-B input. |

### 6.2 Mention-level categories before resolution

| V6-A category | Meaning | V6-B disposition | Resolver invoked? | Reason code |
|---|---|---|---|---|
| `EXACT_MATCH` | Exact canonical span and accepted type | `ACCEPTED` | Yes, if all other rules pass | — |
| `VALID_UNANNOTATED` | Valid occurrence not selected in selected-occurrence gold | `NOT_ELIGIBLE` unless enumerated in an exhaustive `POSITIVE` inventory and V6-A acceptance manifest | No | `V6B_UNCLASSIFIED` |
| `EXACT_SPAN_WRONG_TYPE` | Exact span, wrong type | `NOT_ELIGIBLE` | No | `V6B_V6A_TYPE_MISMATCH` |
| `OVERLAP_ONLY` | Intersects gold but not exact | `NOT_ELIGIBLE` | No | `V6B_OVERLAP_ONLY` |
| `EVIDENCE_INVALID` | Identity, bounds, surface, or provenance invalid | `EVIDENCE_INVALID` | No | `V6B_EVIDENCE_INVALID` or a more specific evidence code |
| `UNCLASSIFIED` | No adjudicated status | `NOT_ELIGIBLE` | No | `V6B_UNCLASSIFIED` |
| `AMBIGUOUS` | Cannot be adjudicated before resolution | `NOT_ELIGIBLE` | No | `V6B_AMBIGUOUS_INPUT` |
| `OUT_OF_SCOPE` | Belongs to another producer or track | `NOT_ELIGIBLE` | No | `V6B_OUT_OF_SCOPE` or `V6B_PRODUCER_TRACK_INELIGIBLE` |
| `INVALID_CANDIDATE` | Adjudicated negative | `NOT_ELIGIBLE` | No | `V6B_INVALID_CANDIDATE` |
| `DUPLICATE` | Same occurrence emitted more than once | `DUPLICATE` if identical; `REJECTED` if conflicting | One call for the retained record | `V6B_DUPLICATE_IDEMPOTENT` or `V6B_IDENTITY_CONFLICT` |

### 6.3 Missing type, invalid evidence, unclassified, ambiguous, out-of-scope

| Condition | Required handling |
|---|---|
| Missing `semanticType` field | Schema validation failure → `REJECTED` / `V6B_SCHEMA_VALIDATION_FAILED`. |
| Blank, `UNKNOWN`, or unsupported semantic type | `NOT_ELIGIBLE` / `V6B_TYPE_MISSING`, `V6B_TYPE_UNKNOWN`, or `V6B_SEMANTIC_TYPE_INELIGIBLE`. |
| Type differs from V6-A accepted type | `NOT_ELIGIBLE` / `V6B_V6A_TYPE_MISMATCH`. |
| Invalid evidence | `EVIDENCE_INVALID`; never converted to `UNRESOLVED` or `AMBIGUOUS`. |
| Unclassified candidate | `NOT_ELIGIBLE` / `V6B_UNCLASSIFIED`; it is not a negative judgment and MUST NOT be promoted. |
| Pre-resolution ambiguous candidate | `NOT_ELIGIBLE` / `V6B_AMBIGUOUS_INPUT`; it MUST NOT reach the resolver. |
| Out-of-scope structural/metadata/table/relation record | `NOT_ELIGIBLE` / `V6B_OUT_OF_SCOPE` or `V6B_PRODUCER_TRACK_INELIGIBLE`. |
| Missing V6-A acceptance | `NOT_ELIGIBLE` / `V6B_V6A_MENTION_NOT_ACCEPTED`. |
| V6-A gate not `PASS` | Whole input `REJECTED` / `V6B_V6A_GATE_NOT_PASS`. |

`EVIDENCE_INVALID`, `NOT_ELIGIBLE`, and `REJECTED` are input dispositions, not resolver outcomes. They MUST be preserved distinctly.

### 6.4 Duplicate versus repeated valid occurrence

| Situation | Identity result | Disposition |
|---|---|---|
| Same source, projection, span, surface, and track; same type | Same `mentionId` | Idempotent `DUPLICATE`; retain one record. |
| Same source, projection, span, surface, and track; different type | Same `mentionId`; type conflict | `REJECTED` / `V6B_TYPE_CONFLICT`. |
| Same surface and type at different canonical spans | Different `mentionId` values | Repeated valid occurrences; each may be `ACCEPTED` if individually accepted. |
| Same span but different surface | Invalid; at most one can equal the canonical slice | `EVIDENCE_INVALID` / `V6B_SURFACE_SLICE_MISMATCH`. |
| Same occurrence emitted twice with different acceptance entries | Same `mentionId`; acceptance conflict | `REJECTED` / `V6B_IDENTITY_CONFLICT`. |

Repeated valid occurrences are not duplicates. V6-B MUST NOT collapse two distinct canonical occurrences merely because their surfaces are identical.

### 6.5 Whole-input admission rule

In authoritative mode:

- If every record is `ACCEPTED` or an idempotent `DUPLICATE`, the input is `ADMITTED`.
- If any record is `REJECTED`, `EVIDENCE_INVALID`, or `NOT_ELIGIBLE`, the input is **rejected as a whole** and **zero resolver calls occur**.
- Per-record dispositions MUST still be emitted for diagnosis. The resolver MUST NOT silently drop ineligible records and then claim an authoritative result.
- A partial authoritative run is not permitted.

In experimental replay, partial admission is allowed, but every outcome MUST carry `authoritative: false` and the experimental label. Experimental partial results are not V6-B results.

---

## 7. Selected-occurrence and exhaustive lexical modes

Both V6-A lexical modes are acceptable authoritative sources, provided the acceptance manifest enumerates the accepted records.

| Mode | Authoritative V6-B input? | Eligible records | Conditions |
|---|---|---|---|
| `SELECTED_OCCURRENCE` | Yes | Only enumerated `EXACT_MATCH` records | Unclassified/unmatched candidates are excluded. |
| `EXHAUSTIVE_OCCURRENCE` | Yes | Enumerated `POSITIVE` records that pass exact span+type and evidence validation | Requires an inventory and its digest in the acceptance manifest. `NEGATIVE`, `AMBIGUOUS`, and `OUT_OF_SCOPE` records are excluded. |

Normative rules:

1. V6-B MUST read the mode from `run.v6aAcceptance.mode`.
2. In `SELECTED_OCCURRENCE`, `VALID_UNANNOTATED` and `UNCLASSIFIED` candidates MUST NOT enter authoritative input.
3. In `EXHAUSTIVE_OCCURRENCE`, `VALID_UNANNOTATED` may enter only if the inventory marks it `POSITIVE` and the V6-A acceptance manifest enumerates it.
4. Neither mode permits `EVIDENCE_INVALID`, `AMBIGUOUS`, `INVALID_CANDIDATE`, `OUT_OF_SCOPE`, `OVERLAP_ONLY`, or `EXACT_SPAN_WRONG_TYPE` records to enter.
5. The mode is not an input-eligibility escape hatch. Every record still passes the §5.3 predicate.

### 7.1 Answers to #997 required decisions 1 and 2

| Required decision | Answer |
|---|---|
| Which V6-A track/outcome categories are eligible? | Only the lexical track’s accepted `EXACT_MATCH` occurrences, plus exhaustive-mode `VALID_UNANNOTATED` occurrences that the inventory marks `POSITIVE` and the acceptance manifest enumerates. Structural and metadata records are not lexical inputs. Provenance and cross-track `PASS` are preconditions. |
| Are selected-occurrence and exhaustive lexical modes both acceptable inputs? | Yes. Both are acceptable, but only through a per-mention acceptance manifest. Selected mode excludes unclassified extras; exhaustive mode requires an adjudicated inventory. |

---

## 8. Stable mention identity and idempotency

### 8.1 Identity formula

Mention identity is deterministic and derived only from source occurrence identity. It MUST NOT use provider-generated UUIDs, list position, extraction generation, semantic type, context, or acceptance ID.

```text
occurrenceKey =
  "v6b-occurrence-v1" U+001F
  tenantId U+001F
  source.documentId U+001F
  source.versionId U+001F
  source.digest U+001F
  canonicalProjection.digest U+001F
  producerTrack U+001F
  decimal(span.start) U+001F
  decimal(span.end) U+001F
  NFC(surface)

mentionId = "v6b:mention:" + lowercase_hex(SHA-256(UTF-8(occurrenceKey)))
```

`semanticType` is intentionally excluded from identity. A type change does not create a new occurrence; it creates a type conflict if both types are submitted for the same occurrence.

`extraction.generation`, `providerRecordId`, `context`, and `v6a.acceptanceId` are intentionally excluded. Re-extraction or re-evaluation of the same occurrence must not create a new mention identity.

### 8.2 Identity rules

1. A producer MUST compute `mentionId` using the formula above.
2. A resolver MUST recompute `mentionId` and reject a mismatch as `V6B_MENTION_ID_MISMATCH`.
3. A provider record ID MAY be retained as `extraction.providerRecordId` for traceability, but it MUST NOT be used as the V6-B mention identity.
4. `mentionId` MUST NOT encode canonical identity. Canonical identity is a resolver result and remains separate.
5. Two records with the same occurrence key MUST have the same `mentionId`. If not, the input is malformed: `V6B_IDENTITY_COLLISION`.
6. Two records with different occurrence keys MUST NOT share a `mentionId`.

### 8.3 Idempotency rules

1. Replaying the same input with the same source, canonical projection, catalog, policy, and ontology versions MUST produce the same dispositions and resolver outcomes.
2. A repeated record with the same `mentionId` and identical effective fields is an idempotent `DUPLICATE`; it yields one resolver call and one outcome.
3. A repeated record with the same `mentionId` but different effective fields is a conflict and MUST be rejected; it MUST NOT be resolved twice or silently overwritten.
4. The resolver MUST key idempotency by `(tenantId, mentionId)`, not by array position.
5. If `recordDigest` is present, it MUST be the SHA-256 of the canonical JSON record excluding `recordDigest`. If absent, equality is determined by the effective fields.
6. `inputDigest` MUST be the SHA-256 of the canonical JSON document excluding `inputDigest`, using RFC 8785 JSON Canonicalization Scheme and sorting `mentions` by `mentionId`.
7. `inputDigest` and `mentionId` are identity and replay controls only. They do not authorize promotion, persistence, or graph writes.

### 8.4 Duplicate identity semantics

| Same `mentionId`? | Same type? | Same effective provenance? | Result |
|---|---|---|---|
| Yes | Yes | Yes | `DUPLICATE` / `V6B_DUPLICATE_IDEMPOTENT`; one resolver call. |
| Yes | No | — | `REJECTED` / `V6B_TYPE_CONFLICT`. |
| Yes | Yes | No | `REJECTED` / `V6B_IDENTITY_CONFLICT`. |
| No | — | — | Different occurrence; repeated valid occurrences are allowed only if canonical spans differ and each is V6-A accepted. |

### 8.5 Test obligations for #1000

The following must be tested before implementation is considered complete:

- identical repeated occurrence → one `mentionId`, idempotent `DUPLICATE`;
- same occurrence, different type → `REJECTED` / `V6B_TYPE_CONFLICT`;
- same surface, different canonical span → distinct `mentionId` values and two valid occurrences;
- structural/metadata record → `NOT_ELIGIBLE`;
- invalid evidence → `EVIDENCE_INVALID`, never `UNRESOLVED`;
- unclassified/ambiguous candidate → `NOT_ELIGIBLE`, no resolver call;
- selected versus exhaustive mode admission;
- V6-A3 capture submitted as authoritative → `NOT_ELIGIBLE` / `V6B_V6A3_EXPLORATORY_ONLY`;
- V6-A3 capture in experimental replay → accepted only with non-authoritative label;
- authoritative whole-input rejection on any ineligible record;
- deterministic `inputDigest` across reordered input.

---

## 9. Machine-readable input schema and example

### 9.1 Authoritative V6-B input schema

This schema applies only to `inputMode: "AUTHORITATIVE"`. Experimental replay is a separate non-V6-B profile and MUST NOT be submitted as this schema.

```json
{
  "$schema": "https://json-schema.org/draft/2020-12/schema",
  "$id": "https://synanton.example/schemas/v6b-resolver-input-v1.json",
  "title": "V6-B Resolver Input",
  "type": "object",
  "additionalProperties": false,
  "required": ["schemaVersion", "inputMode", "run", "inputDigest", "mentions"],
  "properties": {
    "schemaVersion": {
      "const": "v6b-resolver-input-v1"
    },
    "inputMode": {
      "const": "AUTHORITATIVE"
    },
    "run": {
      "$ref": "#/$defs/run"
    },
    "resolutionContext": {
      "$ref": "#/$defs/resolutionContext"
    },
    "inputDigest": {
      "$ref": "#/$defs/sha256"
    },
    "mentions": {
      "type": "array",
      "items": {
        "$ref": "#/$defs/mention"
      }
    }
  },
  "$defs": {
    "sha256": {
      "type": "string",
      "pattern": "^sha256:[0-9a-f]{64}$"
    },
    "source": {
      "type": "object",
      "additionalProperties": false,
      "required": ["documentId", "versionId", "digest"],
      "properties": {
        "documentId": {
          "type": "string",
          "minLength": 1
        },
        "versionId": {
          "type": "string",
          "minLength": 1
        },
        "digest": {
          "$ref": "#/$defs/sha256"
        }
      }
    },
    "canonicalProjection": {
      "type": "object",
      "additionalProperties": false,
      "required": [
        "projectionId",
        "contractId",
        "contractVersion",
        "format",
        "outcome",
        "digest",
        "canonicalTextId",
        "encoding",
        "normalization",
        "normalizationProfile",
        "normalizationVersion",
        "lineEndings"
      ],
      "properties": {
        "projectionId": {
          "const": "canonical-text"
        },
        "contractId": {
          "const": "synanton.canonical-text"
        },
        "contractVersion": {
          "const": "1"
        },
        "format": {
          "const": "text/plain; charset=utf-8"
        },
        "outcome": {
          "const": "PROJECTION_OUTCOME_SUCCESS_LOSSLESS"
        },
        "digest": {
          "$ref": "#/$defs/sha256"
        },
        "canonicalTextId": {
          "type": "string",
          "pattern": "^ct-v1:sha256:[0-9a-f]{64}$"
        },
        "encoding": {
          "const": "UTF-8"
        },
        "normalization": {
          "const": "NFC"
        },
        "normalizationProfile": {
          "type": "string",
          "minLength": 1
        },
        "normalizationVersion": {
          "type": "string",
          "minLength": 1
        },
        "lineEndings": {
          "const": "LF"
        }
      }
    },
    "span": {
      "type": "object",
      "additionalProperties": false,
      "required": [
        "start",
        "end",
        "unit",
        "coordinateSpace",
        "boundary",
        "normalization",
        "lineEndings"
      ],
      "properties": {
        "start": {
          "type": "integer",
          "minimum": 0
        },
        "end": {
          "type": "integer",
          "minimum": 1
        },
        "unit": {
          "const": "UTF16_CODE_UNIT"
        },
        "coordinateSpace": {
          "const": "CANONICAL_TEXT"
        },
        "boundary": {
          "const": "HALF_OPEN"
        },
        "normalization": {
          "const": "NFC"
        },
        "lineEndings": {
          "const": "LF"
        }
      }
    },
    "extraction": {
      "type": "object",
      "additionalProperties": false,
      "required": ["executionId", "generation", "provider", "engine"],
      "properties": {
        "executionId": {
          "type": "string",
          "minLength": 1
        },
        "generation": {
          "type": "string",
          "minLength": 1
        },
        "provider": {
          "type": "string",
          "minLength": 1
        },
        "engine": {
          "type": "string",
          "minLength": 1
        },
        "engineVersion": {
          "type": "string"
        },
        "providerRecordId": {
          "type": "string"
        },
        "modelId": {
          "type": "string"
        },
        "promptVersion": {
          "type": "string"
        },
        "schemaVersion": {
          "type": "string"
        },
        "schemaDigest": {
          "type": "string"
        },
        "extractedAt": {
          "type": "string",
          "format": "date-time"
        }
      }
    },
    "v6aAcceptance": {
      "type": "object",
      "additionalProperties": false,
      "required": [
        "gateStatus",
        "evaluatorVersion",
        "evaluationRunId",
        "mode",
        "acceptanceManifestDigest",
        "acceptedMentionCount",
        "acceptedAt"
      ],
      "properties": {
        "gateStatus": {
          "const": "PASS"
        },
        "evaluatorVersion": {
          "type": "string",
          "minLength": 1
        },
        "evaluationRunId": {
          "type": "string",
          "minLength": 1
        },
        "mode": {
          "enum": ["SELECTED_OCCURRENCE", "EXHAUSTIVE_OCCURRENCE"]
        },
        "acceptanceManifestDigest": {
          "$ref": "#/$defs/sha256"
        },
        "acceptedMentionCount": {
          "type": "integer",
          "minimum": 0
        },
        "acceptedAt": {
          "type": "string",
          "format": "date-time"
        }
      }
    },
    "mentionV6a": {
      "type": "object",
      "additionalProperties": false,
      "required": [
        "decision",
        "acceptanceId",
        "evaluatorVersion",
        "acceptanceManifestDigest",
        "acceptedSpan",
        "acceptedType",
        "evidenceValid"
      ],
      "properties": {
        "decision": {
          "const": "ACCEPTED"
        },
        "acceptanceId": {
          "type": "string",
          "minLength": 1
        },
        "evaluatorVersion": {
          "type": "string",
          "minLength": 1
        },
        "acceptanceManifestDigest": {
          "$ref": "#/$defs/sha256"
        },
        "acceptedSpan": {
          "$ref": "#/$defs/span"
        },
        "acceptedType": {
          "enum": ["Concept", "Algorithm"]
        },
        "evidenceValid": {
          "const": true
        }
      }
    },
    "context": {
      "type": "object",
      "additionalProperties": false,
      "properties": {
        "text": {
          "type": "string"
        },
        "window": {
          "type": "object",
          "additionalProperties": false,
          "required": ["start", "end"],
          "properties": {
            "start": {
              "type": "integer",
              "minimum": 0
            },
            "end": {
              "type": "integer",
              "minimum": 1
            }
          }
        },
        "chunkId": {
          "type": "string"
        },
        "sectionPath": {
          "type": "string"
        }
      }
    },
    "run": {
      "type": "object",
      "additionalProperties": false,
      "required": [
        "runId",
        "tenantId",
        "source",
        "canonicalProjection",
        "extraction",
        "v6aAcceptance"
      ],
      "properties": {
        "runId": {
          "type": "string",
          "minLength": 1
        },
        "tenantId": {
          "type": "string",
          "minLength": 1
        },
        "source": {
          "$ref": "#/$defs/source"
        },
        "canonicalProjection": {
          "$ref": "#/$defs/canonicalProjection"
        },
        "extraction": {
          "$ref": "#/$defs/extraction"
        },
        "v6aAcceptance": {
          "$ref": "#/$defs/v6aAcceptance"
        }
      }
    },
    "mention": {
      "type": "object",
      "additionalProperties": false,
      "required": [
        "mentionId",
        "surface",
        "semanticType",
        "producerTrack",
        "span",
        "source",
        "canonicalProjection",
        "extraction",
        "v6a"
      ],
      "properties": {
        "mentionId": {
          "type": "string",
          "pattern": "^v6b:mention:[0-9a-f]{64}$"
        },
        "surface": {
          "type": "string",
          "minLength": 1
        },
        "semanticType": {
          "enum": ["Concept", "Algorithm"]
        },
        "producerTrack": {
          "const": "LEXICAL"
        },
        "span": {
          "$ref": "#/$defs/span"
        },
        "source": {
          "$ref": "#/$defs/source"
        },
        "canonicalProjection": {
          "$ref": "#/$defs/canonicalProjection"
        },
        "extraction": {
          "$ref": "#/$defs/extraction"
        },
        "v6a": {
          "$ref": "#/$defs/mentionV6a"
        },
        "context": {
          "$ref": "#/$defs/context"
        },
        "surfaceDigest": {
          "$ref": "#/$defs/sha256"
        },
        "recordDigest": {
          "$ref": "#/$defs/sha256"
        }
      }
    },
    "resolutionContext": {
      "type": "object",
      "additionalProperties": false,
      "required": [
        "catalogVersion",
        "catalogDigest",
        "policyVersion",
        "ontologyId",
        "ontologyReleaseDigest"
      ],
      "properties": {
        "catalogVersion": {
          "type": "string",
          "minLength": 1
        },
        "catalogDigest": {
          "$ref": "#/$defs/sha256"
        },
        "policyVersion": {
          "type": "string",
          "minLength": 1
        },
        "ontologyId": {
          "type": "string",
          "minLength": 1
        },
        "ontologyReleaseDigest": {
          "$ref": "#/$defs/sha256"
        }
      }
    }
  }
}
```

### 9.2 Conforming example

The following example is illustrative only. It is not a V6-A result, not a V6-B acceptance record, and not evidence that V6-A passed. Placeholder digests and the placeholder `mentionId` are marked by zero-filled values and MUST be recomputed in any real input.

```json
{
  "schemaVersion": "v6b-resolver-input-v1",
  "inputMode": "AUTHORITATIVE",
  "run": {
    "runId": "synthetic-ingestion-v1-run6b-example",
    "tenantId": "synthetic-ingestion",
    "source": {
      "documentId": "synthetic-distributed-systems-primer-v1",
      "versionId": "6937e6eb-0f26-570d-aed0-76b37c91cde1",
      "digest": "sha256:db4f2e992df82deb62578b0245eed4e99c04cb6bc16c88674820fbcb73add063"
    },
    "canonicalProjection": {
      "projectionId": "canonical-text",
      "contractId": "synanton.canonical-text",
      "contractVersion": "1",
      "format": "text/plain; charset=utf-8",
      "outcome": "PROJECTION_OUTCOME_SUCCESS_LOSSLESS",
      "digest": "sha256:5b26f0b3e7708d4f9ec57bbc7134ed5144a4d9674a044b50ac188731f4ed30cf",
      "canonicalTextId": "ct-v1:sha256:5b26f0b3e7708d4f9ec57bbc7134ed5144a4d9674a044b50ac188731f4ed30cf",
      "encoding": "UTF-8",
      "normalization": "NFC",
      "normalizationProfile": "NFC_UTF16_V1",
      "normalizationVersion": "1",
      "lineEndings": "LF"
    },
    "extraction": {
      "executionId": "b23ed587-7fea-4e10-94df-605d1df63937",
      "generation": "b23ed587-7fea-4e10-94df-605d1df63937",
      "provider": "regex",
      "engine": "RegexExtractorAdapter",
      "engineVersion": "c58a097"
    },
    "v6aAcceptance": {
      "gateStatus": "PASS",
      "evaluatorVersion": "v6a-layered-v1",
      "evaluationRunId": "synthetic-ingestion-v1-run6b-example-v6a",
      "mode": "SELECTED_OCCURRENCE",
      "acceptanceManifestDigest": "sha256:2222222222222222222222222222222222222222222222222222222222222222",
      "acceptedMentionCount": 1,
      "acceptedAt": "2026-11-28T00:00:00Z"
    }
  },
  "resolutionContext": {
    "catalogVersion": "it-books-canonical-v1",
    "catalogDigest": "sha256:3333333333333333333333333333333333333333333333333333333333333333",
    "policyVersion": "deterministic-resolution-v1",
    "ontologyId": "it-books",
    "ontologyReleaseDigest": "sha256:3a4a5edf876792ac92fa63494bd7181e4d8eb3826fb70e6fe4112d796be3831c"
  },
  "inputDigest": "sha256:4444444444444444444444444444444444444444444444444444444444444444",
  "mentions": [
    {
      "mentionId": "v6b:mention:0000000000000000000000000000000000000000000000000000000000000000",
      "surface": "Consensus",
      "semanticType": "Concept",
      "producerTrack": "LEXICAL",
      "span": {
        "start": 1489,
        "end": 1498,
        "unit": "UTF16_CODE_UNIT",
        "coordinateSpace": "CANONICAL_TEXT",
        "boundary": "HALF_OPEN",
        "normalization": "NFC",
        "lineEndings": "LF"
      },
      "source": {
        "documentId": "synthetic-distributed-systems-primer-v1",
        "versionId": "6937e6eb-0f26-570d-aed0-76b37c91cde1",
        "digest": "sha256:db4f2e992df82deb62578b0245eed4e99c04cb6bc16c88674820fbcb73add063"
      },
      "canonicalProjection": {
        "projectionId": "canonical-text",
        "contractId": "synanton.canonical-text",
        "contractVersion": "1",
        "format": "text/plain; charset=utf-8",
        "outcome": "PROJECTION_OUTCOME_SUCCESS_LOSSLESS",
        "digest": "sha256:5b26f0b3e7708d4f9ec57bbc7134ed5144a4d9674a044b50ac188731f4ed30cf",
        "canonicalTextId": "ct-v1:sha256:5b26f0b3e7708d4f9ec57bbc7134ed5144a4d9674a044b50ac188731f4ed30cf",
        "encoding": "UTF-8",
        "normalization": "NFC",
        "normalizationProfile": "NFC_UTF16_V1",
        "normalizationVersion": "1",
        "lineEndings": "LF"
      },
      "extraction": {
        "executionId": "b23ed587-7fea-4e10-94df-605d1df63937",
        "generation": "b23ed587-7fea-4e10-94df-605d1df63937",
        "provider": "regex",
        "engine": "RegexExtractorAdapter",
        "engineVersion": "c58a097",
        "providerRecordId": "00000000-0000-0000-0000-000000000000"
      },
      "v6a": {
        "decision": "ACCEPTED",
        "acceptanceId": "v6a:accept:example:consensus",
        "evaluatorVersion": "v6a-layered-v1",
        "acceptanceManifestDigest": "sha256:2222222222222222222222222222222222222222222222222222222222222222",
        "acceptedSpan": {
          "start": 1489,
          "end": 1498,
          "unit": "UTF16_CODE_UNIT",
          "coordinateSpace": "CANONICAL_TEXT",
          "boundary": "HALF_OPEN",
          "normalization": "NFC",
          "lineEndings": "LF"
        },
        "acceptedType": "Concept",
        "evidenceValid": true
      },
      "context": {
        "text": "Consensus is a core coordination problem.",
        "window": {
          "start": 1473,
          "end": 1626
        },
        "chunkId": "content-ref:synthetic-ingestion:2",
        "sectionPath": "Distributed Systems: A Short Technical Primer > Chapter 2: Coordination and Reliability > 2.1 Consensus"
      }
    }
  ]
}
```

### 9.3 Semantic validation beyond JSON Schema

JSON Schema cannot enforce all of the following. A conforming validator MUST also:

1. Recompute `mentionId` and compare it to the submitted value.
2. Verify `surface == canonicalText[span.start:span.end]` in UTF-16 code units.
3. Verify span bounds, non-empty range, and `end > start`.
4. Recompute and verify `canonicalProjection.digest` and `canonicalTextId`.
5. Verify run-level and mention-level source/projection identities are identical.
6. Load the V6-A acceptance manifest, verify its digest, and verify per-mention membership.
7. Verify `v6a.acceptedSpan == span` and `v6a.acceptedType == semanticType`.
8. Verify no duplicate identity conflicts and no type conflicts.
9. Verify authoritative whole-input admission under §6.5.
10. Emit a per-record disposition even when the whole input is rejected.

---

## 10. Positive and negative eligibility examples

All examples are illustrative contract shapes. They are not V6-A3 acceptance claims and do not indicate that V6-A passed. Actual eligibility requires a PASS acceptance manifest enumerated per §4.4.

### 10.1 Positive examples

| ID | Example record | Track | Type | Span | Disposition | Why |
|---|---|---|---|---|---|---|
| P1 | `RPC` | `LEXICAL` | `Concept` | `[1222,1225)` | `ACCEPTED` | Exact canonical slice, accepted type, valid evidence, enumerated acceptance. |
| P2 | `Consensus` | `LEXICAL` | `Concept` | `[1489,1498)` | `ACCEPTED` | Same conditions as P1. |
| P3 | `Raft` | `LEXICAL` | `Algorithm` | `[1638,1642)` | `ACCEPTED` | Requires V6-A to accept the type as `Algorithm`; V6-A3 did not do so. |
| P4 | `fault tolerance` | `LEXICAL` | `Concept` | `[2173,2188)` | `ACCEPTED` | Multi-word surface exactly equals the canonical slice. |
| P5a | `node` occurrence A | `LEXICAL` | `Concept` | `[777,781)` | `ACCEPTED` | Distinct occurrence. |
| P5b | `node` occurrence B | `LEXICAL` | `Concept` | `[x,y)` where `[x,y) != [777,781)` | `ACCEPTED` | Repeated valid occurrence; distinct `mentionId`. |
| P6 | Identical duplicate of P2 | `LEXICAL` | `Concept` | `[1489,1498)` | `DUPLICATE` | Same occurrence and same effective fields; idempotent, one resolver call. |

Positive examples P1–P4 use known gold surfaces only to illustrate canonical span shape. Their eligibility is not established by this document.

### 10.2 Negative examples

| ID | Example record | Category | Disposition | Reason code |
|---|---|---|---|---|
| N1 | Book title `Distributed Systems: A Short Technical Primer` | Structural `Book` | `NOT_ELIGIBLE` | `V6B_PRODUCER_TRACK_INELIGIBLE` |
| N2 | `Chapter 1: Nodes and Communication` | Structural `Chapter` | `NOT_ELIGIBLE` | `V6B_PRODUCER_TRACK_INELIGIBLE` |
| N3 | `1.1 Distributed Systems` | Structural `Section` | `NOT_ELIGIBLE` | `V6B_PRODUCER_TRACK_INELIGIBLE` |
| N4 | `Alex Morgan` as metadata value | `Author` / metadata | `NOT_ELIGIBLE` | `V6B_METADATA_RECORD` |
| N5 | `Author` label | Metadata label | `NOT_ELIGIBLE` | `V6B_METADATA_RECORD` |
| N6 | `SPDX-License-Identifier` | Metadata/license label | `NOT_ELIGIBLE` | `V6B_METADATA_RECORD` |
| N7 | `1.1` as a mention | `Identifier` | `NOT_ELIGIBLE` | `V6B_SEMANTIC_TYPE_INELIGIBLE` |
| N8 | `The` | Unaccepted lexical candidate | `NOT_ELIGIBLE` | `V6B_V6A_MENTION_NOT_ACCEPTED` |
| N9 | `Preface\n\nThis` | Boundary-crossing surface | `EVIDENCE_INVALID` | `V6B_SURFACE_SLICE_MISMATCH` |
| N10 | `Raft` typed `Concept` when accepted type is `Algorithm` | Wrong type | `NOT_ELIGIBLE` | `V6B_V6A_TYPE_MISMATCH` |
| N11 | Record missing `source.versionId` | Invalid evidence | `EVIDENCE_INVALID` | `V6B_SOURCE_IDENTITY_MISMATCH` |
| N12 | Valid repeated `node` occurrence not in acceptance manifest | Unclassified | `NOT_ELIGIBLE` | `V6B_UNCLASSIFIED` |
| N13 | Pre-resolution ambiguous candidate | Ambiguous | `NOT_ELIGIBLE` | `V6B_AMBIGUOUS_INPUT` |
| N14 | Appendix table structural term | Table structure | `NOT_ELIGIBLE` | `V6B_OUT_OF_SCOPE` |
| N15 | Same occurrence submitted with `Concept` and `Algorithm` | Identity/type conflict | `REJECTED` | `V6B_TYPE_CONFLICT` |
| N16 | V6-A3 captured candidate in authoritative mode | Exploratory capture | `NOT_ELIGIBLE` | `V6B_V6A3_EXPLORATORY_ONLY` |
| N17 | Relation candidate | Relation, not mention | `NOT_ELIGIBLE` | `V6B_RELATION_NOT_MENTION` |
| N18 | Missing `semanticType` field | Schema violation | `REJECTED` | `V6B_SCHEMA_VALIDATION_FAILED` |
| N19 | `semanticType: "UNKNOWN"` | Unknown type | `NOT_ELIGIBLE` | `V6B_TYPE_UNKNOWN` |

N16 is the key boundary: even a V6-A3 candidate that appears correct is not accepted in authoritative mode. It may be replayed only under the separate non-authoritative experimental profile.

---

## 11. V6-A3 captured candidates are exploratory only

**V6-A3 is the latest failed V6-A run. Its captured candidates are exploratory only and cannot satisfy authoritative V6-B input requirements.**

| Fact | Evidence |
|---|---|
| V6-A overall status | `FAILED` |
| V6-A3 candidates | 85 extracted candidates against 25 gold mentions |
| Original run scorecard | 1 exact / 16 additional overlap / 68 unmatched; the old overlap score is a coordinate-mapping artifact |
| Corrected against all 25 gold mentions | 4 exact span matches; 2 exact span + correct type (`RPC`, `Consensus`) |
| Layered lexical subset | 11 lexical gold occurrences; 3 exact-span; 2 exact span+type; 1 exact-span wrong type; 1 overlap-only; 15 evidence-invalid; 59 unclassified |
| Metadata leakage | 7 metadata labels emitted by the lexical provider |
| Typing | Only `Concept`/`Identifier` emitted; no `Algorithm`, `Book`, `Author`, `Chapter`, or `Section` support |
| V6-A acceptance manifest | None exists; V6-A3 provides no per-mention authoritative acceptance |
| Artifact status | Immutable; must not be modified |

Therefore:

1. V6-A3 captured candidates MUST be rejected in authoritative V6-B mode with `V6B_V6A3_EXPLORATORY_ONLY`.
2. Even V6-A3 candidates that look correct (for example `RPC` or `Consensus`) MUST NOT be treated as accepted V6-B mentions.
3. V6-A3 counts MUST NOT be used as V6-B input denominators, acceptance evidence, or promotion justification.
4. V6-A3 candidates MAY be used only in the separate non-authoritative experimental replay profile for #1001, with explicit `EXPERIMENTAL_NON_AUTHORITATIVE` labelling.
5. No V6-A3 candidate may be promoted, persisted as an accepted mention, or written to a graph.
6. This contract does not change V6-A3 artifacts, gold, fixture, ontology, scoring, or historical runs.

---

## 12. Outcome and reason-code mapping

### 12.1 Input disposition versus resolver outcome

| Input disposition | #996 outcome vocabulary | Resolver invoked? | Canonical identity possible? |
|---|---|---|---|
| `ACCEPTED` | Admission only; #998 determines `RESOLVED`, `AMBIGUOUS`, or `UNRESOLVED` | Yes | Only if the resolver outcome is `RESOLVED` under the approved policy. |
| `DUPLICATE` | `DUPLICATE` | Yes, once for the retained record | Same as the retained record. |
| `REJECTED` | `REJECTED` | No | No. |
| `EVIDENCE_INVALID` | `EVIDENCE_INVALID` | No | No. |
| `NOT_ELIGIBLE` | `NOT_ELIGIBLE` | No | No. |

The resolver outcomes `RESOLVED`, `AMBIGUOUS`, and `UNRESOLVED` are owned by #998. This contract does not define thresholds, ranking, or tie-breaking.

`AMBIGUOUS` at input admission is not the same as resolver `AMBIGUOUS`:

- Input `AMBIGUOUS` means the candidate could not be adjudicated before resolution and MUST NOT reach the resolver.
- Resolver `AMBIGUOUS` means multiple eligible canonical candidates remain plausible under the approved policy.

The two states MUST NOT be collapsed. Neither may be collapsed into `UNRESOLVED`.

If a future policy uses A8’s `TYPE_MISMATCH`, it MUST NOT be treated as `RESOLVED`; it is a diagnostic non-resolution outcome and remains subject to #998.

### 12.2 Reason-code registry

| Reason code | Applies to | Disposition | Meaning |
|---|---|---|---|
| `V6B_SCHEMA_VALIDATION_FAILED` | Envelope or record | `REJECTED` | JSON Schema or required-field failure. |
| `V6B_INPUT_MODE_UNSUPPORTED` | Envelope | `REJECTED` | Input mode is not the authoritative mode. |
| `V6B_V6A_GATE_NOT_PASS` | Envelope | `REJECTED` | V6-A gate is not `PASS`. |
| `V6B_ACCEPTANCE_MANIFEST_MISMATCH` | Envelope or record | `REJECTED` | Manifest digest or entry does not match. |
| `V6B_INPUT_DIGEST_MISMATCH` | Envelope | `REJECTED` | `inputDigest` does not recompute. |
| `V6B_INPUT_CONTAINS_INELIGIBLE_RECORD` | Envelope | `REJECTED` | Authoritative whole-input rule violated. |
| `V6B_AUTHORITATIVE_V6A3_FORBIDDEN` | Envelope or record | `REJECTED` | V6-A3 capture submitted as authoritative. |
| `V6B_MENTION_ID_MISMATCH` | Record | `REJECTED` | Recomputed identity differs. |
| `V6B_IDENTITY_COLLISION` | Record | `REJECTED` | Different occurrence keys share an identity, or same key has different identities. |
| `V6B_IDENTITY_CONFLICT` | Record | `REJECTED` | Same identity with different effective fields. |
| `V6B_TYPE_CONFLICT` | Record | `REJECTED` | Same occurrence submitted with different types. |
| `V6B_SOURCE_IDENTITY_MISMATCH` | Record | `EVIDENCE_INVALID` | Source document/version/digest mismatch. |
| `V6B_PROJECTION_IDENTITY_MISMATCH` | Record | `EVIDENCE_INVALID` | Canonical projection identity mismatch. |
| `V6B_PROJECTION_DIGEST_MISMATCH` | Record | `EVIDENCE_INVALID` | Projection digest mismatch. |
| `V6B_CANONICAL_RANGE_OUT_OF_BOUNDS` | Record | `EVIDENCE_INVALID` | Span outside canonical text. |
| `V6B_SURFACE_SLICE_MISMATCH` | Record | `EVIDENCE_INVALID` | Surface does not equal canonical slice. |
| `V6B_SPAN_UNIT_UNSUPPORTED` | Record | `EVIDENCE_INVALID` | Unit/coordinate space/boundary unsupported. |
| `V6B_EXTRACTION_GENERATION_MISSING` | Record | `EVIDENCE_INVALID` | Execution/generation missing or inconsistent. |
| `V6B_CONTEXT_INVALID` | Record | `EVIDENCE_INVALID` | Optional context is inconsistent. |
| `V6B_PRODUCER_TRACK_INELIGIBLE` | Record | `NOT_ELIGIBLE` | Structural, table, relation, unknown, or other ineligible track. |
| `V6B_METADATA_RECORD` | Record | `NOT_ELIGIBLE` | Metadata label/value record. |
| `V6B_SEMANTIC_TYPE_INELIGIBLE` | Record | `NOT_ELIGIBLE` | Type outside the v1 allowlist. |
| `V6B_TYPE_MISSING` | Record | `NOT_ELIGIBLE` | Blank semantic type. |
| `V6B_TYPE_UNKNOWN` | Record | `NOT_ELIGIBLE` | `UNKNOWN` semantic type. |
| `V6B_V6A_MENTION_NOT_ACCEPTED` | Record | `NOT_ELIGIBLE` | Not enumerated in the acceptance manifest. |
| `V6B_V6A_SPAN_MISMATCH` | Record | `NOT_ELIGIBLE` | Accepted span differs. |
| `V6B_V6A_TYPE_MISMATCH` | Record | `NOT_ELIGIBLE` | Accepted type differs. |
| `V6B_UNCLASSIFIED` | Record | `NOT_ELIGIBLE` | No adjudicated status or not selected. |
| `V6B_AMBIGUOUS_INPUT` | Record | `NOT_ELIGIBLE` | Pre-resolution ambiguity. |
| `V6B_OUT_OF_SCOPE` | Record | `NOT_ELIGIBLE` | Explicitly out of V6-B scope. |
| `V6B_INVALID_CANDIDATE` | Record | `NOT_ELIGIBLE` | Adjudicated negative. |
| `V6B_OVERLAP_ONLY` | Record | `NOT_ELIGIBLE` | Overlap-only diagnostic candidate. |
| `V6B_RELATION_NOT_MENTION` | Record | `NOT_ELIGIBLE` | Relation candidate. |
| `V6B_V6A3_EXPLORATORY_ONLY` | Record | `NOT_ELIGIBLE` | V6-A3 capture in authoritative mode. |
| `V6B_DUPLICATE_IDEMPOTENT` | Record | `DUPLICATE` | Identical repeated occurrence; one resolver call. |

Additional reason codes require a contract-version bump.

---

## 13. Decisions

The following are the proposed decisions in this draft. They require owner approval before implementation.

| ID | Decision | Rationale |
|---|---|---|
| D1 | Authoritative V6-B accepts only V6-A-accepted mentions. | V6-B depends on a passing V6-A gate; V6-A3 cannot be authoritative. |
| D2 | Acceptance is per mention, not inferred from an overall gate `PASS`. | A passing selected-occurrence run may still contain unclassified or unaccepted candidates. |
| D3 | Authoritative input is limited to the `LEXICAL` producer track. | Structural and metadata producers are not lexical mention authorities. |
| D4 | V6-B v1 semantic-type allowlist is `Concept` and `Algorithm`. | It matches the current V6-A lexical scope; other types require a separate approved use case. |
| D5 | `Book`, `Chapter`, `Section`, `Author`, and metadata labels/values are ineligible by default. | Prevents structural and metadata records entering lexical resolution by accident. |
| D6 | Canonical spans are half-open UTF-16 code units over the canonical projection, not source bytes or reconstructed text. | Matches the existing `CanonicalTextRange` and `CanonicalTextEvidence` contract. |
| D7 | Both `SELECTED_OCCURRENCE` and `EXHAUSTIVE_OCCURRENCE` are acceptable, but only through an acceptance manifest. | Supports both frozen and exhaustive evaluation without weakening admission. |
| D8 | Mention identity is a deterministic hash of source occurrence identity and excludes type, generation, context, and acceptance ID. | Re-extraction and re-typing must not create new occurrences; canonical identity stays separate. |
| D9 | Identical duplicates are idempotent; conflicting duplicates are rejected. | Preserves replay safety without silently merging contradictory records. |
| D10 | Authoritative input is rejected as a whole if any record is ineligible. | Prevents silent filtering and cherry-picking in an authoritative result. |
| D11 | Unclassified, ambiguous, invalid-evidence, and out-of-scope candidates never reach the resolver and never become `RESOLVED`. | They are not evidence of a canonical identity. |
| D12 | Experimental replay exists only as a separate non-V6-B, non-authoritative profile. | Satisfies #996 exploration allowance without contaminating V6-B acceptance. |
| D13 | No production wiring, persistence change, graph write, or authoritative run is introduced. | This is preparation/specification work under #996/#997. |

---

## 14. Acceptance mapping to #997

| #997 requirement | Where addressed | Acceptance evidence |
|---|---|---|
| Define exactly which extracted records may enter canonical resolution. | §3.2, §5.3, §6.5 | Normative admission predicate and whole-input rule. |
| Define accepted input record type and required fields. | §4.1–§4.4, §9 | Field tables, invariants, and JSON Schema. |
| Specify eligibility by producer track and semantic type. | §5.1, §5.2 | Explicit producer-track and semantic-type tables. |
| Exclude structural Book/Chapter/Section and metadata records unless separately approved. | §5.1, §5.2, §10.2 | Default exclusion plus exception process and negative examples. |
| Define handling for evidence-invalid, unclassified, ambiguous, out-of-scope, and duplicate candidates before resolution. | §6.2–§6.5, §8.4 | Category table, missing-type/evidence table, and duplicate semantics. |
| Define authoritative versus experimental input. | §3.1–§3.3, §11 | Mode table and V6-A3 statement. Authoritative requires V6-A acceptance. |
| Define stable mention identity and idempotency. | §8 | Formula, identity rules, idempotency rules, and test obligations. |
| Provide machine-readable JSON input schema with required/optional fields. | §9 | JSON Schema and conforming example. |
| Provide positive and negative eligibility examples. | §10 | Positive and negative example tables. |
| State V6-A3 captured candidates are exploratory only. | §11 | Explicit statement, counts, and prohibitions. |
| Include decisions, acceptance mapping, and constraints. | §13, §14, §15 | Decision table, this mapping, and no-authorization section. |

### 14.1 Answers to #997 required decisions 3–5

| Required decision | Answer | Section |
|---|---|---|
| What fields are mandatory to identify the mention, source, canonical span, type, and producer? | `mentionId`, `surface`, `semanticType`, `producerTrack`, source identity, canonical projection identity/digest, half-open UTF-16 span, extraction execution/generation, and per-mention V6-A acceptance. | §4.2–§4.4 |
| How are duplicate mentions distinguished from repeated valid occurrences? | Same occurrence key and type is an idempotent duplicate; same surface/type at different canonical spans is a repeated valid occurrence with a distinct `mentionId`; same occurrence with different type is rejected. | §6.4, §8.4 |
| What happens when a candidate is missing type, has invalid evidence, or is unclassified? | Missing type is schema-invalid; blank/unknown/unsupported type is `NOT_ELIGIBLE`; invalid evidence is `EVIDENCE_INVALID`; unclassified is `NOT_ELIGIBLE`. None reaches the resolver or becomes `RESOLVED`. | §6.3 |

### 14.2 #997 acceptance criteria check

| #997 acceptance criterion | Draft status |
|---|---|
| Every input category has an explicit eligible/ineligible decision. | Covered by §5 and §6 tables. |
| No structural or metadata record can enter lexical resolution by accident. | Covered by producer-track/type exclusions, whole-input rejection, and negative examples. |
| Invalid evidence and unclassified candidates cannot be promoted. | Covered by §6.3 and resolver-invocation prohibition. |
| Duplicate identity semantics are deterministic and tested. | Semantics specified in §8; tests are obligations for #1000 and are not implemented by this draft. |
| No production pipeline wiring or authoritative run is introduced. | Covered by §15. |

---

## 15. Constraints and no-authorization statement

This document is contract/design work only.

- V6-A remains **FAILED**.
- V6-B execution remains **NOT AUTHORIZED**.
- No run-v6b, benchmark, or equivalent authoritative execution is authorized.
- No production pipeline wiring, consumer activation, resolver activation, deployment change, or feature flag is authorized.
- No persistence schema change, `resolution_results` change, graph write, relation promotion, ontology validation, evidence binding, or retrieval change is authorized.
- No frozen gold, fixture, source, ontology content, scoring, denominator, or historical run artifact may be modified.
- No production extraction code or resolver code is changed by this draft.
- No V6-A3 artifact may be modified; V6-A3 captured candidates remain exploratory only.
- No structural or metadata record may enter lexical resolution merely because a catalog contains a matching `Book` or `Author` concept.
- No invalid-evidence or unclassified candidate may be silently converted to `UNRESOLVED` or `AMBIGUOUS`.
- No authoritative result may be claimed from partial admission or from a non-authoritative experimental replay.
- Any future V6-B execution requires separate explicit owner authorization naming the exact Platform and Content Extractor commits, fixture/gold/ontology identities, activation matrix, and run output path.

### 15.1 Stop conditions

Stop and report rather than proceed if:

- V6-A is not `PASS` for the exact extraction input;
- a per-mention acceptance manifest is missing or its digest does not match;
- any record’s source or canonical projection identity is inconsistent;
- any span is out of bounds, non-half-open, non-UTF-16, or does not equal the canonical surface;
- a structural, metadata, table-structure, relation, unclassified, or ambiguous record is present in authoritative input;
- duplicate identity or type conflict exists;
- a V6-A3 capture is submitted as authoritative;
- the work would require changing gold, fixture, ontology, scoring, historical artifacts, persistence schema, or production code;
- the work would require enabling resolution, graph writes, ontology promotion, or a benchmark run.

---

## Appendix A. Minimal authoritative record checklist

Use this checklist for review only; it does not replace the normative sections.

- [ ] `inputMode` is `AUTHORITATIVE`.
- [ ] V6-A `gateStatus` is `PASS`.
- [ ] Acceptance manifest digest matches.
- [ ] Record is enumerated in `acceptedMentions`.
- [ ] `mentionId` recomputes from §8.
- [ ] `surface` equals the canonical slice.
- [ ] Span is half-open, UTF-16, in bounds, and non-empty.
- [ ] Source identity matches.
- [ ] Canonical projection identity and digest match.
- [ ] `canonicalTextId == ct-v1:<projection digest>`.
- [ ] `producerTrack` is `LEXICAL`.
- [ ] `semanticType` is `Concept` or `Algorithm`.
- [ ] `semanticType == v6a.acceptedType`.
- [ ] `extraction.executionId` and `extraction.generation` are present.
- [ ] `v6a.decision` is `ACCEPTED` and `v6a.evidenceValid` is `true`.
- [ ] No duplicate identity or type conflict exists.
- [ ] Whole input contains no ineligible record.
- [ ] No production wiring or run is implied by the input artifact.
