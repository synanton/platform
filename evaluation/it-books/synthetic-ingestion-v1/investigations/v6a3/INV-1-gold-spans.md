# INV-1 — Gold Mention Span Audit

**Question:** Are all 25 gold mention spans valid against the exact canonical text consumed by extraction?<br>
**Status:** Complete. No gold defect found.

## Artifacts examined

- `evaluation/it-books/synthetic-ingestion-v1/gold/manifest.json` (`f12619bd…`)
- `evaluation/it-books/synthetic-ingestion-v1/results/run-v6a3/` at PR #993/`804a9d86`
- Derived canonical text `data/canonical-text.txt` (`7eb08310…`, 2,833 chars)

## Method

The canonical text was generated from the frozen Markdown through the existing P1 `DocumentStructureService`, which is the gold span basis. Each gold `[start,end)` span was sliced directly from that text and compared with the gold surface. The audit table is `data/gold-span-audit.csv`.

## Findings

- **25/25 gold spans exactly match the canonical text.**
- All structural and metadata spans (Book, Author, Chapter, Section) are exact.
- All lexical/domain spans (Concept, Algorithm) are exact.
- Appendix A/B heading spans are exact in canonical text.
- No gold span required a one-character adjustment.

Examples:

| Gold mention | Span | Canonical slice | Result |
|---|---|---|---|
| RPC | `[1222,1225)` | `RPC` | exact |
| Consensus | `[1489,1498)` | `Consensus` | exact |
| Raft | `[1638,1642)` | `Raft` | exact |
| Alex Morgan | `[58,69)` | `Alex Morgan` | exact |

The apparent one-character shift belongs to the old evaluator, not gold. The run evaluation mapped chunk-relative offsets as `chunk_start + charStart`. Content chunk text inserts `\n\n` where canonical text has `\n`, so body mentions were shifted by one or more characters. Corrected mapping via chunk-text-to-canonical-slice alignment restores the gold coordinate.

## Appendix A/B qualification

The heading spans are exact, but the table chunk range starts at the TABLE element (`[2265,2593)`), not at the Appendix A heading (`[2235,2264)`). Chunk text includes the heading prefix, which lies outside the chunk's canonical range. Four extracted table-heading candidates therefore could not be mapped through the table chunk's canonical slice and are classified separately as `UNMAPPED_CHUNK_PREFIX`. This is a mention-span/table-policy interaction, not a gold span error.

## Confirmed defect versus hypothesis

- **Confirmed:** the evaluator's chunk-to-canonical coordinate mapping is wrong.
- **Rejected:** gold spans have a systemic one-character shift.
- **Open:** how mention spans in table chunks should be compared under the approved conditional table policy.

## Recommendation

Keep the frozen gold unchanged. Correct the evaluator to map chunk text to the canonical slice before scoring. Add a table-aware mention mapping rule if Appendix A/B mentions are to be scored.

## Impact on V6-A acceptance

The old precision/recall/overlap scorecard cannot be used for acceptance. V6-A remains failed for other reasons, but not because the gold spans are invalid.

## Not changed

Frozen gold, source, ontology, scoring, run-v6a/v6a2/v6a3 artifacts, production code, and extractor implementation.
