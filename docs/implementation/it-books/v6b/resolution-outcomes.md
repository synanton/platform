# V6-B Canonical Resolution Outcome and Ambiguity Contract

**Issue:** [#998](https://github.com/synanton/platform/issues/998)
**Parent:** [#996](https://github.com/synanton/platform/issues/996)
**Status:** DRAFT — contract/design only; not approved; not implemented; not executed
**V6-A status:** FAILED
**V6-B status:** NOT AUTHORIZED
**Contract version:** `v6b-canonical-resolution-1`
**Default policy version:** `canonical-resolution/no-threshold-v1`
**Default normalization profile:** `res-nfc-casefold-ws-v1`

> This document defines canonical-resolution outcomes and ambiguity semantics for extracted mentions. It does not authorize implementation, execution, persistence changes, benchmark runs, graph writes, relation promotion, ontology mutation, or any authoritative V6-B run.

---

## 1. Purpose and scope

This contract defines how a single extracted mention is adjudicated against existing canonical targets. It specifies:

- terminal canonical-resolution outcomes;
- the separation between `AMBIGUOUS` and `UNRESOLVED`;
- supported and unsupported match classes;
- normalization rules that preserve meaningful distinctions;
- deterministic tie handling without unjustified score ranking;
- whether candidate scores are diagnostic or decision-bearing;
- reason codes and candidate-level explanations;
- stable candidate ordering and deterministic serialization;
- treatment of homonyms, aliases, same-surface/different-type cases, and context conflicts;
- a decision table, machine-readable examples, a test matrix, and acceptance mapping to #998.

### 1.1 Definitions

| Term | Meaning |
|---|---|
| Mention | One extracted surface occurrence with a canonical document span, source identity, and proposed type. |
| Candidate | One proposed canonical target for a mention. A mention may have zero or more candidates. |
| Canonical target | An existing entity identity in the pinned tenant/ontology/index snapshot. This contract never creates one. |
| Supported match | A candidate matches by `EXACT`, `NORMALIZED`, or verified `ALIAS` behavior as defined in §5. |
| Eligible target | A distinct canonical target that survives evidence validation, scope eligibility, supported matching, and all applicable hard constraints. |
| Competing target | A distinct eligible target while at least one other distinct eligible target also remains. |
| Terminal outcome | One of the six outcome tokens in §3. Non-terminal infrastructure failures do not produce a terminal outcome. |
| Decision-bearing input | An input that may change the outcome. |
| Diagnostic input | An input recorded for explanation or ranking visibility but forbidden from changing the outcome. |

### 1.2 Non-goals

This contract does not define:

- canonical entity creation;
- `:RESOLVES_TO`, `:REL`, or any graph write;
- relation extraction, relation validation, or relation promotion;
- ontology content changes or ontology promotion;
- gold/fixture/scoring changes;
- persistence schema changes;
- retrieval completeness guarantees;
- a new benchmark run;
- an authoritative V6-B acceptance decision.

Gold-completeness policy and evaluator precision denominators remain outside this contract. V6-A3 categories such as `VALID_UNANNOTATED`, `UNCLASSIFIED`, and `OVERLAP_ONLY` are evaluator concepts, not canonical-resolution outcomes.

---

## 2. Normative language

`MUST`, `MUST NOT`, `SHOULD`, and `MAY` are normative.

The resolution result for a mention MUST contain exactly one terminal outcome token from §3.

An implementation MUST NOT emit:

- a combined token such as `AMBIGUOUS_OR_UNRESOLVED`;
- a null outcome;
- a silent fallback from ambiguity to a selected target;
- a silent fallback from unresolved to a selected target;
- a selected target for `AMBIGUOUS`, `UNRESOLVED`, `EVIDENCE_INVALID`, `NOT_ELIGIBLE`, or `DUPLICATE`.

---

## 3. Canonical resolution outcomes

| Outcome | Meaning | Selects one target? | Terminal? | Independent resolution count? |
|---|---|---:|---:|---:|
| `RESOLVED` | Exactly one distinct eligible canonical target remains after evidence, scope, supported-match, and hard-constraint filtering. | Yes | Yes | Yes |
| `AMBIGUOUS` | At least two distinct eligible canonical targets remain and no deterministic, authorized rule reduces the set to one. Ambiguity is preserved. | No | Yes | Yes |
| `UNRESOLVED` | Zero distinct eligible canonical targets remain, or no supported match exists, or all candidates are excluded by hard constraints. | No | Yes | Yes |
| `EVIDENCE_INVALID` | The mention or its candidate evidence cannot be trusted. Disposition is `REJECTED`; the prose alias `EVIDENCE_INVALID/REJECTED` refers to this outcome. | No | Yes | No |
| `NOT_ELIGIBLE` | The mention is valid but outside this contract’s resolution scope or producer responsibility. Resolution is not attempted. | No | Yes | No |
| `DUPLICATE` | The record is a non-canonical duplicate of an earlier canonical mention record or candidate occurrence. It produces no independent resolution. | No | Yes | No |

### 3.1 Outcome token clarification

- `EVIDENCE_INVALID` is the canonical outcome token.
- `REJECTED` is its disposition, not a second outcome token.
- `AMBIGUOUS` and `UNRESOLVED` are separate outcomes with separate reason codes.
- `DUPLICATE` is a record-level outcome. Candidate-level duplicates are recorded as a candidate disposition and do not create a second mention outcome.

---

## 4. `AMBIGUOUS` versus `UNRESOLVED`

### 4.1 Exclusive definitions

| Condition | Outcome |
|---|---|
| Eligible distinct target count is `0` | `UNRESOLVED` |
| Eligible distinct target count is `1` | `RESOLVED` |
| Eligible distinct target count is `>= 2` | `AMBIGUOUS` |

These conditions are mutually exclusive. A result MUST NOT be both `AMBIGUOUS` and `UNRESOLVED`.

### 4.2 Mandatory distinctions

- Multiple candidates pointing to the **same** target do not create ambiguity.
- Multiple candidates with the same surface but all excluded by evidence or hard constraints produce `UNRESOLVED`, not `AMBIGUOUS`.
- Multiple eligible candidates pointing to two or more distinct targets produce `AMBIGUOUS`, even when one candidate has a much higher score.
- `AMBIGUOUS` requires preservation of the competing target set in the result.
- `UNRESOLVED` requires an explicit reason: no candidate, no supported match, no eligible target, type incompatibility, context exclusion, or another enumerated reason.
- A low score alone MUST NOT convert a unique eligible target into `UNRESOLVED` under `canonical-resolution/no-threshold-v1`; scores are diagnostic. See §7.
- Missing or corrupt target identity is not ambiguity and is not unresolved-by-absence; it is `EVIDENCE_INVALID` with an evidence reason code.
- If multiple known targets remain and context is insufficient to exclude any, the result is `AMBIGUOUS`, not `UNRESOLVED`.
- If the candidate set is declared incomplete and fewer than two distinct targets are known, the result MUST NOT be `RESOLVED`; it is `UNRESOLVED` with `CANDIDATE_SET_INCOMPLETE`.

### 4.3 Collapse prohibition

An implementation MUST NOT:

- map `AMBIGUOUS` to `UNRESOLVED` for reporting convenience;
- select the highest-scoring target from an ambiguous set;
- select the lexicographically first target;
- select the first target returned by a provider;
- treat absence of a selection as proof of non-existence;
- count `AMBIGUOUS`, `UNRESOLVED`, `EVIDENCE_INVALID`, `NOT_ELIGIBLE`, or `DUPLICATE` as interchangeable coverage.

---

## 5. Match classes and behavior

A candidate’s match is described by `matchClass` and `matchKind`.

| Match class | Match kind | Definition | Supported | Decision effect |
|---|---|---|---|---|
| `EXACT` | `LABEL` | Raw surface equals the target label by exact code-point equality. | Yes | Candidate is eligible if all other constraints pass. |
| `EXACT` | `ALIAS` | Raw surface equals a declared alias for the target. | Yes, only with verified alias source | Candidate is eligible if all other constraints pass. |
| `NORMALIZED` | `LABEL` | Normalized surface equals the normalized target label; raw surface is not exact. | Yes | Candidate is eligible if all other constraints pass. |
| `NORMALIZED` | `ALIAS` | Normalized surface equals a normalized declared alias; raw surface is not exact. | Yes, only with verified alias source | Candidate is eligible if all other constraints pass. |
| `CONTEXTUAL` | `NONE` | Proposed match relies on embedding similarity, semantic context, model judgment, or another contextual inference. | No | Candidate is excluded as unsupported; never converted into `EXACT`, `NORMALIZED`, or `ALIAS`. |
| `NONE` | `NONE` | No supported match exists. | Not applicable | Candidate is excluded. |

### 5.1 Exact match

- Exact matching is case-sensitive and uses the raw canonical surface.
- Exact matching does not ignore punctuation, whitespace, diacritics, or script differences.
- Exact match against a target label or verified alias is the strongest evidence class, but it is not by itself a resolution when multiple distinct targets match.
- Exact matching does not authorize candidate creation or target creation.

### 5.2 Normalized match

- Normalized matching uses exactly the profile in §6.
- Normalization is comparison-only; it never rewrites the recorded surface or document offsets.
- A normalized match cannot cross a paragraph boundary, chunk boundary, or table-cell boundary that the candidate evidence is not permitted to cross.
- Normalized match against a label or verified alias is supported.
- Normalization MUST NOT be used to infer synonymy, stemming, plural equivalence, acronym expansion, or transliteration.

### 5.3 Alias match

- Alias matching is supported only when the alias is declared by one of:
  - the pinned ontology release;
  - a frozen, versioned resolution fixture;
  - another owner-approved, versioned alias source explicitly named in the result.
- The alias source identity MUST be recorded.
- Inferred aliases, acronym expansion, abbreviation discovery, and model-generated aliases are not alias matches.
- If two or more distinct targets share the alias, the result is `AMBIGUOUS` with `ALIAS_COLLISION`.
- If one target’s label and another target’s alias both match the same surface, the result is `AMBIGUOUS` with `ALIAS_LABEL_COLLISION` under this policy. Match class is not used as a hidden tie-breaker.
- If an alias is not verifiable, the alias-based candidate is excluded and, if no other target remains, the mention is `UNRESOLVED` with `ALIAS_SOURCE_UNVERIFIED`.

### 5.4 Contextual match — explicitly unsupported

Contextual matching is **NOT SUPPORTED** in contract version `v6b-canonical-resolution-1`.

A candidate whose only justification is contextual similarity MUST be classified as `CONTEXTUAL` and excluded. If it is the only candidate, the mention is:

```text
outcome: UNRESOLVED
reasonCode: CONTEXTUAL_MATCH_UNSUPPORTED
```

Context evidence may be used only as an explicit, evidence-backed exclusion under §8.4. It MUST NOT be used to create a match, boost a candidate, or break a tie.

Fuzzy matching, substring matching, edit-distance matching, and embedding-only matching are also unsupported and are not aliases.

### 5.5 Match class is not a tie-breaker

In `canonical-resolution/no-threshold-v1`, match class explains the candidate but does not reduce a multi-target set.

For example:

- exact label match to target A and exact alias match to target B remain `AMBIGUOUS`;
- exact match to target A and normalized match to target B remain `AMBIGUOUS`;
- normalization identity never arbitrarily selects one target.

A future policy MAY introduce match-class precedence only as a new `policyVersion`, with explicit owner approval and labeled-calibration evidence.

---

## 6. Normalization rules

### 6.1 Profile identity

The only supported profile in this contract is:

```text
res-nfc-casefold-ws-v1
```

Every result MUST record `normalizationProfileId`. If the profile is absent, unknown, or not exactly this value, the mention is `EVIDENCE_INVALID` with `EVIDENCE_INVALID_NORMALIZATION`.

### 6.2 Permitted transformations

| Step | Transformation | Notes |
|---:|---|---|
| 1 | Unicode NFC normalization | Canonical composition only. `NFKC` is not used. |
| 2 | Unicode full case folding, locale-independent | Comparison-only; raw surface and exact-match behavior preserve original case. |
| 3 | Convert `CRLF` and `CR` to `LF` | Line-ending normalization only. |
| 4 | Collapse runs of Unicode whitespace to one `U+0020` | Comparison-only; offsets and raw surface are unchanged. |
| 5 | Trim leading and trailing normalized whitespace | Comparison-only. |

No other transformation is permitted.

### 6.3 Preserved distinctions

| Distinction | Preserved? | Rule |
|---|---:|---|
| Lowercase versus uppercase in raw evidence | Yes | Exact matching is case-sensitive. Normalized matching is case-insensitive by profile. |
| Diacritics and accents | Yes | Not stripped or folded. |
| Punctuation | Yes | Hyphen, apostrophe, underscore, colon, slash, period, and parentheses remain significant. |
| Digits and version tokens | Yes | `1.1`, `1.10`, and `1.1.0` remain distinct. |
| Underscore versus space | Yes | `log_replication` and `log replication` are not equal. |
| Word order | Yes | Reordering is not normalized. |
| Plural versus singular | Yes | No stemming, lemmatization, or plural folding. |
| Stopwords | Yes | No stopword removal. |
| Stopword-only candidates | Yes | They remain candidates unless excluded by another rule. |
| British versus American spelling | Yes | No synonym dictionary. |
| Acronym versus expansion | Yes | No acronym expansion or contraction. |
| Script and language | Yes | No transliteration or script folding. |
| Fullwidth versus ASCII compatibility forms | Yes | Because `NFC`, not `NFKC`, is used. |
| Type labels | Yes | Types are compared separately; types are not normalized into one another. |
| Paragraph/chunk/table boundaries | Yes | Normalization cannot legalize a candidate span that crosses a forbidden boundary. |

### 6.4 Boundary rule

Whitespace collapse is comparison-only. A candidate whose raw span crosses:

- a paragraph boundary (`\n\n` where the chunk contract treats it as a boundary),
- a chunk boundary,
- a structural heading boundary,
- a table-cell boundary under the applicable table policy,

is not made valid by normalization. It is `EVIDENCE_INVALID` or `NOT_ELIGIBLE` according to the violated rule.

---

## 7. Candidate scores, thresholds, and deterministic tie handling

### 7.1 Score status

Candidate retrieval scores, including BM25, RRF, cosine similarity, provider confidence, and model-reported confidence, are **diagnostic only** under this contract.

Every serialized score MUST carry:

```json
{
  "kind": "BM25",
  "value": "14.25",
  "decisionBearing": false
}
```

Rules:

- `decisionBearing` MUST be `false`.
- A score MUST NOT select a target.
- A score MUST NOT exclude a target.
- A score MUST NOT create ambiguity.
- A score MUST NOT resolve ambiguity.
- Scores are serialized as exact decimal strings when available; unstable or non-reproducible scores are serialized as `null` with a diagnostic marker, not as NaN or Infinity.
- Score ordering is not candidate ordering and is not decision ordering.

### 7.2 Thresholds

`canonical-resolution/no-threshold-v1` defines:

```text
thresholdPolicy: NONE_UNCALIBRATED
absoluteFloor: null
runnerUpMargin: null
```

No numeric confidence threshold, absolute floor, or margin is justified by this contract. Therefore:

- a unique eligible target resolves even when its diagnostic score is low;
- two or more eligible targets remain ambiguous even when one score is much higher;
- low confidence alone MUST NOT produce `UNRESOLVED`;
- no target is eliminated to manufacture a unique result.

Any future calibrated policy MUST:

1. use a new `policyVersion`;
2. cite a labeled calibration fixture;
3. record the floor, margin, and calibration identity;
4. be applied only prospectively;
5. preserve all previously recorded decisions.

If a calibration is requested but unavailable, the policy MUST preserve ambiguity rather than invent a ranking.

### 7.3 Deterministic tie handling

Tie handling is by cardinality, not by score or lexical order:

| Condition after filtering | Action |
|---|---|
| One distinct eligible target | `RESOLVED` |
| Two or more distinct eligible targets | `AMBIGUOUS`; preserve all eligible targets |
| Zero distinct eligible targets | `UNRESOLVED` |

Forbidden tie-breakers:

- highest score;
- first provider result;
- shortest label;
- longest label;
- target ID ordering;
- label ordering;
- creation time;
- popularity;
- model preference;
- source ordering;
- locale collation.

Those properties MAY be used only for stable serialization order, never for the decision.

### 7.4 Reserved low-confidence reason

`LOW_CONFIDENCE` is reserved for a future calibrated policy. It MUST NOT be emitted under `canonical-resolution/no-threshold-v1`. If a future calibrated policy applies a floor and all candidates fall below it, the outcome is `UNRESOLVED` with `LOW_CONFIDENCE`; if two or more remain above the floor and within the margin, the outcome is `AMBIGUOUS`.

---

## 8. Eligibility and hard constraints

### 8.1 Evidence validation

Evidence validation MUST happen before eligibility and before semantic matching.

| Evidence field | Invalid condition | Outcome |
|---|---|---|
| Mention identity | Missing, conflicting, or reused with a different identity payload | `EVIDENCE_INVALID` |
| Canonical span | Negative, empty, inverted, out of bounds, or non-canonical | `EVIDENCE_INVALID` |
| Surface | Does not equal the canonical slice, or raw surface is missing | `EVIDENCE_INVALID` |
| Source version | Missing or mismatched to the pinned source | `EVIDENCE_INVALID` |
| Chunk identity | Missing, mismatched, or not the candidate’s source chunk | `EVIDENCE_INVALID` |
| Projection/provenance | Missing digest, inconsistent generation, or unknown provider identity | `EVIDENCE_INVALID` |
| Ontology identity | Missing or different from the pinned release | `EVIDENCE_INVALID` |
| Normalization | Missing or unsupported profile | `EVIDENCE_INVALID` |
| Target metadata | Candidate has no target identity, or target identity conflicts with itself | `EVIDENCE_INVALID` |
| Candidate envelope | Candidate is malformed or has contradictory fields | `EVIDENCE_INVALID` |

### 8.2 Scope eligibility

Validation is followed by scope eligibility. A validated mention may be:

| Eligibility condition | Outcome |
|---|---|
| Producer is not the authorized mention producer | `NOT_ELIGIBLE` |
| Track is relation extraction, graph projection, or another non-mention track | `NOT_ELIGIBLE` |
| Mention is a metadata label or metadata comment | `NOT_ELIGIBLE` |
| Mention is a structural heading owned by SCEP/section structure | `NOT_ELIGIBLE` |
| Mention type is outside the activation’s resolution type family | `NOT_ELIGIBLE` |
| Mention is in an excluded table region under the applicable table policy | `NOT_ELIGIBLE` |
| Tenant, source version, or ontology release is outside the authorized scope | `NOT_ELIGIBLE` |

`NOT_ELIGIBLE` means no resolution attempt. It MUST NOT be counted as `UNRESOLVED`.

### 8.3 Type constraints

`typeAuthority` determines whether a proposed type may filter targets.

| `typeAuthority` | Type behavior |
|---|---|
| `VERIFIED` | Authoritative type compatibility MAY exclude incompatible targets. |
| `GOLD` | Treated as authoritative for contract tests only when explicitly labeled. |
| `PROPOSED` | Extractor-proposed type is diagnostic only; it MUST NOT break ties or select among homonyms. |
| `UNKNOWN` | Diagnostic only; no type filtering. |

If authoritative type filtering removes all targets, the outcome is `UNRESOLVED` with `TYPE_INCOMPATIBLE`.

If authoritative type filtering leaves one target, the outcome is `RESOLVED` with `TYPE_FILTER_UNIQUE`.

If authoritative type filtering leaves two or more targets, the outcome is `AMBIGUOUS`.

If the type is only `PROPOSED` and the same surface maps to different target types, the outcome remains `AMBIGUOUS` with `SAME_SURFACE_DIFFERENT_TYPE`.

### 8.4 Context constraints

Context evidence is subtractive only:

- explicit, evidence-backed candidate conflict MAY exclude that candidate;
- context similarity MUST NOT create, boost, or rank a candidate;
- contextual match remains unsupported per §5.4.

Context exclusion requires a declared context conflict signal with evidence. If all candidates are excluded, the outcome is `UNRESOLVED` with `CONTEXT_CONFLICT`. If one candidate remains, the outcome may be `RESOLVED` with `CONTEXT_FILTER_UNIQUE`. If two or more remain, the outcome is `AMBIGUOUS` with `CONTEXT_CONFLICT`.

### 8.5 Candidate-set completeness

If the provider declares `candidateSetComplete: false`:

- a single known eligible target MUST NOT be treated as proof of uniqueness;
- the result is `UNRESOLVED` with `CANDIDATE_SET_INCOMPLETE` when fewer than two eligible targets are known;
- the result is `AMBIGUOUS` when two or more distinct eligible targets are known.

---

## 9. Reason codes and candidate-level explanations

### 9.1 Result-level reason codes

#### `RESOLVED`

| Reason code | Meaning |
|---|---|
| `EXACT_LABEL_UNIQUE` | One distinct target remains and it matched by exact label. |
| `EXACT_ALIAS_UNIQUE` | One distinct target remains and it matched by exact verified alias. |
| `NORMALIZED_LABEL_UNIQUE` | One distinct target remains and it matched by normalized label. |
| `NORMALIZED_ALIAS_UNIQUE` | One distinct target remains and it matched by normalized verified alias. |
| `TYPE_FILTER_UNIQUE` | Authoritative type filtering reduced the eligible set to one target. |
| `CONTEXT_FILTER_UNIQUE` | Explicit context conflicts eliminated all but one eligible target. |

#### `AMBIGUOUS`

| Reason code | Meaning |
|---|---|
| `MULTIPLE_EXACT_TARGETS` | Two or more distinct targets matched exactly. |
| `MULTIPLE_NORMALIZED_TARGETS` | Two or more distinct targets matched by normalization. |
| `MULTIPLE_ALIAS_TARGETS` | Two or more distinct targets matched through verified aliases. |
| `MIXED_MATCH_TARGETS` | Two or more distinct targets matched by different supported classes. |
| `SAME_SURFACE_DIFFERENT_TYPE` | Same surface matches different target types and proposed type is not authoritative. |
| `HOMONYM_COLLISION` | Same surface matches two or more distinct targets of the same type. |
| `ALIAS_COLLISION` | Two or more distinct targets share the same verified alias. |
| `ALIAS_LABEL_COLLISION` | One target matches by label while another matches by verified alias. |
| `CONTEXT_CONFLICT` | Two or more candidates remain after context-conflict exclusion. |
| `TIE_UNBROKEN` | Multiple eligible targets remain and no authorized tie rule applies. |

#### `UNRESOLVED`

| Reason code | Meaning |
|---|---|
| `NO_CANDIDATE` | No candidate was supplied. |
| `NO_SUPPORTED_MATCH` | Candidates exist but none is exact, normalized, or verified alias. |
| `CONTEXTUAL_MATCH_UNSUPPORTED` | Only unsupported contextual candidates exist. |
| `NO_ELIGIBLE_TARGET` | Candidates exist but none survives scope or target-state constraints. |
| `TYPE_INCOMPATIBLE` | Authoritative type filtering removed all targets. |
| `TARGET_INACTIVE` | All matching targets are inactive or unavailable. |
| `TENANT_SCOPE_MISMATCH` | All matching targets are outside the tenant scope. |
| `ONTOLOGY_RELEASE_MISMATCH` | All matching targets are outside the pinned ontology release. |
| `ALIAS_SOURCE_UNVERIFIED` | Alias match cannot be verified. |
| `CONTEXT_CONFLICT` | Explicit context conflicts removed all candidates. |
| `CANDIDATE_SET_INCOMPLETE` | Candidate enumeration is incomplete and uniqueness cannot be established. |
| `LOW_CONFIDENCE` | Reserved for a future calibrated policy; not emitted by `no-threshold-v1`. |

#### `EVIDENCE_INVALID` — disposition `REJECTED`

| Reason code | Meaning |
|---|---|
| `EVIDENCE_INVALID_MENTION_ID` | Mention identity is missing, duplicated with a conflicting payload, or corrupt. |
| `EVIDENCE_INVALID_SPAN` | Document span is invalid or does not map to canonical text. |
| `EVIDENCE_INVALID_SURFACE` | Surface does not equal the canonical slice. |
| `EVIDENCE_INVALID_SOURCE_VERSION` | Source version is missing or mismatched. |
| `EVIDENCE_INVALID_CHUNK` | Chunk identity is missing or inconsistent. |
| `EVIDENCE_INVALID_PROVENANCE` | Projection, generation, provider, or extraction provenance is invalid. |
| `EVIDENCE_INVALID_ONTOLOGY` | Ontology identity is missing or differs from the pinned release. |
| `EVIDENCE_INVALID_NORMALIZATION` | Normalization profile is missing or unsupported. |
| `EVIDENCE_INVALID_TARGET_METADATA` | Candidate target identity or target metadata is corrupt. |
| `EVIDENCE_INVALID_CANDIDATE` | Candidate envelope is malformed or contradictory. |

#### `NOT_ELIGIBLE`

| Reason code | Meaning |
|---|---|
| `NOT_ELIGIBLE_PRODUCER` | Producer is not the authorized lexical mention producer. |
| `NOT_ELIGIBLE_TRACK` | Record belongs to a relation, graph, or other non-mention track. |
| `NOT_ELIGIBLE_SCOPE` | Tenant, source, or activation scope excludes the mention. |
| `NOT_ELIGIBLE_METADATA` | Metadata label or metadata comment. |
| `NOT_ELIGIBLE_STRUCTURAL` | Structural heading owned by SCEP/section hierarchy. |
| `NOT_ELIGIBLE_RELATION` | Relation candidate or relation-derived surface. |
| `NOT_ELIGIBLE_TYPE_FAMILY` | Type family is outside the resolution activation. |
| `NOT_ELIGIBLE_TABLE_REGION` | Table region is excluded by the applicable table policy. |

#### `DUPLICATE`

| Reason code | Meaning |
|---|---|
| `DUPLICATE_MENTION_ID` | Same mention identity payload was already processed. |
| `DUPLICATE_OCCURRENCE` | Same source occurrence identity was already processed as the canonical record. |
| `DUPLICATE_CANDIDATE` | Candidate repeats an identical target/evidence candidate. |

### 9.2 Candidate-level explanation object

Every candidate MUST remain visible in the result, including excluded candidates. Candidate explanations are structured; free-form model prose is not permitted as explanation.

```json
{
  "candidateOrdinal": 0,
  "candidateId": "cand:sha256:...",
  "targetId": "entity:concept:rpc",
  "targetLabel": "RPC",
  "targetType": "Concept",
  "matchClass": "EXACT",
  "matchKind": "LABEL",
  "disposition": "ELIGIBLE",
  "reasonCode": "MATCH_EXACT_LABEL",
  "failedConstraints": [],
  "score": {
    "kind": "BM25",
    "value": "14.25",
    "decisionBearing": false
  }
}
```

Candidate dispositions:

| Disposition | Meaning |
|---|---|
| `ELIGIBLE` | Survives all filters and counts toward the distinct-target set. |
| `EXCLUDED` | Trustworthy candidate removed by a hard constraint; reason and failed constraints must be present. |
| `EVIDENCE_INVALID` | Candidate evidence is invalid. |
| `DUPLICATE` | Candidate is a duplicate and does not count toward the target set. |

Candidate reason codes:

| Candidate reason code | Meaning |
|---|---|
| `MATCH_EXACT_LABEL` | Exact label match. |
| `MATCH_EXACT_ALIAS` | Exact verified-alias match. |
| `MATCH_NORMALIZED_LABEL` | Normalized label match. |
| `MATCH_NORMALIZED_ALIAS` | Normalized verified-alias match. |
| `MATCH_CONTEXTUAL_UNSUPPORTED` | Only contextual matching was proposed. |
| `NO_SUPPORTED_MATCH` | No supported match class applies. |
| `EXCLUDED_TYPE_INCOMPATIBLE` | Authoritative type incompatibility. |
| `EXCLUDED_TARGET_INACTIVE` | Target is inactive. |
| `EXCLUDED_TENANT_MISMATCH` | Target is outside the tenant. |
| `EXCLUDED_ONTOLOGY_MISMATCH` | Target is outside the pinned ontology release. |
| `EXCLUDED_CONTEXT_CONFLICT` | Explicit context conflict. |
| `EXCLUDED_ALIAS_UNVERIFIED` | Alias source cannot be verified. |
| `EXCLUDED_EVIDENCE_INVALID` | Candidate evidence is invalid. |
| `DUPLICATE_CANDIDATE` | Identical candidate was already represented. |

`failedConstraints` MUST be a sorted, duplicate-free array of reason codes. Candidate arrays MUST NOT silently drop excluded candidates.

---

## 10. Same surface, homonyms, aliases, and context conflicts

| Case | Resolution behavior | Outcome |
|---|---|---|
| Same surface matches one target by exact label | One eligible target. | `RESOLVED` / `EXACT_LABEL_UNIQUE` |
| Same surface matches one target by exact verified alias | One eligible target. | `RESOLVED` / `EXACT_ALIAS_UNIQUE` |
| Same surface matches two distinct targets of the same type | Homonym collision. No ranking. | `AMBIGUOUS` / `HOMONYM_COLLISION` |
| Same surface matches two distinct targets of different types | Proposed type is non-authoritative; do not choose by type. | `AMBIGUOUS` / `SAME_SURFACE_DIFFERENT_TYPE` |
| Same surface matches two targets, and an authoritative type excludes one | Authoritative filtering leaves one target. | `RESOLVED` / `TYPE_FILTER_UNIQUE` |
| Two distinct targets share the same verified alias | Alias collision. | `AMBIGUOUS` / `ALIAS_COLLISION` |
| One target matches by label, another by alias | No match-class tie-break. | `AMBIGUOUS` / `ALIAS_LABEL_COLLISION` |
| Same surface matches one target via multiple aliases or multiple evidence candidates | Single distinct target. | `RESOLVED` |
| Explicit context conflict excludes every target | No eligible target. | `UNRESOLVED` / `CONTEXT_CONFLICT` |
| Explicit context conflict excludes all but one target | One eligible target. | `RESOLVED` / `CONTEXT_FILTER_UNIQUE` |
| Explicit context conflict leaves two or more targets | Competing targets remain. | `AMBIGUOUS` / `CONTEXT_CONFLICT` |
| Contextual similarity is the only match basis | Unsupported contextual match. | `UNRESOLVED` / `CONTEXTUAL_MATCH_UNSUPPORTED` |
| Metadata label such as `Author` | Outside lexical resolution scope. | `NOT_ELIGIBLE` / `NOT_ELIGIBLE_METADATA` |
| Structural heading such as `Chapter 1: ...` | Owned by SCEP structure. | `NOT_ELIGIBLE` / `NOT_ELIGIBLE_STRUCTURAL` |
| Relation candidate | Not a mention-resolution input. | `NOT_ELIGIBLE` / `NOT_ELIGIBLE_RELATION` |

---

## 11. Decision table

### 11.1 Terminal-outcome precedence

| Step | Condition | Outcome |
|---:|---|---|
| P0 | Evidence validation fails | `EVIDENCE_INVALID` |
| P1 | Mention is outside producer, track, type-family, metadata, structural, relation, or table eligibility | `NOT_ELIGIBLE` |
| P2 | Record is a duplicate of an earlier canonical mention record | `DUPLICATE` |
| P3 | No supported match remains after classification | `UNRESOLVED` |
| P4 | Supported candidates exist but zero distinct eligible targets remain | `UNRESOLVED` |
| P5 | Exactly one distinct eligible target remains | `RESOLVED` |
| P6 | Two or more distinct eligible targets remain | `AMBIGUOUS` |

Precedence is mandatory. For example, a duplicate with invalid evidence is `EVIDENCE_INVALID`, not `DUPLICATE`; an ineligible mention is `NOT_ELIGIBLE` even if it would otherwise be ambiguous.

### 11.2 Outcome decision table

| Evidence | Scope eligible | Duplicate | Supported candidate state | Distinct eligible targets | Outcome |
|---|---:|---:|---|---:|---|
| Invalid | Any | Any | Any | Any | `EVIDENCE_INVALID` |
| Valid | No | Any | Any | Any | `NOT_ELIGIBLE` |
| Valid | Yes | Yes | Any | Any | `DUPLICATE` |
| Valid | Yes | No | No candidates | 0 | `UNRESOLVED` / `NO_CANDIDATE` |
| Valid | Yes | No | Candidates exist, none supported | 0 | `UNRESOLVED` / `NO_SUPPORTED_MATCH` |
| Valid | Yes | No | Only contextual candidates | 0 | `UNRESOLVED` / `CONTEXTUAL_MATCH_UNSUPPORTED` |
| Valid | Yes | No | Supported candidates, all excluded | 0 | `UNRESOLVED` / applicable exclusion reason |
| Valid | Yes | No | One target, multiple candidates | 1 | `RESOLVED` |
| Valid | Yes | No | Multiple targets | 2+ | `AMBIGUOUS` |
| Valid | Yes | No | Multiple targets, all type-incompatible | 0 | `UNRESOLVED` / `TYPE_INCOMPATIBLE` |
| Valid | Yes | No | Multiple targets, all context-conflicted | 0 | `UNRESOLVED` / `CONTEXT_CONFLICT` |
| Valid | Yes | No | Multiple targets, context leaves one | 1 | `RESOLVED` / `CONTEXT_FILTER_UNIQUE` |
| Valid | Yes | No | Multiple targets, context leaves two or more | 2+ | `AMBIGUOUS` / `CONTEXT_CONFLICT` |
| Valid | Yes | No | Multiple targets, candidate set incomplete | 0 | `UNRESOLVED` / `CANDIDATE_SET_INCOMPLETE` |
| Valid | Yes | No | Multiple targets, candidate set incomplete | 2+ | `AMBIGUOUS` |

---

## 12. Stable candidate ordering and deterministic serialization

### 12.1 Candidate ordering

Candidate ordering is for reproducibility only and MUST NOT affect the decision.

Candidates for one mention MUST be sorted by:

1. `documentSpan.start`, ascending;
2. `documentSpan.end`, ascending;
3. `targetId`, ascending by UTF-8 byte order, with `null` before non-null;
4. `surface`, ascending by UTF-8 byte order;
5. `targetType`, ascending by UTF-8 byte order;
6. `candidateId`, ascending by UTF-8 byte order.

`candidateOrdinal` is assigned from this sorted order, starting at `0`. Excluded and duplicate candidates remain in the array.

Mention results in a result set MUST be sorted by:

1. `sourceVersionId`, ascending;
2. `chunkId`, ascending;
3. `documentSpan.start`, ascending;
4. `documentSpan.end`, ascending;
5. `mentionId`, ascending.

Additional arrays MUST be sorted:

- `failedConstraints`: ascending, duplicate-free;
- `ambiguity.targetIds`: ascending, duplicate-free;
- any diagnostic reason-code list: ascending, duplicate-free.

### 12.2 Canonical JSON

The authoritative result serialization MUST be deterministic:

- JSON canonicalization: RFC 8785 JSON Canonicalization Scheme (JCS);
- encoding: UTF-8 without BOM;
- line ending for any wrapper file: `LF`;
- object keys: sorted by RFC 8785;
- arrays: in the stable order defined above;
- no localized formatting;
- no NaN, Infinity, or negative zero;
- no empty string used as a substitute for an absent value; use `null`;
- no timestamps, durations, request IDs, worker IDs, or absolute paths in the canonical decision body;
- no provider-side iteration order;
- no floating-point recomputation of scores during serialization;
- scores serialized as exact decimal strings, or `null` when unstable.

`decisionDigest` MUST be computed as SHA-256 over the RFC 8785 canonical JSON of the result object with the `decisionDigest` field omitted. Repeated execution over identical pinned inputs MUST produce byte-identical canonical JSON and the same `decisionDigest`.

Pretty-printed examples in this document are illustrative. They are not the authoritative serialization.

### 12.3 Result envelope

The logical result object contains:

| Field | Required | Meaning |
|---|---:|---|
| `contractVersion` | Yes | `v6b-canonical-resolution-1`. |
| `policyVersion` | Yes | Default `canonical-resolution/no-threshold-v1`. |
| `normalizationProfileId` | Yes | `res-nfc-casefold-ws-v1`. |
| `mentionId` | Yes | Stable mention identity. |
| `sourceVersionId` | Yes | Pinned source version. |
| `chunkId` | Yes | Source chunk. |
| `surface` | Yes | Raw canonical surface. |
| `proposedType` | Yes | Type proposed by the producer. |
| `typeAuthority` | Yes | `VERIFIED`, `GOLD`, `PROPOSED`, or `UNKNOWN`. |
| `documentSpan` | Yes | `{ "start": integer, "end": integer }`. |
| `evidenceState` | Yes | `VALID` or `EVIDENCE_INVALID`. |
| `outcome` | Yes | One of the six outcome tokens. |
| `reasonCode` | Yes | Result-level reason code. |
| `selectedTargetId` | Yes | Target ID for `RESOLVED`; otherwise `null`. |
| `candidates` | Yes | Stable candidate array; may be empty. |
| `ambiguity` | Yes | Ambiguity object for `AMBIGUOUS`; otherwise `null`. |
| `diagnostics` | Yes | Counts and non-decision diagnostics. |
| `decisionDigest` | Yes | Digest defined in §12.2. |

For `DUPLICATE`, `duplicateOfMentionId` or `duplicateOfCandidateId` MUST be present.

---

## 13. Machine-readable result examples

The examples below show complete decision bodies. `decisionDigest` is omitted from these excerpts only to avoid presenting an illustrative digest as authoritative.

### 13.1 `RESOLVED`

```json
{
  "contractVersion": "v6b-canonical-resolution-1",
  "policyVersion": "canonical-resolution/no-threshold-v1",
  "normalizationProfileId": "res-nfc-casefold-ws-v1",
  "mentionId": "v6b:mention:0000000000000000000000000000000000000000000000000000000000000001",
  "sourceVersionId": "6937e6eb-0f26-570d-aed0-76b37c91cde1",
  "chunkId": "chunk:section-1-4",
  "surface": "RPC",
  "proposedType": "Concept",
  "typeAuthority": "PROPOSED",
  "documentSpan": {
    "start": 1222,
    "end": 1225
  },
  "evidenceState": "VALID",
  "outcome": "RESOLVED",
  "reasonCode": "EXACT_LABEL_UNIQUE",
  "selectedTargetId": "entity:concept:rpc",
  "candidates": [
    {
      "candidateOrdinal": 0,
      "candidateId": "cand:rpc:1222:1225:entity:concept:rpc",
      "targetId": "entity:concept:rpc",
      "targetLabel": "RPC",
      "targetType": "Concept",
      "matchClass": "EXACT",
      "matchKind": "LABEL",
      "disposition": "ELIGIBLE",
      "reasonCode": "MATCH_EXACT_LABEL",
      "failedConstraints": [],
      "score": {
        "kind": "BM25",
        "value": "14.25",
        "decisionBearing": false
      }
    }
  ],
  "ambiguity": null,
  "diagnostics": {
    "candidateCount": 1,
    "supportedCandidateCount": 1,
    "eligibleDistinctTargetCount": 1,
    "candidateSetComplete": true,
    "scoreUsedForDecision": false,
    "thresholdPolicy": "NONE_UNCALIBRATED"
  }
}
```

### 13.2 `AMBIGUOUS`

```json
{
  "contractVersion": "v6b-canonical-resolution-1",
  "policyVersion": "canonical-resolution/no-threshold-v1",
  "normalizationProfileId": "res-nfc-casefold-ws-v1",
  "mentionId": "v6b:mention:0000000000000000000000000000000000000000000000000000000000000002",
  "sourceVersionId": "6937e6eb-0f26-570d-aed0-76b37c91cde1",
  "chunkId": "chunk:section-1-2",
  "surface": "node",
  "proposedType": "Concept",
  "typeAuthority": "PROPOSED",
  "documentSpan": {
    "start": 777,
    "end": 781
  },
  "evidenceState": "VALID",
  "outcome": "AMBIGUOUS",
  "reasonCode": "HOMONYM_COLLISION",
  "selectedTargetId": null,
  "candidates": [
    {
      "candidateOrdinal": 0,
      "candidateId": "cand:node:777:781:entity:node:graph",
      "targetId": "entity:node:graph",
      "targetLabel": "Node",
      "targetType": "Concept",
      "matchClass": "EXACT",
      "matchKind": "LABEL",
      "disposition": "ELIGIBLE",
      "reasonCode": "MATCH_EXACT_LABEL",
      "failedConstraints": [],
      "score": {
        "kind": "BM25",
        "value": "9.10",
        "decisionBearing": false
      }
    },
    {
      "candidateOrdinal": 1,
      "candidateId": "cand:node:777:781:entity:node:network",
      "targetId": "entity:node:network",
      "targetLabel": "Node",
      "targetType": "Concept",
      "matchClass": "EXACT",
      "matchKind": "LABEL",
      "disposition": "ELIGIBLE",
      "reasonCode": "MATCH_EXACT_LABEL",
      "failedConstraints": [],
      "score": {
        "kind": "BM25",
        "value": "8.75",
        "decisionBearing": false
      }
    }
  ],
  "ambiguity": {
    "kind": "HOMONYM_COLLISION",
    "targetIds": [
      "entity:node:graph",
      "entity:node:network"
    ],
    "tieBreakApplied": false,
    "preserved": true
  },
  "diagnostics": {
    "candidateCount": 2,
    "supportedCandidateCount": 2,
    "eligibleDistinctTargetCount": 2,
    "candidateSetComplete": true,
    "scoreUsedForDecision": false,
    "thresholdPolicy": "NONE_UNCALIBRATED"
  }
}
```

### 13.3 `UNRESOLVED`

```json
{
  "contractVersion": "v6b-canonical-resolution-1",
  "policyVersion": "canonical-resolution/no-threshold-v1",
  "normalizationProfileId": "res-nfc-casefold-ws-v1",
  "mentionId": "v6b:mention:0000000000000000000000000000000000000000000000000000000000000003",
  "sourceVersionId": "6937e6eb-0f26-570d-aed0-76b37c91cde1",
  "chunkId": "chunk:section-2-4",
  "surface": "replication",
  "proposedType": "Concept",
  "typeAuthority": "PROPOSED",
  "documentSpan": {
    "start": 2089,
    "end": 2100
  },
  "evidenceState": "VALID",
  "outcome": "UNRESOLVED",
  "reasonCode": "NO_CANDIDATE",
  "selectedTargetId": null,
  "candidates": [],
  "ambiguity": null,
  "diagnostics": {
    "candidateCount": 0,
    "supportedCandidateCount": 0,
    "eligibleDistinctTargetCount": 0,
    "candidateSetComplete": true,
    "scoreUsedForDecision": false,
    "thresholdPolicy": "NONE_UNCALIBRATED"
  }
}
```

### 13.4 `EVIDENCE_INVALID`

```json
{
  "contractVersion": "v6b-canonical-resolution-1",
  "policyVersion": "canonical-resolution/no-threshold-v1",
  "normalizationProfileId": "res-nfc-casefold-ws-v1",
  "mentionId": "v6b:mention:0000000000000000000000000000000000000000000000000000000000000004",
  "sourceVersionId": "6937e6eb-0f26-570d-aed0-76b37c91cde1",
  "chunkId": "chunk:section-1-4",
  "surface": "RPC",
  "proposedType": "Concept",
  "typeAuthority": "PROPOSED",
  "documentSpan": {
    "start": 1222,
    "end": 1226
  },
  "evidenceState": "EVIDENCE_INVALID",
  "outcome": "EVIDENCE_INVALID",
  "reasonCode": "EVIDENCE_INVALID_SURFACE",
  "selectedTargetId": null,
  "candidates": [
    {
      "candidateOrdinal": 0,
      "candidateId": "cand:rpc:1222:1226:entity:concept:rpc",
      "targetId": "entity:concept:rpc",
      "targetLabel": "RPC",
      "targetType": "Concept",
      "matchClass": "EXACT",
      "matchKind": "LABEL",
      "disposition": "EVIDENCE_INVALID",
      "reasonCode": "EXCLUDED_EVIDENCE_INVALID",
      "failedConstraints": [
        "EVIDENCE_INVALID_SURFACE"
      ],
      "score": {
        "kind": "BM25",
        "value": "14.25",
        "decisionBearing": false
      }
    }
  ],
  "ambiguity": null,
  "diagnostics": {
    "candidateCount": 1,
    "supportedCandidateCount": 1,
    "eligibleDistinctTargetCount": 0,
    "candidateSetComplete": true,
    "scoreUsedForDecision": false,
    "thresholdPolicy": "NONE_UNCALIBRATED"
  }
}
```

### 13.5 `NOT_ELIGIBLE`

```json
{
  "contractVersion": "v6b-canonical-resolution-1",
  "policyVersion": "canonical-resolution/no-threshold-v1",
  "normalizationProfileId": "res-nfc-casefold-ws-v1",
  "mentionId": "v6b:mention:0000000000000000000000000000000000000000000000000000000000000005",
  "sourceVersionId": "6937e6eb-0f26-570d-aed0-76b37c91cde1",
  "chunkId": "chunk:book",
  "surface": "Author",
  "proposedType": "Concept",
  "typeAuthority": "PROPOSED",
  "documentSpan": {
    "start": 48,
    "end": 54
  },
  "evidenceState": "VALID",
  "outcome": "NOT_ELIGIBLE",
  "reasonCode": "NOT_ELIGIBLE_METADATA",
  "selectedTargetId": null,
  "candidates": [],
  "ambiguity": null,
  "diagnostics": {
    "candidateCount": 0,
    "supportedCandidateCount": 0,
    "eligibleDistinctTargetCount": 0,
    "candidateSetComplete": true,
    "scoreUsedForDecision": false,
    "thresholdPolicy": "NONE_UNCALIBRATED"
  }
}
```

### 13.6 `DUPLICATE`

```json
{
  "contractVersion": "v6b-canonical-resolution-1",
  "policyVersion": "canonical-resolution/no-threshold-v1",
  "normalizationProfileId": "res-nfc-casefold-ws-v1",
  "mentionId": "v6b:mention:0000000000000000000000000000000000000000000000000000000000000001",
  "sourceVersionId": "6937e6eb-0f26-570d-aed0-76b37c91cde1",
  "chunkId": "chunk:section-1-4",
  "surface": "RPC",
  "proposedType": "Concept",
  "typeAuthority": "PROPOSED",
  "documentSpan": {
    "start": 1222,
    "end": 1225
  },
  "evidenceState": "VALID",
  "outcome": "DUPLICATE",
  "reasonCode": "DUPLICATE_MENTION_ID",
  "selectedTargetId": null,
  "duplicateOfMentionId": "v6b:mention:0000000000000000000000000000000000000000000000000000000000000001",
  "candidates": [],
  "ambiguity": null,
  "diagnostics": {
    "candidateCount": 0,
    "supportedCandidateCount": 0,
    "eligibleDistinctTargetCount": 0,
    "candidateSetComplete": true,
    "scoreUsedForDecision": false,
    "thresholdPolicy": "NONE_UNCALIBRATED"
  }
}
```

---

## 14. Test matrix

| ID | Scenario | Input shape | Expected outcome | Expected reason | Required assertions |
|---|---|---|---|---|---|
| T1 | Unique match | One exact label candidate to one target | `RESOLVED` | `EXACT_LABEL_UNIQUE` | One selected target; one eligible target; score not decision-bearing. |
| T2 | Multiple exact matches | Two exact label candidates to distinct same-type targets | `AMBIGUOUS` | `HOMONYM_COLLISION` or `MULTIPLE_EXACT_TARGETS` | No selected target; both targets preserved; scores cannot break tie. |
| T3 | Alias collision | Two distinct targets share one verified alias | `AMBIGUOUS` | `ALIAS_COLLISION` | No target selected; both targets present; alias source recorded. |
| T4 | Same surface / different type | Same surface matches two targets with different types; `typeAuthority=PROPOSED` | `AMBIGUOUS` | `SAME_SURFACE_DIFFERENT_TYPE` | Proposed type does not select a target. |
| T5a | Context conflict — all excluded | Two targets both have explicit context conflicts | `UNRESOLVED` | `CONTEXT_CONFLICT` | Both candidates show `EXCLUDED_CONTEXT_CONFLICT`; zero eligible targets. |
| T5b | Context conflict — one remains | Two targets, one explicit context conflict | `RESOLVED` | `CONTEXT_FILTER_UNIQUE` | Conflicted candidate excluded; remaining target selected. |
| T5c | Context conflict — multiple remain | Three targets, one explicit context conflict | `AMBIGUOUS` | `CONTEXT_CONFLICT` | Two eligible targets preserved; no ranking. |
| T6 | No match | Zero candidates | `UNRESOLVED` | `NO_CANDIDATE` | No selected target; candidate array empty. |
| T7a | Low-confidence unique candidate | One eligible candidate with low diagnostic score | `RESOLVED` | `EXACT_LABEL_UNIQUE` | Outcome unchanged by low score; `scoreUsedForDecision=false`. |
| T7b | Low-confidence competing candidates | Two eligible candidates with low scores | `AMBIGUOUS` | `HOMONYM_COLLISION` or `MULTIPLE_EXACT_TARGETS` | Low scores do not produce a unique selection. |
| T8 | Deterministic repeat execution | Same pinned mention, candidates, policy, and normalization | Same outcome and reason | Same | Canonical JSON byte-identical across repeated runs; `decisionDigest` identical. |
| T9 | Duplicate mention | Same mention identity payload appears twice | First record resolves normally; second `DUPLICATE` | `DUPLICATE_MENTION_ID` | Duplicate does not change the first decision or target set. |
| T10 | Evidence invalid | Surface does not equal canonical slice | `EVIDENCE_INVALID` | `EVIDENCE_INVALID_SURFACE` | No selected target; candidate remains visible with `EVIDENCE_INVALID` disposition. |
| T11 | Metadata label | Surface `Author` supplied as a lexical mention | `NOT_ELIGIBLE` | `NOT_ELIGIBLE_METADATA` | No resolution attempt; not counted as `UNRESOLVED`. |
| T12 | Normalization distinction | Fullwidth or diacritic variant that is not NFC-equal under the profile | `UNRESOLVED` or no supported match | `NO_SUPPORTED_MATCH` | No `NFKC` or diacritic folding; surface and offsets unchanged. |
| T13 | Unique alias match | One exact verified-alias candidate | `RESOLVED` | `EXACT_ALIAS_UNIQUE` | Alias source recorded; target selected. |
| T14 | Unsupported contextual match | One contextual-only candidate | `UNRESOLVED` | `CONTEXTUAL_MATCH_UNSUPPORTED` | Candidate excluded; never converted to alias or normalized match. |
| T15 | Incomplete candidate set | One known target with `candidateSetComplete=false` | `UNRESOLVED` | `CANDIDATE_SET_INCOMPLETE` | Unique target is not selected solely from an incomplete set. |

---

## 15. Acceptance mapping to #998

| #998 requirement | Contract section | Verification |
|---|---|---|
| Define canonical outcomes `RESOLVED`, `AMBIGUOUS`, `UNRESOLVED`, `EVIDENCE_INVALID/REJECTED`, `NOT_ELIGIBLE`, `DUPLICATE` | §3 | Outcome table, envelope, and one example per outcome in §13. |
| Keep `AMBIGUOUS` and `UNRESOLVED` distinct and never silently collapsed | §4 | Exclusive cardinality rule; collapse prohibition; T2 and T6. |
| Define exact, normalized, alias, and contextual behavior; state unsupported behavior | §5 | Match table; contextual explicitly unsupported; T1, T3, T13, T14. |
| Define normalization without erasing meaningful distinctions | §6 | Permitted transformations and preserved-distinction table; T12. |
| Define deterministic tie handling and thresholds; preserve ambiguity when thresholds are unjustified | §7 | No-threshold policy; cardinality tie rule; no score ranking; T2 and T7. |
| Define whether candidate scores are diagnostic or decision-bearing | §7 | Scores are diagnostic only; `decisionBearing=false`; T7a/T7b. |
| Define reason codes and candidate-level explanations | §9 | Result-level and candidate-level code tables; structured explanation object. |
| Define stable candidate ordering and deterministic serialization | §12 | Candidate sort key, result sort key, RFC 8785, SHA-256 digest; T8. |
| Define same surface/different type, homonyms, aliases, and context conflicts | §10 | Explicit case table; T3, T4, T5a–T5c. |
| Provide decision table and machine-readable examples for every outcome | §11, §13 | Precedence table, outcome table, six JSON examples. |
| Provide test matrix | §14 | T1–T15 including all required scenarios. |
| Provide acceptance mapping and constraints/no-authorization statement | §15, §16 | This section and the authorization boundary below. |

---

## 16. Constraints and no-authorization statement

### 16.1 Required constraints

This contract MUST NOT be implemented or exercised in a way that changes:

- frozen gold;
- fixture content;
- ontology content;
- scoring or denominators;
- historical run artifacts;
- production extraction code;
- persistence schema.

No implementation may create, mutate, or promote canonical entities or ontology content as part of this contract.

### 16.2 Prohibited actions

This contract does not propose or authorize:

- graph writes;
- `:RESOLVES_TO` creation;
- `:REL` creation;
- canonical entity creation;
- relation validation or relation promotion;
- ontology mutation or ontology promotion;
- an authoritative V6-B run;
- a benchmark run;
- a change to V6-A status.

### 16.3 Authorization boundary

V6-A remains **FAILED**. V6-B execution remains **NOT AUTHORIZED**.

This document is a contract draft for #998 under parent #996. It is not an implementation plan, not an execution authorization, and not an acceptance decision. Any implementation, calibration, fixture creation, or V6-B execution requires separate owner authorization, a newly pinned baseline, and explicit approval of the contract version, policy version, normalization profile, and alias source.

### 16.4 Change control

Any change to outcome semantics, reason-code meaning, normalization behavior, tie handling, score status, candidate ordering, or serialization requires a new contract version. Reason codes may be added compatibly; renaming or removing a reason code is a breaking change. Existing decisions remain valid under the policy version that produced them.
