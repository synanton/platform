# option-c-stp-b-vs-c-v1

- Evidence class: `SYNTHETIC_CONTRACT_FIXTURE`
- Gold: `option-c-stp-gold-v1` (synthetic adjudicated regression subset)
- Results checksum: `sha256:f2c447eba55e37231696ff2637cb0c50d468b3f820f7d7636e064642c658074b`

| Dimension | B | C | Delta | Status |
|---|---:|---:|---:|---|
| relationCompleteness | 5 | 5 | +0 | UNCHANGED |
| argumentRoles | 5 | 4 | -1 | REGRESSED |
| semanticTypeConsistency | 5 | 5 | +0 | UNCHANGED |
| modality | 3 | 5 | +2 | IMPROVED |
| attribution | 4 | 5 | +1 | IMPROVED |
| temporal | 2 | 5 | +3 | IMPROVED |
| qualifiers | 3 | 4 | +1 | IMPROVED |

## Safeguards

- Unsupported assertions: B=0, C=0, increase=0
- Fidelity loss: 0.0
- Ontology-dependent bias: B=False, C=False
- Valid-unannotated retained: B=1, C=1

## Decision

- Status: `PARTIAL_WITH_REGRESSION`
- STP advantage: `false`
- Improvements: modality, attribution, temporal, qualifiers
- Regressions: arguments
- Null result acceptable: `true`
- Model evaluation authorized: `false`
