# Authorization Request — GPU-7 Only, Gold v2 Revision 3

**Status:** `AWAITING_OWNER_DECISION`
**Preflight:** [`execution-preflight.md`](execution-preflight.md)
**No execution is authorized by this document.**

## Decision requested

Approve or deny the single GPU-7 hosted experiment below. GPU-5 is **not**
requested and is not authorized by this decision.

### GPU-5 local — `E1-GPU5-Q17`

**Status: NOT REQUESTED / NOT AUTHORIZED.** GPU-5 remains blocked pending a fresh
physical-device/occupancy window. No GPU-5 model load or inference is approved.

### GPU-7 hosted — `E2-GPU7-GLM53F`

- Provider/model: `opencode` / `glm-5.3-flash`
- Scope: 1 structured-output compatibility request + 1 lexical extraction request
- Input cap: 4,000 tokens/request
- Output cap: 4,096 tokens/request
- Hard spend cap: **$1.00 total external spend, including retries**
- Wall-clock cap: 15 minutes
- Fallback: none
- Request cap: 2 provider calls total; any retry counts toward the two-call cap
- No additional request, retry beyond two calls, or broader extraction stage
- Precondition: live catalog/price guard and capability probe pass

**Owner decision:** `APPROVE` / `DENY` / `DEFER`

## Approval conditions

If approved, execution must use the exact pins in the preflight, write immutable run
artifacts, stop on any listed condition, and publish a postflight report. The
higher $1.00 cap does not authorize additional requests, broader extraction stages,
retries beyond the two-call cap, or any model/provider fallback.

## Explicit non-authorizations

- No GPU-5 experiment of any kind.
- No GPU-7 fallback model or free-tier model.
- No structural or metadata model experiment.
- No inference beyond the two-call, 4K/4K request caps above.
