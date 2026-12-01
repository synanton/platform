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

- `HARD`: evidence exactness, explicit argument roles, coordination preservation, contradiction dispute, explicit modality/attribution/temporal/qualifier preservation.
- `SOFT`: singular preference only when no coordination is present; earlier-mention preference for display order only.

Precedence is explicit:

- contradiction dispute outranks coordination preservation;
- coordination preservation outranks singular and earlier-mention preferences;
- soft rules carry `cannotOverrideHard: true`.

Soft rules may rank interpretations. They may not delete compatible alternatives.

## Coordination scope

`STP-HARD-COORDINATION-PRESERVE` applies only when the source explicitly supports coordination, the coordination marker is in the pinned allowed set, and the alternatives are compatible. It must not infer alternatives from arbitrary lists and must not preserve contradictory readings as compatible alternatives.

`STP-HARD-CONTRADICTION-DISPUTE` marks incompatible coordinated readings as `CONTRADICTION`, not `UNRESOLVED` or a single forced reading.

## Controls

1. Positive: C-calibrated retains modality, attribution, temporal, and qualifier gains.
2. Negative: C-calibrated must not force a single reading when alternatives are explicit.
3. Negative: an active hard single-object rule fails validation.
4. Negative: an improvement without a cataloged rule attribution fails validation.
5. Negative: coordination applied outside explicit compatible scope fails validation.
6. Negative: coordination applied to a contradiction fails validation.
7. Negative: soft preference precedence above hard coordination fails validation.
8. Failure attribution recomputes the original regression as resolved and rejects reintroduction of the retired rule.
9. Parity: B, C-baseline, and C-calibrated account for every candidate.

## Decision rule

A calibrated fixture result may show `CALIBRATED_NO_REGRESSION_FIXTURE_ONLY`. It does not establish a general STP advantage, authorize Stage 3, or justify production changes.

## Reproduction

```bash
python3 tools/knowledge-annotation/stp_calibration.py \
  --root evaluation/it-books/synthetic-ingestion-v1/investigations/option-c-stp-calibration \
  --out /tmp/option-c-stp-calibration
```
