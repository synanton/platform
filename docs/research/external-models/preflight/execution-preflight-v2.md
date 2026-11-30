# GPU-7 Semantic-Only Execution Preflight — Gold v2 Revision 3

**Issue:** #1030
**Status:** `AWAITING_NEW_OWNER_AUTHORIZATION`. The previous two-call authorization is exhausted.
**No inference, provider spend, GPU allocation, K8S operation, or V6-A/V6-B execution is authorized by this document.**

## 1. Pinned inputs

| Field | Pin |
|---|---|
| Gold dataset | `revision3/gold-v2-adjudicated.json` |
| Gold digest | `sha256:125d84bbbd8b42216d40aa93cfa2ce6b37c6fad3d92ff8b2bfd9a1515ee02916` |
| Gold revision | `3`, `ADJUDICATED` |
| Canonical digest | `sha256:7eb08310542e2a9988cad81e05b0fdb78b94d1d6e9ef660c4b17204492ad0834` |
| Prompt | `lexical-semantic-prompt-v1.txt` |
| Prompt digest | `sha256:0eed53ddec1f1ce50ee44f777539ba0a1bcffd7f967d959f1830de540f1db9b5` |
| Model schema | `contracts/lexical-mentions-strict-v1.schema.json` |
| Schema digest | `sha256:d3560af4e025cfbeaf5141383e4c773f71e67baa0f2737f67ce84a6076015acb` |
| Binder | `evidence_binder.py` v1; owns canonical UTF-16 spans |
| Evaluator | `layered-occurrence-v1` |
| Harness | `gold-v2-semantic-runner-v1` |
| Model | `glm-5.3-flash` |
| Provider | `opencode` |

## 2. Experiment configuration

| Field | Value |
|---|---|
| Provider calls | Exactly 2 maximum: 1 structured-output/capability probe + 1 lexical extraction |
| Input cap | 4,000 tokens per call |
| Output cap | 16,384 tokens per call; ceiling, not target |
| Exposed reasoning output | Disabled in request (`thinking: disabled`, `reasoning_effort: low`); non-empty `reasoning_content` is rejected |
| Structured output | Schema requested via `response_format`; response must validate. Provider enforcement is **not proven** by a valid response alone. |
| Pre-request input check | UTF-8 byte upper bound + 128-token overhead must be ≤ 4,000 before each call |
| Pre-call estimate | `$0.008792` per call at pinned prices; two calls `$0.017584` |
| Hard spend cap | **$1.00 total, including retries** |
| Fallback | None |
| Retries | No additional calls; any retry counts toward the two-call cap |
| Evaluation scope | Lexical only |
| Run directory | `revision3/model-runs/gpu7-glm-5.3-flash-semantic-v1/` |

## 3. Model-facing contract

The model returns exactly:

```json
{
  "chunk_id": "canonical-full",
  "mentions": [
    {"text": "Remote Procedure Call (RPC)", "type": "Concept", "confidence": 0.96}
  ]
}
```

No offsets, hashes, source IDs, evidence objects, provenance, or free-form reasoning.
The deterministic binder resolves occurrences and canonical UTF-16 spans.

## 4. Structured-output claim

The experiment can establish **schema-requested and response-validated** output.
It cannot prove that the provider constrained generation rather than following the
prompt. Reports and manifests must use that narrower claim; a future capability
study would be required to prove provider enforcement.

## 5. Required rejection conditions

The runner must stop and preserve evidence if any of the following occurs:

- `message.content` is null or empty.
- `finish_reason=length`.
- `reasoning_content` is non-empty.
- JSON/schema validation fails or extra fields are present.
- `chunk_id` mismatch.
- Input or output token caps are exceeded.
- Pre-call spend estimate or actual provider cost exceeds the cap.
- Provider error, timeout, or malformed response.
- A third provider call would be required.
- Cleanup or evidence persistence fails.

No automatic fallback, retry beyond the two-call cap, or document splitting.

## 6. Evaluation dimensions

Semantic quality and evidence quality are reported separately:

- semantic mentions returned;
- resolved, ambiguous, not-found, and invalid-chunk counts;
- evidence resolution rate;
- exact span+type recall against Gold v2 revision 3;
- type accuracy on exact spans;
- evidence-invalid, duplicate, ambiguous, and out-of-scope candidate counts.

Gold v2 revision 3 remains unchanged and authoritative.

## 7. Postflight evidence

Each run must preserve raw provider responses, request IDs, model identity, input/output/reasoning token counts, provider-reported cost, latency, finish reason, structured-output validity, binder decisions, evaluated results, manifest, report, and `SHA256SUMS`.

## 8. Authorization boundary

This preflight is not an authorization. A new owner decision is required at
[`authorization-request-v2.md`](authorization-request-v2.md). The previous GPU-7
authorization is exhausted.
