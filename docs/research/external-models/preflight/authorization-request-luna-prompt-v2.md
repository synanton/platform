# Authorization Request — GPT-6 Luna Prompt-v2 8K Experiment

**Status:** `AWAITING_OWNER_DECISION`
**Preflight:** [`execution-preflight-luna-prompt-v2.md`](execution-preflight-luna-prompt-v2.md)
**No execution is authorized by this document.**

## Decision requested

Approve or deny one prompt-v2 GPT-6 Luna experiment against Gold v2 revision 3.

- Experiment: `E2-GPU7-GPT6LUNA-CTX-V3`
- Provider/model: `opencode` / `gpt-6-luna` (`openai/gpt-6-luna`)
- API: Responses
- Calls: 2 total
- Input/output: 8K / 16K per call
- Reasoning effort: none; exposed reasoning rejected
- Prompt: occurrence-prompt-v2, full-token/exact-surface contract
- Policy: `gold-v2-exact-surface-v1`; binder/evaluator/Gold unchanged
- Spend cap: **$0.25 total**
- Fallback/retries: none

**Owner decision:** `APPROVE` / `DENY` / `DEFER`

## Why a new authorization is required

The prompt contract changed to exact surfaces, independent heading/body occurrences,
combined-expression boundaries, and stronger type discipline. The previous 8K
authorization is consumed.

## Explicit non-authorizations

- No Astra/Sol or other model.
- No GPU-5, fallback, third call, broader extraction stage, or limit increase.
- No V6-A/V6-B execution, Gold mutation, or frozen-run rewrite.
