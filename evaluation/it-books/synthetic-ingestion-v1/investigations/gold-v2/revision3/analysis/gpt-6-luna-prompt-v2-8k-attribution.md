# Semantic Run Offline Attribution

**Gold digest:** `sha256:125d84bbbd8b42216d40aa93cfa2ce6b37c6fad3d92ff8b2bfd9a1515ee02916`
**Run:** `evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/revision3/model-runs/gpu7-gpt-6-luna-prompt-v2-8k`
**Provider calls for this analysis:** 0

## Summary

| Metric | Value |
|---|---:|
| Lexical occurrences | 50 |
| Positive occurrences | 44 |
| Out-of-scope occurrences | 6 |
| Positive surface coverage | 1.000 |
| Resolved-correct rate on surfaces present | 0.636 |
| Positive occurrence recall | 0.636 |
| Returned mentions | 87 |
| Resolved mentions | 83 |
| Gold-matched resolved mentions | 32 |
| Positive Gold-matched resolved mentions | 31 |
| Out-of-scope Gold-matched resolved mentions | 1 |
| Unmatched resolved candidates (unscored) | 51 |
| Type accuracy on positive Gold-matched mentions | 0.903 |
| Type accuracy on all Gold-matched mentions | 0.906 |
| Additional-occurrence recall | 0.536 |

Positive surface coverage means the surface appears somewhere in model output; it is not occurrence recall. Resolved-correct rate on surfaces present excludes whole-surface omissions but still counts occurrence omissions. Type accuracy on positive Gold-matched mentions excludes out-of-scope Gold. Unmatched resolved candidates are unscored against the limited Gold inventory, not automatically false positives.

## Attribution

| Attribution | Count |
|---|---:|
| RESOLVED_CORRECT | 28 |
| RESOLVED_WRONG_TYPE | 3 |
| BINDER_AMBIGUOUS_CORRECT_TYPE | 0 |
| BINDER_AMBIGUOUS_WRONG_TYPE | 0 |
| MODEL_OMISSION | 0 |
| MODEL_OCCURRENCE_OMISSION | 13 |
| SURFACE_NOT_FOUND | 0 |
| SURFACE_VARIANT_NOT_BOUND | 0 |
| OUT_OF_SCOPE_GOLD | 6 |

## Attribution families

| Family | Count |
|---|---:|
| MODEL_OMISSION | 13 |
| OUT_OF_SCOPE | 6 |
| RESOLVED_CORRECT | 28 |
| TYPE_ERROR | 3 |

## Occurrence detail

