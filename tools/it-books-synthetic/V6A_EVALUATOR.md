# V6-A Layered Evaluator

**Status:** Evaluation framework v1; no production extraction changes.<br>
**Tracker:** #992<br>
**Code:** `tools/it-books-synthetic/v6a_eval.py`<br>
**Tests:** `tools/it-books-synthetic/test_v6a_eval.py`

## Why

The original V6-A scorecard mixed structural, metadata, and lexical expectations into one
mention-extraction number. It also mapped chunk-relative offsets directly onto canonical
offsets, producing false overlap matches, and treated unannotated but valid occurrences as
false positives.

This evaluator splits the gate into independent tracks and makes candidate adjudication explicit.

## Tracks

| Track | Input | Acceptance |
|---|---|---|
| Structural | Gold chunks, generated chunks | Hierarchy, heading levels, coverage, canonical offsets |
| Metadata | Gold Author, run metadata, lexical candidates | Author value exact; no metadata labels in lexical output |
| Lexical | Gold Concept/Algorithm occurrences, candidates, optional inventory | Exact span + type; overlap diagnostic; evidence valid |
| Provenance | Provider, engine, config, source identity, generation, prompt/schema state | Provider-aware required fields |
| Cross-track | All candidates, metadata labels, structural surfaces, graph flags | No metadata/structural leakage, duplicates, or graph writes |

The overall V6-A gate passes only when all tracks pass.

## Candidate categories

- `EXACT_MATCH` — exact canonical span and correct type.
- `EXACT_SPAN_WRONG_TYPE` — exact span, incorrect type/surface.
- `OVERLAP_ONLY` — intersects a gold span but boundaries differ; diagnostic only.
- `VALID_UNANNOTATED` — valid occurrence not selected in the gold.
- `INVALID_CANDIDATE` — adjudicated negative occurrence.
- `DUPLICATE` — same surface/type/span emitted more than once.
- `AMBIGUOUS` — cannot be adjudicated.
- `OUT_OF_SCOPE` — belongs to another producer or track.
- `EVIDENCE_INVALID` — source identity, range, surface, or provenance invalid.
- `UNCLASSIFIED` — selected-occurrence mode without an exhaustive inventory.

## Evaluation modes

- `SELECTED_OCCURRENCE` — score the frozen 25 gold mentions. Unmatched candidates stay
  `UNCLASSIFIED`; do not report precision as if gold were exhaustive.
- `EXHAUSTIVE_OCCURRENCE` — requires an occurrence inventory with `POSITIVE`, `NEGATIVE`,
  `AMBIGUOUS`, and `OUT_OF_SCOPE` statuses. Precision/recall are computed only in the
  adjudicated scope.

Evidence is validated before semantic scoring. A candidate with invalid identity, bounds,
surface, or projection provenance cannot become a semantic success.

## CLI

```bash
python3 tools/it-books-synthetic/v6a_eval.py \
  --run-dir evaluation/it-books/synthetic-ingestion-v1/results/run-v6a3 \
  --gold evaluation/it-books/synthetic-ingestion-v1/gold/manifest.json \
  --canonical-text evaluation/it-books/synthetic-ingestion-v1/investigations/v6a3/data/canonical-text.txt \
  --mode SELECTED_OCCURRENCE \
  --out /tmp/v6a3-eval.json
```

## Current V6-A3 result

The evaluator reproduces the corrected interpretation:

| Track | Outcome |
|---|---|
| Structural | PASS |
| Metadata | FAIL — 7 metadata labels emitted by the lexical provider |
| Lexical | FAIL — 3 exact spans, 2 exact+type, 1 overlap-only, 15 evidence-invalid, 59 unclassified |
| Provenance | PASS — regex prompt/schema fields correctly `NOT_APPLICABLE` |
| Cross-track | FAIL — metadata leakage |
| Overall | FAIL |

This does not change run-v6a3. It is a separate evaluation version applied to the immutable
captured candidates.

## Tests

```bash
python3 -m unittest discover -s tools/it-books-synthetic -p 'test_v6a_eval.py' -v
```

Tests cover exact/type/wrong-type, overlap diagnostics, selected vs exhaustive modes, inventory
negative/positive adjudication, duplicates, out-of-scope metadata, evidence failure, and the
V6-A3 regression counts.
