# Authorization Request — GPT-6 Luna Contextual Experiment

**Status:** `AWAITING_OWNER_DECISION`
**Preflight:** [`execution-preflight-luna.md`](execution-preflight-luna.md)
**No execution is authorized by this document.**

## Decision requested

Approve or deny one GPT-6 Luna contextual semantic experiment against Gold v2 revision 3.

- Experiment: `E2-GPU7-GPT6LUNA-CTX`
- Provider/model: `opencode` / `gpt-6-luna` (`openai/gpt-6-luna`)
- API: Responses
- Calls: 2 total — one structured-output probe + one lexical extraction
- Input/output: 4K / 16K per call
- Reasoning: effort `none`; exposed reasoning rejected
- Evidence: contextual verbatim quote + deterministic binder
- Evaluation: lexical-only against Gold rev3; semantic and evidence metrics separate
- Hard spend cap: **$0.25 total, including retries**
- Pre-call estimate: $0.017184 for two calls
- Fallback: none; no third call

**Owner decision:** `APPROVE` / `DENY` / `DEFER`

## Explicit non-authorizations

- No GPU-5, fallback model/provider, third call, or broader extraction stage.
- No V6-A/V6-B execution or production change.
