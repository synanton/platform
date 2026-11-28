# INV-6 — Extraction Provenance Audit

**Question:** Does regex extraction record complete, correctly classified provenance?<br>
**Status:** Complete. Functional provenance exists, but prompt/schema fields are misclassified.

## Artifacts examined

- `results/run-v6a3/raw/extraction-results-json.txt`
- `results/run-v6a3/run-manifest.json`
- `results/run-v6a3/preflight.md`
- `results/run-v6a3/extraction-evidence.json`
- `LlmProvenance.NONE` and `RegexExtractorAdapter` at Platform `6308462b`

## Observed values

| Field | Observed | Correct classification |
|---|---|---|
| provider | `regex` | PRESENT |
| engine | `RegexExtractorAdapter` | PRESENT |
| extraction_generation | UUID present | PRESENT |
| source_version_id | `6937e6eb…` | PRESENT |
| ontology_release_id | `7f627815…` | PRESENT |
| ontology_release_digest | pinned `3a4a5edf…` | PRESENT |
| prompt_version | `unknown` | `NOT_APPLICABLE` |
| prompt_compiled_digest | null | `NOT_APPLICABLE` |
| prompt_rendered_digest | null | `NOT_APPLICABLE` |
| schema_version | null | `NOT_APPLICABLE` |
| schema_digest | null | `NOT_APPLICABLE` |
| finish_reason | null | `NOT_APPLICABLE` |
| gateway_request_id | null | `NOT_APPLICABLE` |
| gateway_execution_id | null | `NOT_APPLICABLE` |

The matrix is reproduced in `data/provenance-matrix.csv`.

## Root cause

`LlmProvenance.NONE` uses `promptVersion = "unknown"`. `RegexExtractorAdapter` returns `LlmProvenance.NONE` because regex has no LLM prompt or extraction schema. The run manifest therefore records `prompt_version=unknown` and null schema fields, while the preflight describes them as `NOT_APPLICABLE`.

These fields are not missing evidence from a broken LLM call; they are inapplicable to a deterministic provider.

## Recommendation

For deterministic regex:
- record prompt/schema/LLM-gateway fields explicitly as `NOT_APPLICABLE`;
- record provider, engine class, extraction generation, source version, ontology release, and configuration snapshot as the actual provenance;
- do not label inapplicable fields as `unknown` or mark provenance PARTIAL solely because they are absent;
- keep the empty SCEP `schema_digest` separate as content_extractor #32.

For an LLM provider, prompt/schema digest fields remain required.

## Impact on V6-A acceptance

The current provenance presentation is inconsistent, but this is not the primary functional failure. It should be corrected in the evaluator/manifest contract before another run so provenance PASS/FAIL is meaningful.

## Not changed

Gold, source, ontology, scoring, run artifacts, production code, and extractor implementation.
