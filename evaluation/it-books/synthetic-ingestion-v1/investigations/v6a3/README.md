# V6-A3 Failure Investigation

**Status:** Investigation only. No production, extractor, gold, scoring, or benchmark-run changes.<br>
**Tracker:** [#992](https://github.com/synanton/platform/issues/992)<br>
**Run under review:** PR #993, merge commit `4a7eb6fc4307da48287f38f8d821e3160858a6f7`<br>
**Platform:** `6308462b5b3ebf8805f31a80ccb755011d77163e`<br>
**Content Extractor:** `c58a097c3a6bb0744b3ea929a5a8a5512375d72e`

## Inputs

| Input | SHA-256 |
|---|---|
| Frozen source | `db4f2e992df82deb62578b0245eed4e99c04cb6bc16c88674820fbcb73add063` |
| Frozen gold manifest | `f12619bd00056e7e996c776f288c2c814840dae31549936e9cbb61b41f04411b` |
| Derived canonical text (2,833 chars) | `7eb08310542e2a9988cad81e05b0fdb78b94d1d6e9ef660c4b17204492ad0834` |

The canonical text was produced from the frozen source through the existing P1 `DocumentStructureService` and is included for audit reproducibility. Run-v6a3 artifacts were treated as read-only.

## Headline findings

1. **All 25 gold spans are exact matches against the canonical text.** The suspected one-character shift is not a gold defect. It is an evaluator coordinate-mapping defect caused by chunk text inserting `\n\n` separators where canonical text uses `\n`.
2. **The old overlap score was invalid.** Corrected mapping gives 4 exact span matches (2 exact span + type), 0 overlap matches, and 81 unmatched extracted candidates — not 1 exact + 16 overlap + 68 false positives.
3. **The 68 false-positive count is not a trustworthy semantic false-positive count.** 13 unmatched candidates are valid unannotated occurrences of gold surfaces; Appendix A contains repeated table terms that gold does not annotate.
4. **The gold conflates producers.** Book/Author/Chapter/Section are structural or metadata responsibilities; Concept/Algorithm are lexical mention extraction. Regex cannot satisfy the full type contract as currently implemented.
5. **Regex candidate noise is real.** Metadata leakage, boundary crossing, heading fragments, title/phrase fragments, stopwords, and identifier-as-mention defects are confirmed.
6. **Provenance reporting is inconsistent.** Regex reports `prompt_version=unknown` and null schema fields; these should be classified explicitly as `NOT_APPLICABLE` for a deterministic provider.

## Investigation index

| ID | Question | Report |
|---|---|---|
| INV-1 | Are all 25 gold spans valid against canonical text? | [INV-1-gold-spans.md](INV-1-gold-spans.md) |
| INV-2 | Is every valid mention occurrence annotated in gold? | [INV-2-gold-completeness.md](INV-2-gold-completeness.md) |
| INV-3 | Which producer owns each mention category? | [INV-3-responsibility-matrix.md](INV-3-responsibility-matrix.md) |
| INV-4 | Are the evaluator counts reproducible and correct? | [INV-4-evaluator-metrics.md](INV-4-evaluator-metrics.md) |
| INV-5 | Which regex candidates are defects versus limitations? | [INV-5-regex-candidates.md](INV-5-regex-candidates.md) |
| INV-6 | Is extraction provenance complete and correctly classified? | [INV-6-provenance.md](INV-6-provenance.md) |

## Reproduce

```bash
python3 evaluation/it-books/synthetic-ingestion-v1/investigations/v6a3/tools/analyze_run_v6a3.py
```

Generated evidence:

- `data/gold-span-audit.csv`
- `data/gold-occurrence-inventory.csv`
- `data/extracted-candidate-classification.csv`
- `data/corrected-mention-comparison.json`
- `data/provenance-matrix.csv`
- `data/canonical-text.txt`

## V6-A status

V6-A remains **FAILED**. The canonical/chunk/ontology path passes, but mention extraction/typing and negative metadata assertions do not. No new run is authorized until the owner reviews these investigations and records decisions on gold completeness, responsibility split, evaluator semantics, and provider scope. V6-B remains unauthorized.

## What was not changed

- Frozen source, gold manifest, ontology, scoring, and run-v6a/v6a2/v6a3 artifacts.
- Production extraction code and the regex adapter.
- Benchmark acceptance criteria.
- No new benchmark run was started.
