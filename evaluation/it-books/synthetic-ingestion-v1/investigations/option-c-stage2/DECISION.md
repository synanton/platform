# Stage 2 decision

Evidence class: `FIXED_DOCUMENT_REPLAY`.

## Measured

- Shared captured candidates: 83.
- Gold lexical occurrences: 44; exact matches 28; strict precision 0.666667; recall 0.636364.
- A preserves 0/3 same-release type conflicts and requires re-extraction on ontology change.
- B and C preserve 3/3 measured conflicts and are re-extraction-free.
- Entity resolution, derived facts, and repeated alignment execution history are not captured, so those dimensions are not scored.

## Architectural conclusion

- Separating source assertions from ontology interpretation is supported.
- B and C are indistinguishable on the dimensions this replay can measure.
- The incremental value of STP guidance over B is **not demonstrated**.
- C is retained only as the design direction because it carries versioned alignment and append-only execution history by contract; Stage 2 did not measure those advantages.

## Provenance finding

The captured candidates preserve identity, evidence generation, and projection digest. However, the frozen candidate-level `evidenceGeneration` field is hardcoded to `gpu7-gpt-6-luna-context-v1` while the run package is `gpu7-gpt-6-luna-prompt-v2-8k`. Stage 2 records this mismatch and treats the pinned run manifest as authoritative. It does not rewrite the captured field.

## Unresolved trade-offs

- All arms receive the same captured candidates, so semantic discovery is inconclusive.
- No entity-resolution, derived-fact, or repeated-alignment-execution artifacts exist for this material.
- Stage 2 does not establish that C produces better assertions than B or A with any model.

## Gate

No Stage 3 model evaluation, production graph change, Gold mutation, or implementation proposal is authorized by this result. The next step is a focused B-versus-C design experiment on deterministic fixtures that define what STP guidance is expected to improve.
