# INV-2 — Gold Mention Completeness Audit

**Question:** Does the gold annotate every valid mention occurrence in the frozen source?<br>
**Status:** Complete. Gold is a selected-occurrence annotation, not a complete occurrence inventory.

## Artifacts examined

- `evaluation/it-books/synthetic-ingestion-v1/gold/manifest.json` (`f12619bd…`)
- Frozen source (`db4f2e99…`)
- Canonical text `data/canonical-text.txt` (`7eb08310…`)
- Run-v6a3 extracted candidates

## Method

For each gold surface, all exact occurrences were enumerated in the canonical text and compared with the single annotated span. The inventory is `data/gold-occurrence-inventory.csv`.

## Findings

Several gold surfaces occur more than once, but only one occurrence is annotated:

| Surface | Annotated occurrences | All occurrences |
|---|---:|---:|
| node | 1 | 18 |
| message | 1 | 5 |
| RPC | 1 | 4 |
| Consensus | 1 | 4 |
| Raft | 1 | 4 |
| distributed system | 1 | 2 |
| log replication | 1 | 2 |
| replicated log | 1 | 2 |

Appendix A repeats concept terms in the table. Those table occurrences are not annotated, and the gold’s negative table assertion is limited to relations (`NO_RELATION`), not mentions.

In run-v6a3, **13 of the unmatched extracted candidates are valid occurrences of gold surfaces that the gold does not annotate**, including:

- RPC at `1193`, `1331`, `2394`
- Consensus at `1477`, `1573`
- Raft at `1631`, `1888`, `2475`
- Message at `993`
- Node, Raft, RPC, and Message in Appendix A

Therefore the reported 68 false positives conflated:

1. valid unannotated occurrences,
2. structural/heading fragments,
3. metadata leakage,
4. genuine noise.

## Confirmed finding versus unresolved decision

- **Confirmed:** the gold is not a complete mention-occurrence inventory.
- **Unresolved owner decision:** should evaluation score only selected annotated occurrences, allow additional valid occurrences without penalty, or introduce a new versioned complete gold?

Do not edit the frozen gold to resolve this.

## Recommendation

Before using precision/recall for acceptance, define the mention completeness policy. At minimum, classify an extracted mention that matches an unannotated occurrence of a gold surface as `UNANNOTATED_VALID_OCCURRENCE`, not as a false positive. If the benchmark requires complete occurrence annotation, create a separately reviewed gold version.

## Impact on V6-A acceptance

The 68 false-positive count is not a trustworthy semantic precision denominator. V6-A still fails on exact recovery, typing, and negative metadata assertions, but the current precision figure must not be used as-is.

## Not changed

Frozen gold, source, ontology, scoring, run artifacts, production code, and extractor implementation.
