# Option C A/B/C fixture decision

Evidence class: `SYNTHETIC_CONTRACT_FIXTURE`.

This run validates the comparison instrument and the architecture's preservation mechanics. It is not evidence that any arm will outperform another with a particular model.

## Outcome

| Requirement | A | B | C |
|---|---|---|---|
| Re-alignment without re-extraction | fail | pass | pass |
| Preserve valid-unannotated assertions | fail | pass | pass |
| Preserve compatible alternatives | fail | fail | pass |
| Same-release conflict preserved | fail | pass | pass |
| Filter semantically invalid candidate | pass | fail | pass |
| Superseded premise invalidates derived fact | fail | pass | pass |
| Identical rerun histories retained | fail | pass | pass |
| Semantic precision | 1.0 | 0.75 | 1.0 |
| Evidence validity | 1.0 | 1.0 | 1.0 |
| Alignment precision | 1.0 | 1.0 | 1.0 |

## Decision

Adopt C as the architecture direction for the next design stage:

- source-grounded assertions and evidence remain ontology-independent;
- ontology interpretation is separately versioned and re-alignable;
- compatible alternatives and conflicts are preserved rather than collapsed by precedence;
- derived knowledge is invalidated when premises or alignments change;
- execution history is append-only.

A's ontology coupling fails re-alignment and governance cases. B preserves source meaning and evidence, but its lack of ontology/STP filtering lets an invalid candidate through and it cannot retain compatible alternative interpretations. C satisfies all contract invariants.

This does **not** authorize production graph changes, model inference, Gold mutation, or a model-quality claim. Stage 2 must apply the same comparison to fixed Synanton documents and adjudicated Gold using deterministic or already-captured outputs before any implementation proposal.
