# Provider-Neutral Model Benchmark Harness

**Issues:** #1013 (evaluation harness), #1014 (experiment manifests)
**Status:** Offline harness + mandatory synthetic dry-run gate. No model inference.

## Reproducibility boundary

The harness and manifest are one unit:

1. **Inputs** — canonical source, prompt, output schema, provider output, evaluator version, and an adjudicated Gold v2 revision.
2. **Manifest** — pins profile, provider, model revision, runtime, quantization, hardware/provider identity, prompt/schema/evaluator/corpus/configuration digests, and output checksums.
3. **Artifacts** — immutable raw candidates, evaluated results, manifest, and `SHA256SUMS`. Existing run directories are never overwritten.
4. **Gold gate** — `gold_v2.py` accepts only `datasetStatus=ADJUDICATED`; only `POSITIVE` + `HUMAN_ADJUDICATED` lexical occurrences become expected matches. Ambiguous, negative, and out-of-scope occurrences remain in the inventory for independent reporting.
5. **Evaluation** — reports exact span, exact span + type, overlap, evidence invalidity, duplicates, ambiguity, and unclassified cases independently through the layered evaluator.

## Mandatory dry-run gate

Paid inference is blocked until the offline gate passes. The gate covers:

| Case | Expected category |
|---|---|
| Exact span + type | `EXACT_MATCH` |
| Exact span + wrong type | `EXACT_SPAN_WRONG_TYPE` |
| Overlapping non-exact span | `OVERLAP_ONLY` |
| Invalid canonical range | `EVIDENCE_INVALID` |
| Duplicate occurrence | `DUPLICATE` |
| Ambiguous candidate | `AMBIGUOUS` |
| Missing provenance | `EVIDENCE_INVALID` |
| Deterministic replay + checksums | identical bytes/digests; overwrite refused |

The gate contacts no model provider and changes no historical benchmark status.

## Run

```bash
python3 -m unittest discover -s tools/it-books-synthetic/model_benchmark -p 'test_*.py' -v

python3 tools/it-books-synthetic/model_benchmark/dry_run.py \
  --out /tmp/synanton-model-dry-run
```

## Manifest profiles

- `SYNTHETIC` — offline dry run; requires harness version.
- `GPU5` — local GPU; requires node, device UUID, driver, and CUDA versions.
- `GPU7` — hosted provider; requires provider ID, model ID, and pricing policy.
- `EXTERNAL_VM` — rented GPU VM; requires provider, region, GPU model, and GPU UUID.

Secrets (`api_key`, tokens, passwords, authorization headers) are rejected by the validator.

## Prompt-v2 contract regression

`test_prompt_v2_contract.py` checks exact-surface/full-token expectations, independent
heading/definition/body occurrences, combined-expression boundaries, and Concept vs
Algorithm discipline. These are prompt-contract checks, not model-quality claims.
The binder remains exact-substring based; full-token enforcement is a prompt contract,
not a binder change.

## Offline semantic-run attribution

`analyze_semantic_run.py` attributes each Gold lexical occurrence to resolved-correct,
type error, binder ambiguity, model omission, surface variant, or out-of-scope. It reads
the frozen run package only and makes no provider calls.

## Semantic-only GPU-7 runner

`gpu7_semantic_experiment.py` is offline by default. It makes no provider call
unless both `--execute` and `--authorization-id` are supplied.

- Schema-requested `response_format` JSON with response validation; provider enforcement is not proven by a valid response. Exposed reasoning output is rejected.
- 16K output ceiling; 4K input cap; two calls maximum.
- Pre-call spend estimate and post-call provider-reported cost.
- Truncation, null content, schema failure, token caps, and spend overruns block.
- Deterministic binder resolves canonical evidence; semantic and evidence metrics
  are reported separately.

A new owner authorization is required before execution. See
[`preflight/execution-preflight-v2.md`](../../../docs/research/external-models/preflight/execution-preflight-v2.md).

## Model-facing semantic contract

The model returns only `chunk_id` plus `{text, type, confidence}` mentions. The
deterministic [evidence binder](evidence_binder.py) resolves occurrences and
canonical UTF-16 offsets, preserving ambiguous repeated mentions without guessing.

- [Contract design](../../../docs/implementation/it-books/model-evidence-contract.md)
- [Model-facing schema](contracts/lexical-mentions-v1.schema.json)
- [Contextual schema](contracts/lexical-mentions-context-v1.schema.json)
- [Binder tests](test_evidence_binder.py)
- [Contextual binder simulation](simulate_contextual_binding.py)

## Gold v2 track-aware replay

`replay_gold_v2.py` evaluates an adjudicated Gold v2 revision against a deterministic candidate inventory and records the exact dataset digest.

```bash
python3 tools/it-books-synthetic/model_benchmark/replay_gold_v2.py \
  --gold path/to/gold-v2-adjudicated.json \
  --inventory path/to/candidate-inventory.json \
  --canonical path/to/canonical-text.txt \
  --scope ALL_TRACKS \
  --expected-digest sha256:... \
  --out path/to/replay
```

Scopes are explicit:

- `LEXICAL_ONLY` evaluates lexical occurrences only and records structural/metadata as deferred.
- `ALL_TRACKS` evaluates structural, metadata, and lexical independently.

Structural and metadata use `track_eval.py` occurrence-level evidence/duplicate/exact-span rules. Lexical uses the existing layered `LexicalEvaluator`.

Manifests record `evaluationScope`, `tracksEvaluated`, `tracksDeferred`, the deterministic producer identity, and `promptProvenance` with kind `NONE`; no prompt or model is implied.

## End-to-end offline demo

`offline_demo.py` runs an `ADJUDICATED` Gold v2 fixture twice, writes two immutable run directories, verifies byte-identical raw/evaluated/manifest artifacts, and checks both `SHA256SUMS`. A committed demonstration is under `evaluation/it-books/synthetic-ingestion-v1/investigations/model-benchmark-offline/`.

## Boundaries

No inference, model load, provider spend, K8S operation, V6-A rerun, or V6-B execution is authorized by this harness. Gold v1, historical runs, ontology content, and scoring remain unchanged. The annotation pipeline (#1006) must implement the pinned `knowledge-annotation-v1` contract and must not redefine identity, lifecycle, dataset digest, or adjudication semantics.
