# Gold v2 Candidate Occurrence Inventory

**Status:** CANDIDATE research dataset. Not adjudicated gold.
**Issue:** #1005
**Schema:** `knowledge-annotation-v1` at `104e6db4`
**Artifact:** `candidate-inventory.json`

## Adjudicated revision 2

`gold-v2-adjudicated.json` is the first human-adjudicated revision:

- 58 occurrences: 53 `POSITIVE`, 5 `OUT_OF_SCOPE`
- all 58 `HUMAN_ADJUDICATED`
- revision 2, previous digest `sha256:f540937d6406...`
- digest `sha256:97737d97385e...`
- 58 decision-log entries with rationale and source context
- no unresolved decisions or disagreements

This is an initial reviewed regression set, not exhaustive Gold v2 coverage.

## What this is

A reproducible seed inventory generated from the frozen P1 structural canonical text and the 25 selected Gold v1 surfaces. Every occurrence of each Gold v1 surface is enumerated, including repeated body/table/appendix occurrences.

- 58 occurrences total: 13 structural, 1 metadata, 44 lexical.
- All occurrences are `annotationStatus=UNREVIEWED`, `reviewStatus=PROPOSED`.
- Occurrence identity is `gold2:occ:<sha256>`, independent of model/provider/generation.
- Dataset digest: `sha256:f540937d6406181c1e544ebfe9ccaf6d828362e860902ce1aad5dd9521497d7f`.

## Scope limitation

This is **not yet an exhaustive concept inventory**. It is limited to occurrences of the existing Gold v1 surfaces. Additional concepts, aliases, variants, context-dependent mentions, negative examples, and ontology mappings still require annotation and human adjudication.

The declared annotation scope is recorded in the dataset. Precision/recall must not be claimed until the inventory is expanded and adjudicated.

## Reproduce

```bash
python3 tools/knowledge-annotation/build_candidate_inventory.py \
  --canonical-text evaluation/it-books/synthetic-ingestion-v1/investigations/v6a3/data/canonical-text.txt \
  --gold evaluation/it-books/synthetic-ingestion-v1/gold/manifest.json \
  --out evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/candidate-inventory.json

python3 tools/knowledge-annotation/validate_gold_v2.py \
  evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/candidate-inventory.json
```

## Review workflow

Generate the review queue:

```bash
python3 tools/knowledge-annotation/review.py queue \
  evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/candidate-inventory.json \
  --out evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/review-queue.json
```

Apply explicit human decisions to produce an `ADJUDICATED` revision with lineage:

```bash
python3 tools/knowledge-annotation/review.py apply \
  evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/candidate-inventory.json \
  path/to/review-decisions.json \
  --out path/to/gold-v2-adjudicated.json
```

Multiple decisions for one occurrence are preserved but require an explicit `resolutions` entry; unresolved disagreements and missing decisions fail closed. The current queue is **58 unreviewed candidates**, not an adjudicated revision.

## Review packet and coverage

```bash
python3 tools/knowledge-annotation/review_packet.py packet \
  evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/candidate-inventory.json \
  --canonical evaluation/it-books/synthetic-ingestion-v1/investigations/v6a3/data/canonical-text.txt \
  --out evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/review-packet.csv

python3 tools/knowledge-annotation/review_packet.py coverage \
  evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/candidate-inventory.json \
  --canonical evaluation/it-books/synthetic-ingestion-v1/investigations/v6a3/data/canonical-text.txt \
  --out evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/coverage-report.json
```

`review-packet.csv` provides surface context for human review. `coverage-report.json` records per-track covered chars, coverage ratio, and uncovered ranges; it is a gap-finding aid, not a completeness claim.

To merge an AI proposal's `rationale`/`sourceContext` into the review packet:

```bash
python3 tools/knowledge-annotation/review_packet.py packet \
  evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/candidate-inventory.json \
  --canonical evaluation/it-books/synthetic-ingestion-v1/investigations/v6a3/data/canonical-text.txt \
  --proposal evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/review-decisions.json \
  --out evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/review-packet-with-ai-proposal.csv
```

`review-decisions.json` is marked `AI_PROPOSED_REVIEW_NOT_HUMAN_DECISIONS`. `review.py apply` rejects it; a human must inspect every occurrence and produce explicit human decisions. The `rationale` and `sourceContext` fields are preserved in `reviewSession.decisionLog` once human decisions are applied.

## Human decisions template

`review-decisions-human-template.json` contains all 58 occurrences with AI-assisted `rationale`/`sourceContext`, but every status is `UNREVIEWED` and reviewer/timestamp fields are placeholders. It fails closed.

To create real decisions:

1. Copy the template to a new file.
2. Replace every `UNREVIEWED` with `POSITIVE`, `NEGATIVE`, `AMBIGUOUS`, or `OUT_OF_SCOPE`.
3. Replace `REPLACE_WITH_HUMAN_REVIEWER` and `REPLACE_WITH_ISO8601`.
4. Remove the template `documentType` or set it to `HUMAN_DECISIONS`.
5. Run `review.py apply` and validate the result.

The pipeline also rejects placeholder reviewer/timestamp values and template document types.

## Offline replay and reports

The revision-2 replay is under `replay-rev2/` and records the exact Gold v2 digest in its manifest:

```bash
python3 tools/it-books-synthetic/model_benchmark/replay_gold_v2.py \
  --gold evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/gold-v2-adjudicated.json \
  --inventory evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/candidate-inventory.json \
  --canonical evaluation/it-books/synthetic-ingestion-v1/investigations/v6a3/data/canonical-text.txt \
  --out evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/replay-rev2
```

Result: replay `PASS`, evaluation `PASS`, 39 exact lexical matches, 5 out-of-scope candidates, checksums verified, two runs byte-identical.

- `adjudication-report.json` — machine-readable adjudication/coverage/replay report.
- `adjudication-report.md` — human-readable report.
- `coverage-adjudicated.json` — per-track coverage and gap ranges.

The replay producer is the deterministic seed inventory, not a model.

## Boundaries

Gold v1, historical runs, ontology content, scoring, and V6-A3 artifacts remain unchanged. No model output is accepted as gold without human adjudication. No benchmark run or V6-B execution is authorized.
