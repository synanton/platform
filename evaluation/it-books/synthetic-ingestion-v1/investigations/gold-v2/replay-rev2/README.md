# Gold v2 Revision 2 Offline Replay

**Status:** PASS
**Gold dataset:** `gold-v2-adjudicated.json`
**Gold digest:** `sha256:97737d97385e7e337fd40ed5bce2319883134f684eabe043a773603bf0ced70b`
**Producer:** deterministic seed inventory, not a model.

This run replays the 44 lexical seed occurrences against the human-adjudicated revision 2. It records the exact Gold v2 digest in each run manifest and verifies byte-identical raw candidates, evaluated results, manifests, and checksums.

## Result

- Replay verification: `PASS`
- Evaluation outcome: `PASS`
- `EXACT_MATCH`: 39
- `OUT_OF_SCOPE`: 5
- Checksums: verified in both runs
- Raw/evaluated/manifest replay identity: byte-identical

## Boundaries

This is a deterministic seed-baseline replay, not a model benchmark. It does not establish exhaustive coverage. Structural and metadata tracks require independent adapters and expansion. No inference, spend, GPU allocation, K8S operation, V6-A rerun, or V6-B execution occurred.
