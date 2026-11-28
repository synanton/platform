# Synthetic Ingestion v1 — run-v5

**Operation:** `274751d5-2bf1-4e8f-92db-3d6737eca05d` (`SUCCEEDED`, outcome `PARTIAL`)
**Ingestion run:** `3d2cb525-0fcf-33ae-8515-4f034e4d26a4`
**Source version:** `6937e6eb-0f26-570d-aed0-76b37c91cde1`
**Processing run:** `c07c1552-775a-3a00-9892-37c4186f60ed`
**Platform:** `d56f4ef412e226762e9f5b930bf91221a7c656d9`
**Content Extractor:** `c58a097c3a6bb0744b3ea929a5a8a5512375d72e`
**Strategy:** `semantic-benchmark`
**Images:** `run5-d56f4ef4`

## Result: Canonical evidence PASS; overall run PARTIAL

The canonical-evidence gate passes. Remaining NOT_RUN stages are outside this run's enabled path.

- 14/14 gold section paths.
- Book, Chapter 1, and Chapter 2 emitted as `HEADING` containers.
- Appendix A emitted once as `TABLE`; no duplicate SUBSECTION.
- `extraction_source_version` is `6937e6eb-0f26-570d-aed0-76b37c91cde1` and matches the registered source version.
- All 51 canonical ranges were accepted; all 14 chunk offsets are populated.
- Book container `[0,309)` includes the metadata/comments preamble.
- Appendix A emitted `[2265,2593)` and Appendix B `[2594,2791)`, matching the approved conditional ranges.
- Non-table sections match gold; containers differ only by the allowed trailing LF.
- Mention/resolution/relation/ontology/evidence/graph stages remain NOT_RUN; retrieval CONDITIONAL.
- `schema_digest` remains empty (#32, independent).

## Stage results

| Stage | Status |
|---|---|
| Preflight / source registration / extraction payload | PASS |
| Source version propagation | PASS |
| Canonical evidence binding | PASS |
| Structural parsing / semantic chunking | PASS |
| Heading context / ordering / coverage / table atomicity | PASS |
| Canonical offset comparison | PASS |
| Conditional table comparison | CONDITIONAL |
| Metadata negatives | PARTIAL (chunk-level expected present; mention-level NOT_RUN) |
| Mention/resolution/relation/ontology/evidence/graph | NOT_RUN |
| Retrieval | CONDITIONAL |

## #979 verification

Runtime evidence confirms #979 is fixed:
- `extraction_source_version` is non-blank and matches `6937e6eb-0f26-570d-aed0-76b37c91cde1`.
- Platform accepts all 51 canonical ranges.
- Chunk offsets are populated and the A2 preamble is present.

Run-v5 is the runtime evidence required before closing #979.

## Comparison to run-v4

Run-v4 had the projection/ranges but all offsets `-1` because `extraction_source_version` was blank. Run-v5 propagates the registered source version, binds all ranges, and exercises the approved conditional table ranges. Run-v4 remains unchanged.

## Artifacts

`run-manifest.json`, `preflight.md`, `authorization.md`, `extraction-evidence.json`, `chunk-comparison.json`, `negative-assertions.json`, `stage-results.json`, API captures, raw captures, `SHA256SUMS`.
