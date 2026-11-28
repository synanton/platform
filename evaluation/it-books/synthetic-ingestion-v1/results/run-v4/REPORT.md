# Synthetic Ingestion v1 — run-v4

**Operation:** `5711541f-b724-4eef-bee8-15a7754d0610` (`SUCCEEDED`, outcome `PARTIAL`)
**Ingestion run:** `c6ea62f8-468d-3cf6-b185-3fb7b322ffc9`
**Source version:** `6937e6eb-0f26-570d-aed0-76b37c91cde1`
**Processing run:** `c07c1552-775a-3a00-9892-37c4186f60ed`
**Platform:** `e0c55a1c12ad337a85d81af2afc9235fc76b12ba`
**Content Extractor:** `c58a097c3a6bb0744b3ea929a5a8a5512375d72e`
**Strategy:** `semantic-benchmark`
**Images:** `run4-e0c55a1c12ad`

## Result: PARTIAL

- 14 generated chunks match 14 gold section paths.
- Book, Chapter 1, and Chapter 2 emitted as `HEADING` containers.
- Appendix A emitted once as `TABLE`; no duplicate SUBSECTION.
- No breadcrumb prefix or repeated heading.
- SCEP now supplies one canonical projection and 51 canonical ranges.
- Platform rejected the canonical evidence with `CANONICAL_ELEMENT_RANGE_INVALID`.
- Root cause: `extraction_source_version` is blank in the runtime payload; Platform requires a non-blank source version in the canonical identity.
- All document offsets remain `-1`.
- The approved Appendix A/B conditional table ranges were **not exercised** because canonical binding failed; they are recorded as `BLOCKED`, not `CONDITIONAL`.
- Book chunk is heading-only; the metadata preamble is absent.
- `schema_digest` remains empty (independent #32).

## Stage results

| Stage | Status |
|---|---|
| Preflight / source registration / extraction payload | PASS |
| Canonical evidence binding | FAIL |
| Structural parsing | PARTIAL |
| Semantic chunking | PARTIAL |
| Heading context / ordering / coverage | PASS |
| Table atomicity | PASS |
| Canonical offset comparison | FAIL |
| Conditional table comparison | BLOCKED |
| Metadata negatives | PARTIAL |
| Mention/resolution/relation/ontology/evidence/graph | NOT_RUN |
| Retrieval | CONDITIONAL |

## Comparison to run-v3

Run-v3 had no canonical projection or ranges and all offsets `-1`. Run-v4 confirms the Content Extractor now emits the projection/ranges, but exposes a new integration defect: Platform does not propagate a source version into the extraction request, so its canonical identity cannot be validated. Chunk structure remains 14/14 and table atomicity remains correct.

## Required follow-up

Open a separate defect for extraction source-version propagation: [#979](https://github.com/synanton/platform/issues/979). Do not fix it inside this run. Preserve this run as immutable evidence.

## Artifacts

`run-manifest.json`, `preflight.md`, `authorization.md`, `extraction-evidence.json`, `chunk-comparison.json`, `negative-assertions.json`, `stage-results.json`, API captures, raw captures, `SHA256SUMS`.
