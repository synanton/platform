# Semantic Run Offline Attribution

**Gold digest:** `sha256:125d84bbbd8b42216d40aa93cfa2ce6b37c6fad3d92ff8b2bfd9a1515ee02916`
**Run:** `evaluation/it-books/synthetic-ingestion-v1/investigations/gold-v2/revision3/model-runs/gpu7-glm-5.3-flash-semantic-v1`
**Provider calls for this analysis:** 0

## Summary

| Metric | Value |
|---|---:|
| Lexical occurrences | 50 |
| Positive occurrences | 44 |
| Out-of-scope occurrences | 6 |
| Surface coverage | 0.841 |
| Type accuracy on covered surfaces | 0.865 |
| Resolved-correct rate | 0.000 |

## Attribution

| Attribution | Count |
|---|---:|
| RESOLVED_CORRECT | 0 |
| RESOLVED_WRONG_TYPE | 1 |
| BINDER_AMBIGUOUS_CORRECT_TYPE | 32 |
| BINDER_AMBIGUOUS_WRONG_TYPE | 0 |
| MODEL_OMISSION | 7 |
| SURFACE_NOT_FOUND | 0 |
| SURFACE_VARIANT_NOT_BOUND | 4 |
| OUT_OF_SCOPE_GOLD | 6 |

## Attribution families

| Family | Count |
|---|---:|
| BINDER_AMBIGUITY | 32 |
| MODEL_OMISSION | 7 |
| OUT_OF_SCOPE | 6 |
| SURFACE_VARIANT | 4 |
| TYPE_ERROR | 1 |

## Occurrence detail

| Surface | Gold type | Span | Gold status | Attribution | Family | Model types | Binder statuses |
|---|---|---|---|---|---|---|---|
| `distributed system` | Concept | 597–615 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |
| `distributed system` | Concept | 829–847 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |
| `node` | Concept | 659–663 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |
| `node` | Concept | 706–710 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |
| `node` | Concept | 777–781 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |
| `node` | Concept | 851–855 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |
| `node` | Concept | 986–990 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |
| `node` | Concept | 1052–1056 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |
| `node` | Concept | 1076–1080 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |
| `node` | Concept | 1108–1112 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |
| `node` | Concept | 1128–1132 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |
| `node` | Concept | 1537–1541 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |
| `node` | Concept | 1766–1770 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |
| `node` | Concept | 1874–1878 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |
| `node` | Concept | 1938–1942 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |
| `node` | Concept | 2384–2388 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |
| `node` | Concept | 2661–2665 | OUT_OF_SCOPE | OUT_OF_SCOPE_GOLD | OUT_OF_SCOPE | Concept | AMBIGUOUS |
| `node` | Concept | 2682–2686 | OUT_OF_SCOPE | OUT_OF_SCOPE_GOLD | OUT_OF_SCOPE | Concept | AMBIGUOUS |
| `node` | Concept | 2689–2693 | OUT_OF_SCOPE | OUT_OF_SCOPE_GOLD | OUT_OF_SCOPE | Concept | AMBIGUOUS |
| `node` | Concept | 2711–2715 | OUT_OF_SCOPE | OUT_OF_SCOPE_GOLD | OUT_OF_SCOPE | Concept | AMBIGUOUS |
| `message` | Concept | 933–940 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |
| `message` | Concept | 1089–1096 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |
| `message` | Concept | 1147–1154 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |
| `message` | Concept | 2671–2678 | OUT_OF_SCOPE | OUT_OF_SCOPE_GOLD | OUT_OF_SCOPE | Concept | AMBIGUOUS |
| `message` | Concept | 2756–2763 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |
| `Message passing` | Concept | 993–1008 | POSITIVE | MODEL_OMISSION | MODEL_OMISSION | — | — |
| `RPC` | Concept | 1193–1196 | POSITIVE | MODEL_OMISSION | MODEL_OMISSION | — | — |
| `RPC` | Concept | 1222–1225 | OUT_OF_SCOPE | OUT_OF_SCOPE_GOLD | OUT_OF_SCOPE | — | — |
| `RPC` | Concept | 1331–1334 | POSITIVE | MODEL_OMISSION | MODEL_OMISSION | — | — |
| `RPC` | Concept | 2394–2397 | POSITIVE | MODEL_OMISSION | MODEL_OMISSION | — | — |
| `Consensus` | Concept | 1477–1486 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |
| `Consensus` | Concept | 1489–1498 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |
| `Consensus` | Concept | 1573–1582 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |
| `Consensus` | Concept | 2426–2435 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |
| `Raft` | Algorithm | 1631–1635 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Algorithm | AMBIGUOUS |
| `Raft` | Algorithm | 1638–1642 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Algorithm | AMBIGUOUS |
| `Raft` | Algorithm | 1888–1892 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Algorithm | AMBIGUOUS |
| `Raft` | Algorithm | 2475–2479 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Algorithm | AMBIGUOUS |
| `leader election` | Concept | 1679–1694 | POSITIVE | MODEL_OMISSION | MODEL_OMISSION | — | — |
| `log replication` | Concept | 1699–1714 | POSITIVE | MODEL_OMISSION | MODEL_OMISSION | — | — |
| `log replication` | Concept | 1902–1917 | POSITIVE | MODEL_OMISSION | MODEL_OMISSION | — | — |
| `replicated log` | Concept | 1731–1745 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |
| `replicated log` | Concept | 1796–1810 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |
| `fault tolerance` | Concept | 2173–2188 | POSITIVE | SURFACE_VARIANT_NOT_BOUND | SURFACE_VARIANT | Concept | AMBIGUOUS |
| `Remote Procedure Call (RPC)` | Concept | 1199–1226 | POSITIVE | RESOLVED_WRONG_TYPE | TYPE_ERROR | Algorithm | RESOLVED |
| `Fault tolerance` | Concept | 2018–2033 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |
| `Node` | Concept | 2306–2310 | POSITIVE | SURFACE_VARIANT_NOT_BOUND | SURFACE_VARIANT | Concept | AMBIGUOUS |
| `Message` | Concept | 2344–2351 | POSITIVE | SURFACE_VARIANT_NOT_BOUND | SURFACE_VARIANT | Concept | AMBIGUOUS |
| `Replicated log` | Concept | 2508–2522 | POSITIVE | SURFACE_VARIANT_NOT_BOUND | SURFACE_VARIANT | Concept | AMBIGUOUS |
| `Fault tolerance` | Concept | 2571–2586 | POSITIVE | BINDER_AMBIGUOUS_CORRECT_TYPE | BINDER_AMBIGUITY | Concept | AMBIGUOUS |

`BINDER_AMBIGUOUS_*` means the model supplied a matching surface/type but the binder correctly refused to guess among repeated occurrences. It is not automatically a semantic omission. `SURFACE_VARIANT_NOT_BOUND` means the model returned a case variant (for example `Node` vs `node`) that did not match the exact Gold source surface, so the exact-text binder found different spans.

This analysis reads the frozen run package and Gold dataset only. It does not modify the run package and makes no provider calls.
