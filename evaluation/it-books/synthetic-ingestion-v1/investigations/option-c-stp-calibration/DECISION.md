# STP over-constraint diagnosis and calibration decision

Evidence class: `SYNTHETIC_CONTRACT_FIXTURE`.

## Diagnosis

The #1072 argument-role regression traces to candidate `cand-5`:

> Consensus can be implemented by Raft or Paxos.

Gold expects object `["Raft", "Paxos"]` with qualifier `["alternative"]`. C-baseline collapsed the object to `"Raft"` and dropped the qualifier under `STP-ARG-CARDINALITY-ONE`, a hard single-object cardinality rule.

## Calibration

`STP-ARG-CARDINALITY-ONE` is retired. The calibrated contract now enforces:

- contradiction dispute outranks coordination preservation;
- coordination preservation outranks soft singular/earlier-mention preference;
- soft rules cannot override hard rules;
- coordination applies only to explicit, source-supported, compatible alternatives;
- arbitrary lists do not create alternatives;
- contradictory coordination becomes `CONTRADICTION`, not `UNRESOLVED` or a forced single reading.

C-calibrated preserves `Raft`/`Paxos` and marks the contradictory `leader-based`/`leaderless` case as `CONTRADICTION`.

## Result

- Baseline: `PARTIAL_WITH_REGRESSION`.
- Calibrated: `CALIBRATED_NO_REGRESSION_FIXTURE_ONLY`.
- Improvements retained: modality, attribution, temporal, qualifiers.
- No argument-role regression.
- No unsupported-assertion increase, fidelity loss, or ontology bias.
- Unresolved and contradictory interpretations preserved correctly.

## Decision

The diagnosed over-constraint is removed on the fixture. An overall STP advantage remains **unproven** because the controls are authored synthetic cases. No Stage 3, production change, Gold mutation, or model inference is authorized.
