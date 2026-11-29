# Gold v2 Revision 3 Adjudication Report

**Status:** ADJUDICATED baseline.

## Dataset

| Metric | Value |
|---|---|
| Revision | 3 |
| Digest | `sha256:125d84bbbd8b...` |
| Previous digest | `sha256:bf79beb50b65...` |
| Revision-2 ancestor | `sha256:97737d97385e...` |
| Occurrences | 70 |
| POSITIVE | 64 |
| OUT_OF_SCOPE | 6 |
| HUMAN_ADJUDICATED | 70 |

## Decision reconciliation

| Metric | Value |
|---|---:|
| New occurrences | 12 |
| Existing-occurrence overrides | 1 |
| Carried-forward occurrences | 57 |
| Decision-log entries | 13 |

13 decisions do **not** mean 13 newly added occurrences. Twelve decisions cover new candidates; one explicitly overrides the existing inner RPC occurrence.

## Policy resolution

- `Remote Procedure Call (RPC)` remains one positive full-span occurrence at `[1199,1226]`.
- The inner `RPC` at `[1222,1225]` is `OUT_OF_SCOPE`.
- Overlapping positive lexical occurrences: 0.

## Coverage

| Track | Occurrences | Covered chars | Coverage | Gaps |
|---|---:|---:|---:|---:|
| LEXICAL | 50 | 389 | 13.73% | 50 |
| METADATA | 6 | 146 | 5.15% | 7 |
| STRUCTURAL | 14 | 318 | 11.22% | 14 |

## Replay

| Metric | Value |
|---|---|
| Replay | **PASS** |
| Evaluation | **PASS** |
| EXACT_MATCH | 44 |
| OUT_OF_SCOPE | 6 |
| Checksums verified | True |

The replay producer is the deterministic seed inventory, not a model.

## Boundaries

This is a regression baseline, not exhaustive Gold v2 coverage. No inference, spend, GPU allocation, K8S operation, V6-A rerun, or V6-B execution occurred.
