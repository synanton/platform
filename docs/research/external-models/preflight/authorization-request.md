# Authorization Request — First Gold v2 Revision 3 Model Experiments

**Status:** `AWAITING_OWNER_DECISION`
**Preflight:** [`execution-preflight.md`](execution-preflight.md)
**No execution is authorized by this document.**

## Decision requested

Approve or deny two separate, tightly capped lexical-only experiments. Approval of
one does not approve the other.

### A. GPU-5 local — `E1-GPU5-Q17`

- Model: `Qwen/Qwen3-1.7B` @ `70d244cc86ccca08cf5af4e1e306ecf908b1ad5e`
- Device: node2 RTX 4060 Ti, UUID `GPU-a004ce09-4df3-3098-a6dc-1d11175ecf30`
- Scope: lexical-only; 1 extraction request
- External spend: **$0**
- Wall-clock cap: 30 minutes including load and cleanup
- Fallback: none
- Blocking precondition: fresh physical-device/occupancy window

**Owner decision:** `APPROVE` / `DENY` / `DEFER`

### B. GPU-7 hosted — `E2-GPU7-GLM53F`

- Provider/model: `opencode` / `glm-5.3-flash`
- Scope: 1 structured-output compatibility request + 1 lexical extraction request
- Input cap: 4,000 tokens/request
- Output cap: 4,096 tokens/request
- Hard spend cap: **$0.02**
- Wall-clock cap: 15 minutes
- Fallback: none
- Precondition: live catalog/price guard and capability probe pass

**Owner decision:** `APPROVE` / `DENY` / `DEFER`

## Approval conditions

If approved, execution must use the exact pins in the preflight, write immutable run
artifacts, stop on any listed condition, and publish a postflight report. No
production provider switch, V6-A/V6-B run, model fallback, or additional spend is
authorized.

## Explicit non-authorizations

- No GPU-5 4B/8B or FP8 experiment.
- No GPU-7 fallback model or free-tier model.
- No structural or metadata model experiment.
- No inference beyond the request caps above.
