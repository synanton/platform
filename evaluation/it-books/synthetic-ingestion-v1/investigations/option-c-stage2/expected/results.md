# option-c-stage2-fixed-gold-v3

- Evidence class: `FIXED_DOCUMENT_REPLAY`
- Gold: `it-books-gold-v2-candidate` rev 3
- Gold digest: `sha256:125d84bbbd8b42216d40aa93cfa2ce6b37c6fad3d92ff8b2bfd9a1515ee02916`
- Projection digest: `sha256:7eb08310542e2a9988cad81e05b0fdb78b94d1d6e9ef660c4b17204492ad0834`
- Run: `gpu7-gpt-6-luna-prompt-v2-8k` / `gpt-6-luna`
- Candidate provenance: `gpu7-gpt-6-luna-context-v1` (mismatch: `true`)
- Results checksum: `sha256:dc40fb54b55fe438dfc68ef1e9f6a7850704b95a5f92dc1f13221d185dec5d05`

## Shared captured candidates

Candidates: 83; Gold lexical occurrences: 44; exact matches: 28; wrong type: 3; overlap only: 11; ambiguous: 40; out of scope: 1.

Strict precision: 0.666667; recall: 0.636364. These are shared baseline observations, not arm differences.

Scoring interpretation: `SHARED_BASELINE_NOT_COMPARATIVE`.

## Measured architecture behavior

| Arm | Conflict preserved | Re-extraction events | Information loss | Re-extraction free |
|---|---:|---:|---:|---|
| A | 0/3 | 1 | 1 | false |
| A candidate accountability | 83/83 | | | |
| B | 3/3 | 0 | 0 | true |
| B candidate accountability | 83/83 | | | |
| C | 3/3 | 0 | 0 | true |
| C candidate accountability | 83/83 | | | |

## Conflict preservation detail

All conflict records retain candidate identity, original evidence generation, and projection digest.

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
- B vs C: `NOT_DISTINGUISHED_BY_STAGE_2`
- Option C winner: `false`
- Architecture conclusion: `SEPARATION_SUPPORTED_STP_ADVANTAGE_UNPROVEN`
- Architecture direction: Preserve ontology-independent assertions and versioned alignment; retain STP as unproven guidance.
- Stage 3: `NOT_AUTHORIZED`
