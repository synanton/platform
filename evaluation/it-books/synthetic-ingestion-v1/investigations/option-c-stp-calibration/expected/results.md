# option-c-stp-calibration-v1

- Evidence class: `SYNTHETIC_CONTRACT_FIXTURE`
- Results checksum: `sha256:6dbfafe33d7bb8b299982d6a94afc01844def396e103c76b24de9f8a7f53fe42`

## Diagnosis

- Candidate: `cand-5`
- Over-constraining rule: `STP-ARG-CARDINALITY-ONE` (RETIRED)
- Calibrated rule: `STP-HARD-COORDINATION-PRESERVE`
- Argument outcome: baseline `wrong` → calibrated `correct`
- Unresolved preservation: `UNRESOLVED`

| Dimension | B | C-calibrated | Delta | Status |
|---|---:|---:|---:|---|
| relationCompleteness | 6 | 6 | +0 | UNCHANGED |
| argumentRoles | 6 | 6 | +0 | UNCHANGED |
| semanticTypeConsistency | 6 | 6 | +0 | UNCHANGED |
| modality | 4 | 6 | +2 | IMPROVED |
| attribution | 5 | 6 | +1 | IMPROVED |
| temporal | 3 | 6 | +3 | IMPROVED |
| qualifiers | 4 | 6 | +2 | IMPROVED |

## Decision

- Baseline: `PARTIAL_WITH_REGRESSION`
- Calibrated: `CALIBRATED_NO_REGRESSION_FIXTURE_ONLY`
- Improvements: modality, attribution, temporal, qualifiers
- Regressions: none
- STP advantage still unproven: `true`
- Model evaluation authorized: `false`
