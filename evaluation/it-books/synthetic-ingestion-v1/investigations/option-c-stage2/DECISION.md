# Stage 2 decision

Evidence class: `FIXED_DOCUMENT_REPLAY`.

## Measured

- Shared captured candidates: 83.
- Gold lexical occurrences: 44; exact matches 28; strict precision 0.666667; recall 0.636364.
- A preserves 0/3 same-release type conflicts and requires re-extraction on ontology change.
- B and C preserve 3/3 measured conflicts and are re-extraction-free.
- Entity resolution, derived facts, and repeated alignment execution history are not captured, so those dimensions are not scored.

## Decision

- A is rejected for the Option C architecture direction on measured re-alignment and conflict behavior.
- B and C are indistinguishable on the dimensions this replay can measure.
- C remains the design direction from Stage 1 because it carries versioned alignment and append-only execution history by contract, but Stage 2 did **not** measure those advantages on this material.

## Unresolved trade-offs

- The captured candidates are identical across arms, so semantic discovery is inconclusive.
- No entity-resolution, derived-fact, or repeated-alignment-execution artifacts exist for this material.
- Stage 2 does not establish that C or B produces better assertions than A with any model.

## Gate

No Stage 3 model evaluation, production graph change, Gold mutation, or implementation proposal is authorized by this result. If semantic discovery becomes decision-critical, Stage 3 requires separate authorization and must retain this Stage 2 baseline.
