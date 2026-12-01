# Option C B-versus-C STP experiment protocol

Status: deterministic offline protocol for #1069.
Evidence class: `SYNTHETIC_CONTRACT_FIXTURE`.

## Hypothesis

STP guidance improves semantic-assertion completeness and correctness without reducing source fidelity, increasing unsupported assertions, or introducing ontology-dependent extraction bias.

Arms differ only in STP guidance:

- **B** receives ontology-independent semantic extraction context.
- **C** receives the same context plus explicitly pinned STP guidance.
- Both receive the same candidates, evidence rules, ontology release, and downstream alignment.

A null or mixed result is acceptable.

## Controls

- Identical source text, candidate inventory, and evidence-binding rules.
- Both arms must account for every candidate; silent omission fails validation.
- Semantic discovery is not scored; candidates are fixed.
- Gold scope is explicit; valid-unannotated candidates are reported separately from unsupported assertions.
- Each dimension is scored independently: relation, arguments, semantic type, modality, attribution, temporal, qualifiers.
- Source fidelity, unsupported assertions, and ontology bias are separate safeguards.

## Fixture cases

1. Missing modality resolved by STP.
2. Missing attribution resolved by STP.
3. Missing temporal qualifier resolved by STP.
4. Missing qualifier resolved by STP.
5. Negative control: STP over-constrains a valid multi-argument alternative.
6. Valid-unannotated candidate retained by both arms.

## Decision rule

- `STP_ADVANTAGE_SUPPORTED`: C improves at least one dimension with no regressions and no increase in unsupported assertions or fidelity loss.
- `NO_STP_ADVANTAGE`: no improvements and no regressions.
- `PARTIAL_WITH_REGRESSION`: C improves some dimensions but regresses another.
- `REGRESSION`: C only regresses.
- `INCONCLUSIVE`: missing or unscoreable data.

Do not select a model or authorize inference from this fixture.
