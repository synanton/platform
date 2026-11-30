# GPT-6 Luna Occurrence-Complete Preflight — Gold v2 Revision 3

**Issue:** #1042 follow-up
**Status:** `AWAITING_8K_DURABLE_AUTHORIZATION`
**No inference, provider spend, GPU allocation, K8S operation, or V6-A/V6-B execution is authorized by this document.**

## 1. Pinned inputs

| Field | Pin |
|---|---|
| Gold dataset | `revision3/gold-v2-adjudicated.json` |
| Gold digest | `sha256:125d84bbbd8b42216d40aa93cfa2ce6b37c6fad3d92ff8b2bfd9a1515ee02916` |
| Gold revision | `3`, `ADJUDICATED` |
| Canonical digest | `sha256:7eb08310542e2a9988cad81e05b0fdb78b94d1d6e9ef660c4b17204492ad0834` |
| Prompt | `occurrence-enumeration/occurrence-prompt-v1.txt` |
| Prompt digest | `sha256:9532b18dde7254e45b60ce615ef84c16c2aa905a5d6be7b755d9bf863945bd72` |
| Model schema | `contracts/lexical-mentions-context-v1.schema.json` |
| Schema digest | `sha256:c339e91ff988075754ee159139e2194d118214078cb35c95673ae9037fe85475` |
| Binder | contextual binder at #1043 merge `2c33a871` |
| Evaluator | `layered-occurrence-v1` |
| Harness | `gold-v2-luna-runner-v1` occurrence mode |

## 2. Provider and model

| Field | Value |
|---|---|
| Provider | `opencode` |
| Model | `gpt-6-luna` |
| Canonical model ID | `openai/gpt-6-luna` |
| API | Responses |
| Base URL | `https://opencode.ai/inference/openai/v1` |
| Price | $0.10 input / $0.50 output per M tokens |
| Context / max output | 1,050,000 / 128,000 tokens |

## 3. Experiment configuration

| Field | Value |
|---|---|
| Experiment ID | `E2-GPU7-GPT6LUNA-CTX-V2` |
| Provider calls | Exactly 2 maximum: 1 structured-output probe + 1 lexical extraction |
| Input cap | 8,000 tokens per call |
| Output cap | 16,384 tokens per call; ceiling |
| Reasoning | `reasoning.effort = none`; exposed reasoning rejected |
| Structured output | Responses `text.format` strict JSON schema; schema-requested/response-validated only |
| Pre-call estimate | `$0.008992` per call; two calls `$0.017984` |
| Hard spend cap | **$0.25 total, including retries** |
| Fallback | None |
| Retries | No third call |
| Evaluation scope | Lexical only |
| Run directory | `revision3/model-runs/gpu7-gpt-6-luna-occurrence-v2-8k/` |

## 4. What changes versus the frozen Luna run

Only the model-facing prompt/contract changes:

- output unit is a textual occurrence, not a unique surface or concept;
- every occurrence in the bounded chunk is required;
- no surface-level deduplication;
- combined expression remains one occurrence; independent occurrence remains separate;
- verbatim `evidence_quote` remains required;
- deterministic contextual binder, schema, evaluator, and Gold rev3 are unchanged.

## 5. Metrics

- occurrence recall / candidate recall;
- additional-occurrence recall;
- type accuracy on returned/resolved mentions;
- evidence resolution;
- false positives;
- ambiguous/quote-not-found/text-not-in-quote counts.

## 6. Offline acceptance before authorization

- #1043 diagnosis and tests pass.
- Representative-only output remains a negative control; occurrence-complete output remains the positive control.
- The occurrence prompt digest is pinned.
- No provider calls in offline acceptance.

## 7. Authorization

A new durable owner authorization artifact is required. The prior Luna
authorization `AUTH-GPU7-GPT6LUNA-CTX-20261130T140652Z` is consumed and cannot
authorize this rerun.
