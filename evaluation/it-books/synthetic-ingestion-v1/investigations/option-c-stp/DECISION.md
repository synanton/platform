# B-versus-C STP fixture decision

Evidence class: `SYNTHETIC_CONTRACT_FIXTURE`.

## Result

C improves modality, attribution, temporal, and qualifier coverage. C regresses argument roles on the negative-control case where STP over-constrains a valid multi-argument alternative.

Safeguards hold:

- no increase in unsupported assertions;
- no source-fidelity loss;
- no ontology-dependent extraction bias;
- valid-unannotated candidate retained by both arms.

## Decision

`PARTIAL_WITH_REGRESSION`.

The fixture does **not** support declaring an STP advantage. It identifies a plausible trade-off: STP can improve semantic completeness while over-constraining valid alternatives.

## Next

Keep STP as a candidate source of semantic guidance, not a proven advantage. No model evaluation, Stage 3, production change, Gold mutation, or Luna prompt iteration is authorized by this fixture.
