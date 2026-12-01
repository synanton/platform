# Gold v2 Revision 3

**Status:** ADJUDICATED.
**Policy:** [Gold v2 Annotation Policy](../../../../../../docs/implementation/it-books/gold-v2-annotation-policy.md)
**Baseline:** Revision 2 digest `sha256:97737d97385e...`
**Candidate digest:** `sha256:bf79beb50b65...`
**Adjudicated digest:** `sha256:125d84bbbd8b...`

## Result

- 70 occurrences: 64 `POSITIVE`, 6 `OUT_OF_SCOPE`.
- Tracks: 14 structural, 6 metadata, 50 lexical.
- All 70 occurrences are `HUMAN_ADJUDICATED`.
- 57 revision-2 occurrences were carried forward.
- 13 new human decisions were logged.
- Revision 3 records `previousDatasetDigest` from the revision-3 candidate draft.

## Policy conflict resolution

`Remote Procedure Call (RPC)` is one full-span positive occurrence. The
overlapping inner `RPC` occurrence at `[1222,1225]` was explicitly adjudicated
`OUT_OF_SCOPE`, so no overlapping positive lexical occurrences remain.

## Replay and coverage

- Replay status: `PASS`.
- Evaluation outcome: `PASS`.
- `EXACT_MATCH`: 44.
- `OUT_OF_SCOPE`: 6.
- Two runs byte-identical; both `SHA256SUMS` verified.
- Gold digest recorded in replay manifests: `sha256:125d84bbbd8b...`.
- Producer: deterministic seed inventory, not a model.
- Coverage: 14 structural, 6 metadata, 50 lexical occurrences.

## Track-aware benchmark replay (#1025)

`replay-benchmark/` contains explicit `ALL_TRACKS` and `LEXICAL_ONLY` replays against the exact revision-3 digest.

- `ALL_TRACKS`: structural 14, metadata 6, lexical 44 exact matches; lexical has 6 out-of-scope candidates; all tracks PASS.
- `LEXICAL_ONLY`: lexical only; structural and metadata are recorded as deferred.
- Producer: deterministic seed inventory. Prompt provenance: `NONE`. No model or inference.
- See `replay-benchmark/report.json` and `report.md`.

## Offline model-run attribution

`analysis/gpu7-glm-5.3-flash-attribution.md` attributes the eight raw semantic mentions
against all 50 lexical Gold occurrences: 32 binder-ambiguous correct-type occurrences,
7 model omissions, 4 surface-variant non-bindings, 1 resolved wrong-type occurrence, and
6 out-of-scope occurrences. The frozen run package was not modified and no provider
calls were made for this analysis.

## Contextual evidence-binding simulation

`analysis/contextual-binder-simulation.md` tests verbatim evidence quotes derived
from Gold spans for binder testing only. It resolves 50/50 lexical occurrences,
including all 32 previously binder-ambiguous correct-type occurrences and all 44
positive occurrences. This proves binder capability, not model behavior; no
provider calls were made.

## GPT-6 Luna contextual run

`model-runs/gpu7-gpt-6-luna-context-v1/` is the authorized Responses-API run.

- 2/2 calls; spend $0.0002708 / $0.25; 0 reasoning tokens.
- 8 mentions; 8 resolved by the contextual binder; 0 ambiguous/quote-not-found/text-not-in-quote.
- 8/44 exact span+type matches; type accuracy on returned mentions 1.000; candidate recall 18.2%.
- 36 positive occurrences unmatched: 7 whole-surface omissions, 25 additional-occurrence omissions, 4 surface variants.
- Frozen GLM run is unchanged.

## Occurrence-complete GPT-6 Luna 8K run

`model-runs/gpu7-gpt-6-luna-occurrence-v2-8k/` is the authorized occurrence-prompt run.

- 2/2 calls; spend $0.0010638 / $0.25; 0 reasoning tokens; no truncation.
- 77 mentions; 71 resolved (92.2%), 5 ambiguous, 1 text-not-in-quote.
- 27/44 exact span+type matches (61.4% recall), up from 18.2%.
- 2 exact-span wrong-type; 29 positive Gold-matched resolved mentions with 93.1% positive type accuracy (31 including 2 out-of-scope matches; 93.5% all Gold-matched).
- 14 additional-occurrence omissions and 1 whole-surface omission remain.
- Additional-occurrence recall: 57.1%.
- 40 resolved candidates were unmatched to the limited Gold inventory and are unscored, not automatically false positives.
- Outcome is still FAIL: occurrence completeness is improved but not achieved.

## Remaining Luna 8K omissions

`analysis/gpt-6-luna-occurrence-8k-omissions-findings.md` diagnoses the 17 remaining
diagnostic rows. The dominant pattern is plural/inflected surface mismatch (`nodes` vs
Gold singular `node`) plus heading/definition duplicate bias, combined-expression
splitting, and two type errors. This is offline analysis; the frozen run is unchanged.

## Surface-policy note

Revision 3 predates the exact-surface Gold policy. Some legacy `node` annotations
cover the singular substring inside plural `nodes` tokens. They remain frozen and are
not reinterpreted; future revisions must annotate exact source surfaces. Overlap-only
matches against these spans are not exact matches.

## Luna V1/V2/V3 comparison

`analysis/luna-v1-v2-v3-comparison.md` compares the frozen Luna runs. V3 prompt-v2
reaches full surface coverage and 28/44 occurrence recall, but additional-occurrence
recall regressed slightly and unmatched resolved candidates increased. V3 is frozen as
FAIL; no further prompt iteration is inferred without a new hypothesis.

## Luna V3 four-part error attribution

`analysis/gpt-6-luna-prompt-v2-8k-errors.md` and
`gpt-6-luna-prompt-v2-8k-error-findings.md` attribute the remaining V3 errors:
13 occurrence omissions, 51 unmatched resolved candidates (15 overlap Gold, 36
full-token unannotated), 3 type errors, and 4 evidence failures. Two policy conflicts
must be resolved offline before another run: prompt-v2 Algorithm examples for
leader election/log replication versus Gold `Concept`, and rev3 legacy singular-inside-
plural spans versus the exact-surface policy.

## Artifacts

- `candidate-inventory.json` — 70-occurrence candidate draft.
- `review-decisions-rev3-human.json` — 13 human decisions.
- `gold-v2-adjudicated.json` — adjudicated revision 3.
- `review-queue.json`, `review-packet*.csv` — review artifacts.
- `policy-review-item.json` — overlap conflict history.
- `coverage-report.json`, `coverage-adjudicated.json` — coverage.
- `replay-rev3/` — earlier lexical replay evidence.
- `replay-benchmark/` — track-aware all-track and lexical-only replays with report and checksums.

## Boundaries

This is still limited to the frozen synthetic source and the original Gold v1
surfaces plus 12 targeted expansions. It is not exhaustive Gold v2 coverage.
No inference, spend, GPU allocation, K8S operation, V6-A rerun, or V6-B
execution occurred. V6-A remains failed; V6-B remains unauthorized.
