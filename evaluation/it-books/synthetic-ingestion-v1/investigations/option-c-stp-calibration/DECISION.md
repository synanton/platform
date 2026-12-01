# STP over-constraint diagnosis and calibration decision

Evidence class: `SYNTHETIC_CONTRACT_FIXTURE`.

## Diagnosis

The #1072 argument-role regression traces to candidate `cand-5`:

> Consensus can be implemented by Raft or Paxos.

Gold expects object `["Raft", "Paxos"]` with qualifier `["alternative"]`. C-baseline collapsed the object to `"Raft"` and dropped the qualifier under `STP-ARG-CARDINALITY-ONE`, a hard single-object cardinality rule.

## Calibration

`STP-ARG-CARDINALITY-ONE` is retired. Explicit coordination now falls under the hard rule `STP-HARD-COORDINATION-PRESERVE`; singular and earlier-mention preferences remain soft and cannot delete alternatives.

C-calibrated preserves the unresolved `Raft`/`Paxos` alternative and the second unresolved candidate `cand-6`.

## Result

- Baseline: `PARTIAL_WITH_REGRESSION`.
- Calibrated: `CALIBRATED_NO_REGRESSION_FIXTURE_ONLY`.
- Improvements retained: modality, attribution, temporal, qualifiers.
- No argument-role regression.
- No unsupported-assertion increase, fidelity loss, or ontology bias.
- Unresolved interpretation preserved.

## Decision

The diagnosed over-constraint is removed on the fixture. An overall STP advantage remains **unproven** because the positive and negative controls are authored synthetic cases. No Stage 3, production change, Gold mutation, or model inference is authorized.
