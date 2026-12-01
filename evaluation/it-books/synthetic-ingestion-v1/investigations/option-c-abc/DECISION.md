# Option C A/B/C fixture decision

Evidence class: `SYNTHETIC_CONTRACT_FIXTURE`.

This run validates the comparison instrument and the architecture's preservation mechanics. It is not evidence that any arm will outperform another with a particular model.

## Outcome

| Requirement | A | B | C |
|---|---|---|---|
| Re-alignment without re-extraction | fail | pass | pass |
| Preserve valid-unannotated assertions | fail | pass | pass |
| Same-release conflict preserved | fail | pass | pass |
| Superseded premise invalidates derived fact | fail | pass | pass |
| Identical rerun histories retained | fail | pass | pass |
| Gold semantic precision | 1.0 | 0.75 | 1.0 |
| Evidence validity | 1.0 | 0.8 | 1.0 |
| Alignment precision | 1.0 | 0.666667 | 1.0 |

## Decision

Adopt C as the architecture direction for the next design stage:

- source-grounded assertions and evidence remain ontology-independent;
- ontology interpretation is separately versioned and re-alignable;
- conflicts are preserved rather than resolved by precedence;
- derived knowledge is invalidated when premises or alignments change;
- execution history is append-only.

A's ontology coupling fails the re-alignment and governance cases. B preserves source meaning but does not demonstrate the required alignment/evidence/governance controls in this fixture. C satisfies all contract invariants.

This does **not** authorize production graph changes, model inference, Gold mutation, or a model-quality claim. The next step is a separately scoped implementation proposal, not another prompt iteration.
