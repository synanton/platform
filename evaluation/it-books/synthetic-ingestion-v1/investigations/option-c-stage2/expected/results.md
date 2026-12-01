# option-c-stage2-fixed-gold-v3

- Evidence class: `FIXED_DOCUMENT_REPLAY`
- Gold: `it-books-gold-v2-candidate` rev 3
- Gold digest: `sha256:125d84bbbd8b42216d40aa93cfa2ce6b37c6fad3d92ff8b2bfd9a1515ee02916`
- Projection digest: `sha256:7eb08310542e2a9988cad81e05b0fdb78b94d1d6e9ef660c4b17204492ad0834`
- Run: `gpu7-gpt-6-luna-prompt-v2-8k` / `gpt-6-luna`
- Results checksum: `sha256:536ece39c4d51ac4df7f9eb4bcaa70b832c4503bab66f439dd07fa756edea38f`

## Shared captured candidates

Candidates: 83; Gold lexical occurrences: 44; exact matches: 28; wrong type: 3; overlap only: 11; ambiguous: 40; out of scope: 1.

Strict precision: 0.666667; recall: 0.636364. These are shared baseline observations, not arm differences.

## Measured architecture behavior

| Arm | Conflict preserved | Re-extraction events | Information loss | Re-extraction free |
|---|---:|---:|---:|---|
| A | 0/3 | 1 | 1 | false |
| B | 3/3 | 0 | 0 | true |
| C | 3/3 | 0 | 0 | true |

## Dimension status

- **semanticDiscovery**: `INCONCLUSIVE_SHARED_CANDIDATES` — All arms receive the same captured candidates; model discovery behavior cannot be compared.
- **evidenceBinding**: `SHARED_BASELINE`
- **alignment**: `MEASURED`
- **realignment**: `MEASURED`
- **entityResolution**: `NOT_APPLICABLE` — No entity-resolution outputs were captured.
- **derivedFacts**: `NOT_APPLICABLE` — No derived-fact outputs were captured.
- **executionHistory**: `NOT_CAPTURED` — No repeated alignment executions exist for this material.

## Decision

- A: `FAILS_MEASURED_REEXTRACTION_AND_CONFLICT`
- B: `PASSES_MEASURED_REALIGNMENT_AND_CONFLICT`
- C: `PASSES_MEASURED_REALIGNMENT_AND_CONFLICT_HISTORY_NOT_MEASURED`
- Semantic comparison: `INCONCLUSIVE`
- Architecture direction: C retained as design direction; no semantic advantage established.
- Stage 3: `NOT_AUTHORIZED`