| Surface | Gold type | Span | Gold status | Attribution | Family | Model types | Binder statuses |
|---|---|---|---|---|---|---|---|
| `distributed system` | Concept | 597–615 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Concept | RESOLVED |
| `distributed system` | Concept | 829–847 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Concept | RESOLVED |
| `node` | Concept | 659–663 | POSITIVE | MODEL_OCCURRENCE_OMISSION | MODEL_OMISSION | Concept | RESOLVED |
| `node` | Concept | 706–710 | POSITIVE | MODEL_OCCURRENCE_OMISSION | MODEL_OMISSION | Concept | RESOLVED |
| `node` | Concept | 777–781 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Concept | RESOLVED |
| `node` | Concept | 851–855 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Concept | RESOLVED |
| `node` | Concept | 986–990 | POSITIVE | MODEL_OCCURRENCE_OMISSION | MODEL_OMISSION | Concept | RESOLVED |
| `node` | Concept | 1052–1056 | POSITIVE | MODEL_OCCURRENCE_OMISSION | MODEL_OMISSION | Concept | RESOLVED |
| `node` | Concept | 1076–1080 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Concept | RESOLVED |
| `node` | Concept | 1108–1112 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Concept | RESOLVED |
| `node` | Concept | 1128–1132 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Concept | RESOLVED |
| `node` | Concept | 1537–1541 | POSITIVE | MODEL_OCCURRENCE_OMISSION | MODEL_OMISSION | Concept | RESOLVED |
| `node` | Concept | 1766–1770 | POSITIVE | MODEL_OCCURRENCE_OMISSION | MODEL_OMISSION | Concept | RESOLVED |
| `node` | Concept | 1874–1878 | POSITIVE | MODEL_OCCURRENCE_OMISSION | MODEL_OMISSION | Concept | RESOLVED |
| `node` | Concept | 1938–1942 | POSITIVE | MODEL_OCCURRENCE_OMISSION | MODEL_OMISSION | Concept | RESOLVED |
| `node` | Concept | 2384–2388 | POSITIVE | MODEL_OCCURRENCE_OMISSION | MODEL_OMISSION | Concept | RESOLVED |
| `node` | Concept | 2661–2665 | OUT_OF_SCOPE | OUT_OF_SCOPE_GOLD | OUT_OF_SCOPE | Concept | RESOLVED |
| `node` | Concept | 2682–2686 | OUT_OF_SCOPE | OUT_OF_SCOPE_GOLD | OUT_OF_SCOPE | Concept | RESOLVED |
| `node` | Concept | 2689–2693 | OUT_OF_SCOPE | OUT_OF_SCOPE_GOLD | OUT_OF_SCOPE | Concept | RESOLVED |
| `node` | Concept | 2711–2715 | OUT_OF_SCOPE | OUT_OF_SCOPE_GOLD | OUT_OF_SCOPE | Concept | RESOLVED |
| `message` | Concept | 933–940 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Concept | RESOLVED |
| `message` | Concept | 1089–1096 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Concept | RESOLVED |
| `message` | Concept | 1147–1154 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Concept | RESOLVED |
| `message` | Concept | 2671–2678 | OUT_OF_SCOPE | OUT_OF_SCOPE_GOLD | OUT_OF_SCOPE | Concept | RESOLVED |
| `message` | Concept | 2756–2763 | POSITIVE | MODEL_OCCURRENCE_OMISSION | MODEL_OMISSION | Concept | RESOLVED |
| `Message passing` | Concept | 993–1008 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Concept | RESOLVED |
| `RPC` | Concept | 1193–1196 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Concept | RESOLVED |
| `RPC` | Concept | 1222–1225 | OUT_OF_SCOPE | OUT_OF_SCOPE_GOLD | OUT_OF_SCOPE | Concept | RESOLVED |
| `RPC` | Concept | 1331–1334 | POSITIVE | MODEL_OCCURRENCE_OMISSION | MODEL_OMISSION | Concept | RESOLVED |
| `RPC` | Concept | 2394–2397 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Concept | RESOLVED |
| `Consensus` | Concept | 1477–1486 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Concept | RESOLVED, TEXT_NOT_IN_QUOTE |
| `Consensus` | Concept | 1489–1498 | POSITIVE | MODEL_OCCURRENCE_OMISSION | MODEL_OMISSION | Concept | RESOLVED, TEXT_NOT_IN_QUOTE |
| `Consensus` | Concept | 1573–1582 | POSITIVE | MODEL_OCCURRENCE_OMISSION | MODEL_OMISSION | Concept | RESOLVED, TEXT_NOT_IN_QUOTE |
| `Consensus` | Concept | 2426–2435 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Concept | RESOLVED, TEXT_NOT_IN_QUOTE |
| `Raft` | Algorithm | 1631–1635 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Algorithm | RESOLVED |
| `Raft` | Algorithm | 1638–1642 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Algorithm | RESOLVED |
| `Raft` | Algorithm | 1888–1892 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Algorithm | RESOLVED |
| `Raft` | Algorithm | 2475–2479 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Algorithm | RESOLVED |
| `leader election` | Concept | 1679–1694 | POSITIVE | RESOLVED_WRONG_TYPE | TYPE_ERROR | Algorithm | RESOLVED |
| `log replication` | Concept | 1699–1714 | POSITIVE | RESOLVED_WRONG_TYPE | TYPE_ERROR | Algorithm | RESOLVED |
| `log replication` | Concept | 1902–1917 | POSITIVE | RESOLVED_WRONG_TYPE | TYPE_ERROR | Algorithm | RESOLVED |
| `replicated log` | Concept | 1731–1745 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Concept | RESOLVED |
| `replicated log` | Concept | 1796–1810 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Concept | RESOLVED |
| `fault tolerance` | Concept | 2173–2188 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Concept | RESOLVED |
| `Remote Procedure Call (RPC)` | Concept | 1199–1226 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Concept | RESOLVED |
| `Fault tolerance` | Concept | 2018–2033 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Concept | RESOLVED |
| `Node` | Concept | 2306–2310 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Concept | RESOLVED |
| `Message` | Concept | 2344–2351 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Concept | RESOLVED |
| `Replicated log` | Concept | 2508–2522 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Concept | RESOLVED |
| `Fault tolerance` | Concept | 2571–2586 | POSITIVE | RESOLVED_CORRECT | RESOLVED_CORRECT | Concept | RESOLVED |

`BINDER_AMBIGUOUS_*` means the model supplied a matching surface/type but the binder correctly refused to guess among repeated occurrences. It is not automatically a semantic omission. `MODEL_OCCURRENCE_OMISSION` means the model returned one exact-surface mention that resolved elsewhere but did not return this occurrence. `SURFACE_VARIANT_NOT_BOUND` means the model returned a case variant (for example `Node` vs `node`) that did not match the exact Gold source surface, so the exact-text binder found different spans.

This analysis reads the frozen run package and Gold dataset only. It does not modify the run package and makes no provider calls.
