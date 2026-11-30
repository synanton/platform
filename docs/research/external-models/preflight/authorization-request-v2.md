# Authorization Request — GPU-7 Semantic-Only Experiment

**Status:** `AWAITING_OWNER_DECISION`
**Preflight:** [`execution-preflight-v2.md`](execution-preflight-v2.md)
**No execution is authorized by this document.**

## Decision requested

Approve or deny one GPU-7 semantic-only experiment against Gold v2 revision 3.
GPU-5 is not requested.

### GPU-7 — `E2-GPU7-GLM53F-SEM`

- Provider/model: `opencode` / `glm-5.3-flash`
- Calls: 2 total — one structured-output probe + one lexical extraction
- Input/output: 4K / 16K per call
- Exposed reasoning: disabled request; non-empty reasoning output rejected
- Structured output: schema requested via `response_format`; response validated; provider enforcement not proven
- Evidence: deterministic binder owns canonical UTF-16 spans
- Evaluation: lexical-only against Gold rev3; semantic and evidence metrics separate
- Hard spend cap: **$1.00 total, including retries**
- Pre-call estimate: $0.017584 for two calls
- Fallback: none
- Retries: no third call

**Owner decision:** `APPROVE` / `DENY` / `DEFER`

## Approval conditions

If approved, execution must use the exact pins in the preflight, write immutable
run artifacts, stop on any rejection condition, and publish postflight evidence.
The approval does not authorize GPU-5, a third call, broader extraction stages,
or any model/provider fallback.

## Explicit non-authorizations

- No GPU-5 experiment.
- No fallback model or provider.
- No structural, metadata, relation, or broader pipeline run.
- No V6-A/V6-B execution or production change.
