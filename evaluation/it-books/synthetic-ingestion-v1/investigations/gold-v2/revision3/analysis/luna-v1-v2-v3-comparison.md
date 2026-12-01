# GPT-6 Luna V1 / V2 / V3 Comparison

**Gold:** revision 3, lexical-only, unchanged.
**Provider calls for this comparison:** 0.

| Metric | V1 contextual (4K) | V2 occurrence-v1 (8K) | V3 prompt-v2 (8K) |
|---|---:|---:|---:|
| Outcome | FAIL | FAIL | FAIL |
| Returned mentions | 8 | 77 | 87 |
| Evidence resolution | 100% | 92.2% | 95.4% |
| Positive occurrence recall | 18.2% (8/44) | 61.4% (27/44) | 63.6% (28/44) |
| Additional-occurrence recall | 14.3% | 57.1% | 53.6% |
| Type accuracy on positive Gold-matched | 100% | 93.1% | 90.3% |
| Positive surface coverage | 84.1% | 97.7% | 100% |
| Unmatched resolved candidates | 0 | 40 | 51 |
| Whole-surface omissions | 7 | 1 | 0 |
| Additional-occurrence omissions | 25 | 14 | 13 |
| Wrong-type matches | 0 | 2 | 3 |

## Interpretation

Prompt v2 achieved full surface coverage and a small increase in positive occurrence
recall (27 → 28). It did not improve additional-occurrence recall; it regressed
slightly (57.1% → 53.6%). It also increased unmatched resolved candidates (40 → 51)
and reduced positive type accuracy (93.1% → 90.3%).

The result is therefore mixed, not a clean improvement. The dominant remaining failure
is still occurrence completeness, with increased over-extraction. V3 is frozen as a
FAIL; no further prompt iteration should be inferred without a new, specific
hypothesis and offline evidence.
