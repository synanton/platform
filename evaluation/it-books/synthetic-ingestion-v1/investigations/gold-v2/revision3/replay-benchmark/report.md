# Gold v2 Revision 3 Offline Benchmark Verification

**Gold revision:** 3
**Gold digest:** `sha256:125d84bbbd8b...`
**Candidate digest:** `sha256:bf79beb50b65...`
**Producer:** deterministic seed inventory; no model, no prompt, no inference.

## Scope comparison

| Scope | Status | Evaluation | Tracks | Deferred | Checksums | Identical runs |
|---|---|---|---|---|---|---|
| ALL_TRACKS | PASS | PASS | STRUCTURAL, METADATA, LEXICAL | none | True | True |
| LEXICAL_ONLY | PASS | PASS | LEXICAL | STRUCTURAL, METADATA | True | True |

## All-track results

| Track | Outcome | Exact matches | Wrong type | Evidence invalid | Duplicates | Out of scope |
|---|---|---:|---:|---:|---:|---:|
| LEXICAL | PASS | 44 | 0 | 0 | 0 | 6 |
| METADATA | PASS | 6 | 0 | 0 | 0 | 0 |
| STRUCTURAL | PASS | 14 | 0 | 0 | 0 | 0 |

## Provenance

- Producer kind: `DETERMINISTIC_RULE`
- Producer id: `gold-v2-seed-inventory-replay`
- Prompt provenance: `NONE`
- Evaluator: `layered-occurrence-v1`
- Harness: `gold-v2-replay-v2`

## Artifacts

- `all-tracks/` — two byte-identical all-track runs.
- `lexical-only/` — two byte-identical lexical-only runs.
- Each run has `raw-candidates.json`, `evaluated-results.json`, `manifest.json`, and `SHA256SUMS`.
- `replay-check.json` records scope, track summaries, digest, and checksum verification.

## Boundaries

The producer is a deterministic seed inventory, not a model. This verifies infrastructure and rev3 compatibility, not external-model quality. No inference, spend, GPU allocation, K8S operation, V6-A rerun, or V6-B execution occurred.
