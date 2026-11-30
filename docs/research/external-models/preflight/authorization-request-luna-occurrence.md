# Authorization Request — GPT-6 Luna Occurrence-Complete Experiment

**Status:** `AWAITING_8K_OWNER_DECISION`
**Preflight:** [`execution-preflight-luna-occurrence.md`](execution-preflight-luna-occurrence.md)
**No execution is authorized by this document.**

## Decision requested

Approve or deny one occurrence-complete GPT-6 Luna experiment against Gold v2 revision 3.

- Experiment: `E2-GPU7-GPT6LUNA-CTX-V2`
- Provider/model: `opencode` / `gpt-6-luna` (`openai/gpt-6-luna`)
- API: Responses
- Calls: 2 total — one structured-output probe + one lexical extraction
- Input/output: 8K / 16K per call
- Reasoning: effort `none`; exposed reasoning rejected
- Contract: occurrence-complete prompt + verbatim evidence quotes + deterministic binder
- Evaluation: lexical-only against Gold rev3; occurrence recall/type/evidence separate
- Hard spend cap: **$0.25 total, including retries**
- Fallback: none; no third call

**Owner decision:** `APPROVE` / `DENY` / `DEFER`

## Why a new authorization is required

The previous Luna authorization is consumed. This experiment changes the
model-facing prompt from surface-level extraction to occurrence-complete
enumeration; it must be evaluated as a new configuration.

## Explicit non-authorizations

- No Astra/Sol or other model.
- No GPU-5, fallback, third call, or broader extraction stage.
- No V6-A/V6-B execution, Gold mutation, or rewrite of frozen GLM/Luna results.
