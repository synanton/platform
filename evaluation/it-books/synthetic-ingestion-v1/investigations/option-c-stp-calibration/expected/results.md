# option-c-stp-calibration-v1

- Evidence class: `SYNTHETIC_CONTRACT_FIXTURE`
- Results checksum: `sha256:85893ea825aaa0dbeba30384144afd953533872f61d28614cd9ae3617adeb45c`

## Diagnosis

- Candidate: `cand-5`
- Over-constraining rule: `STP-ARG-CARDINALITY-ONE` (RETIRED)
- Calibrated rule: `STP-HARD-COORDINATION-PRESERVE`
- Argument outcome: baseline `wrong` → calibrated `correct`
- Unresolved preservation: `UNRESOLVED`

| Dimension | B | C-calibrated | Delta | Status |
|---|---:|---:|---:|---|
| relationCompleteness | 7 | 7 | +0 | UNCHANGED |
| argumentRoles | 7 | 7 | +0 | UNCHANGED |
| semanticTypeConsistency | 7 | 7 | +0 | UNCHANGED |
| modality | 5 | 7 | +2 | IMPROVED |
| attribution | 6 | 7 | +1 | IMPROVED |
| temporal | 4 | 7 | +3 | IMPROVED |
| qualifiers | 5 | 7 | +2 | IMPROVED |

## Decision

- Baseline: `PARTIAL_WITH_REGRESSION`
- Calibrated: `CALIBRATED_NO_REGRESSION_FIXTURE_ONLY`
- Improvements: modality, attribution, temporal, qualifiers
- Regressions: none
- STP advantage still unproven: `true`
- Model evaluation authorized: `false`
