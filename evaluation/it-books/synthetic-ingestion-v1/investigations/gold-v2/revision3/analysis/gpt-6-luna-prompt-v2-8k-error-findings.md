# Luna V3 Error Attribution Findings

**Source:** frozen `gpu7-gpt-6-luna-prompt-v2-8k` run.
**Provider calls for this analysis:** 0.

## Summary

| Area | Count |
|---|---:|
| Additional-occurrence omissions | 13 |
| Unmatched resolved candidates | 51 |
| — overlapping Gold | 15 |
| — unannotated full tokens | 36 |
| Type errors | 3 |
| Evidence failures | 4 |
| — case mismatch | 3 |
| — repeated quote | 1 |

## 1. Occurrence omissions

Thirteen positive occurrences were not resolved exactly: 9 `node`, 1 `message`, 1 `RPC`,
and 2 `Consensus`. Most `node` misses are Gold singular substrings inside plural
`nodes`/`computing nodes`. Under the new exact-surface policy, the model correctly
returns `nodes`, while Gold revision 3 retains legacy `node` substring spans. This is
a Gold-version surface conflict, not a simple enumeration miss.

## 2. Unmatched resolved candidates

The 51 unmatched resolved candidates are unscored, not confirmed false positives:

- **15 overlap Gold occurrences** but are not exact spans (plural/inflected forms,
  combined-expression components, or expanded phrases).
- **36 are full-token unannotated candidates** (e.g., process, operation, response,
  system, service, sequence, entries, components). These may be valid lexical
  knowledge absent from the limited Gold inventory and are candidates for a future
  Gold expansion, not automatic additions.

## 3. Type errors

All three type errors are `leader election` and `log replication` occurrences typed
`Algorithm` by the model. Gold revision 3 labels them `Concept`. This is not a random
model error: prompt v2 explicitly instructs Algorithm for these examples. The prompt
and Gold policy conflict and must be resolved before another run.

## 4. Evidence failures

- **3 case mismatches**: target text is lowercase while the quote is capitalized
  (`consensus`, `information`, `agreement`).
- **1 repeated quote**: `on a value or decision` occurs more than once.

The binder behaved correctly. The prompt should require exact case consistency between
`text` and its quote; this is a prompt-contract fix, not a binder change.

## Hypothesis ranking

1. **Type-policy conflict** — prompt v2 examples contradict Gold rev3 labels for leader
   election/log replication. Must be resolved first.
2. **Gold surface legacy conflict** — rev3 singular-inside-plural spans cannot match the
   exact-surface prompt. A future Gold revision or an explicit overlap-scoring policy is
   required; do not rewrite rev3.
3. **Quote/target case consistency** — fix prompt contract offline.
4. **Unannotated candidates** — 36 full-token candidates may justify Gold expansion and
   should be adjudicated, not auto-added.

## Recommendation

Do not run another provider experiment until the type-policy and surface-policy
conflicts are resolved offline. Do not change Gold revision 3. Use the unmatched
candidates as candidate evidence for a future Gold revision, not as false positives.
