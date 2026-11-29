# Offline Model-Benchmark Reproducibility Demonstration

**Status:** PASS — offline replay verified.
**Issues:** #1013, #1014, #1004
**Fixture:** synthetic adjudicated Gold v2 demo dataset, not authoritative gold.
**Model inference:** none.

## What this demonstrates

The provider-neutral harness consumed an `ADJUDICATED` `knowledge-annotation-v1` fixture, a canonical text, and a provider-neutral candidate file. It produced two independent run directories and verified:

- byte-identical raw candidates;
- byte-identical evaluated results;
- byte-identical manifests;
- valid `SHA256SUMS` in both runs;
- separate raw, evaluated, and manifest artifacts.

The fixture has 7 human-adjudicated occurrences across structural, metadata, and lexical tracks. Only the 2 positive lexical occurrences are expected lexical matches; negative, ambiguous, and out-of-scope occurrences remain inventory-only.

## Result

The evaluation outcome is intentionally `FAIL`. The candidate fixture includes a wrong type, duplicate, invalid range, missing provenance, negative, ambiguous, and out-of-scope case. This exercises reporting, not model quality.

Category counts:

- `EXACT_MATCH`: 2
- `EXACT_SPAN_WRONG_TYPE`: 1
- `DUPLICATE`: 1
- `EVIDENCE_INVALID`: 2
- `INVALID_CANDIDATE`: 1
- `AMBIGUOUS`: 1
- `OUT_OF_SCOPE`: 1

Replay status: `PASS`. Gold dataset digest: `sha256:e29e7f0a1eb29166387ce31f4daa9db786c72565c704d08d9423e38c512e8a88`.

## Artifacts

- `run-a/` and `run-b/` — independent replay runs.
- `run-*/raw-candidates.json` — immutable provider-neutral candidates.
- `run-*/evaluated-results.json` — normalized evaluation output.
- `run-*/manifest.json` — pinned inputs and artifact digests.
- `run-*/SHA256SUMS` — checksum manifest.
- `replay-check.json` — independent replay comparison.

## Reproduce

```bash
python3 tools/it-books-synthetic/model_benchmark/offline_demo.py \
  --out evaluation/it-books/synthetic-ingestion-v1/investigations/model-benchmark-offline
```

## Boundaries

This is a synthetic fixture, not the authoritative Gold v2 inventory and not a model-quality result. No model/provider invocation, model load, GPU allocation, spend, K8S operation, V6-A rerun, or V6-B execution occurred. Gold v1, historical runs, ontology content, and scoring remain unchanged. V6-A remains failed; V6-B remains unauthorized.
