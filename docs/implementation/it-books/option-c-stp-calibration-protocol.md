# STP over-constraint diagnosis and calibration protocol

Status: deterministic offline diagnosis for #1073.
Evidence class: `SYNTHETIC_CONTRACT_FIXTURE`.

## Purpose

Trace the argument-role regression in #1072, separate hard semantic constraints from soft interpretive preferences, and test whether calibration preserves valid alternatives and unresolved interpretations without losing measured gains.

## Baseline

- B: ontology-independent semantic interpretation.
- C-baseline: #1072 STP behavior; over-constrains `cand-5`.
- C-calibrated: coordinated alternatives preserved; soft preferences do not discard alternatives.

## Diagnosis target

`cand-5` — "Consensus can be implemented by Raft or Paxos."

Gold expects object `["Raft", "Paxos"]` and qualifier `["alternative"]`. C-baseline collapses to `"Raft"` and drops the qualifier. The responsible rule is `STP-ARG-CARDINALITY-ONE`, a hard cardinality constraint that must be retired.

## Rule classes

- `HARD`: evidence exactness, explicit argument roles, coordination preservation, explicit modality/attribution/temporal/qualifier preservation.
- `SOFT`: singular preference only when no coordination is present; earlier-mention preference for display order only.

Soft rules may rank interpretations. They may not delete compatible alternatives.

## Controls

1. Positive: C-calibrated retains modality, attribution, temporal, and qualifier gains.
2. Negative: C-calibrated must not force a single reading when alternatives are explicit.
3. Negative: an active hard single-object rule fails validation.
4. Negative: an improvement without a cataloged rule attribution fails validation.
5. Parity: B, C-baseline, and C-calibrated account for every candidate.

## Decision rule

A calibrated fixture result may show `CALIBRATED_NO_REGRESSION_FIXTURE_ONLY`. It does not establish a general STP advantage, authorize Stage 3, or justify production changes.

## Reproduction

```bash
python3 tools/knowledge-annotation/stp_calibration.py \
  --root evaluation/it-books/synthetic-ingestion-v1/investigations/option-c-stp-calibration \
  --out /tmp/option-c-stp-calibration
```
