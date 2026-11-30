# GPT-6 Luna Contextual Semantic Preflight — Gold v2 Revision 3

**Issue:** #1038
**Status:** `AWAITING_DURABLE_AUTHORIZATION`
**No inference, provider spend, GPU allocation, K8S operation, or V6-A/V6-B execution is authorized by this document.**

## 1. Pinned inputs

| Field | Pin |
|---|---|
| Gold dataset | `revision3/gold-v2-adjudicated.json` |
| Gold digest | `sha256:125d84bbbd8b42216d40aa93cfa2ce6b37c6fad3d92ff8b2bfd9a1515ee02916` |
| Gold revision | `3`, `ADJUDICATED` |
| Canonical digest | `sha256:7eb08310542e2a9988cad81e05b0fdb78b94d1d6e9ef660c4b17204492ad0834` |
| Prompt | `lexical-context-prompt-v1.txt` |
| Prompt digest | `sha256:561f885ef1212317d586f1823180061c4dc9a04c884be147008cfaa8b5cec002` |
| Model schema | `contracts/lexical-mentions-context-v1.schema.json` |
| Schema digest | `sha256:c339e91ff988075754ee159139e2194d118214078cb35c95673ae9037fe85475` |
| Binder | contextual binder from #1037, merge `6a5cd373` |
| Evaluator | `layered-occurrence-v1` |
| Harness | `gold-v2-luna-runner-v1` |

## 2. Provider and model

| Field | Value |
|---|---|
| Provider | `opencode` |
| Model | `gpt-6-luna` |
| Canonical model ID | `openai/gpt-6-luna` |
| API | Responses |
| Base URL | `https://opencode.ai/inference/openai/v1` |
| Catalog | 2026-11-29; listed, allowlisted, catalogued |
| Price | $0.10 input / $0.50 output per M tokens |
| Context / max output | 1,050,000 / 128,000 tokens |

Direct OpenAI API is not available with the current key; the OpenCode Responses path is
the pinned provider path.

## 3. Experiment configuration

| Field | Value |
|---|---|
| Experiment ID | `E2-GPU7-GPT6LUNA-CTX` |
| Provider calls | Exactly 2 maximum: 1 structured-output probe + 1 lexical extraction |
| Input cap | 4,000 tokens per call; pre-request UTF-8 upper bound + 128 |
| Output cap | 16,384 tokens per call; ceiling, not target |
| Reasoning | `reasoning.effort = none`; non-empty reasoning output rejected |
| Structured output | Responses `text.format` strict JSON schema; schema-requested/response-validated only |
| Pre-call estimate | `$0.008592` per call at pinned prices; two calls `$0.017184` |
| Hard spend cap | **$0.25 total, including retries** |
| Fallback | None |
| Retries | No third call |
| Evaluation scope | Lexical only |
| Run directory | `revision3/model-runs/gpu7-gpt-6-luna-context-v1/` |

## 4. Contract and evaluation

The model returns only `chunk_id`, `{text, type, confidence, evidence_quote}`. The
deterministic binder locates the verbatim quote, then the target inside it. It never
accepts model-authored offsets.

Semantic quality and evidence binding are reported separately:

- semantic mentions and type accuracy;
- resolved, ambiguous, quote-not-found, and text-not-in-quote counts;
- exact span+type recall against Gold rev3;
- evidence-invalid, duplicate, ambiguous, and out-of-scope candidate counts.

Gold v2 revision 3 remains unchanged. The frozen GLM run remains the comparison baseline.

## 5. Rejection conditions

Stop and preserve evidence on null/empty output, incomplete response, exposed reasoning,
schema failure, chunk mismatch, input/output cap overrun, spend overrun, provider error,
or a third call requirement. No automatic retry, fallback, or document split.

## 6. Authorization

This preflight is not authorization. A durable owner decision must be recorded in
`authorization-approval-luna.yaml` and verified on `main` before execution.
