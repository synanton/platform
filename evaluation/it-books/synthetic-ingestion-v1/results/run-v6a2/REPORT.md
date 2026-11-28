# Synthetic Ingestion v1 — run-v6a2

**Operation:** `c3958c1f-7d93-45e5-83a8-ab6bb109d3a2` (`SUCCEEDED`, outcome `PARTIAL`)
**Ingestion run:** `1fdb0b91-8a5f-3780-b63f-6eab60833211`
**Source version:** `6937e6eb-0f26-570d-aed0-76b37c91cde1`
**Processing run:** `c07c1552-775a-3a00-9892-37c4186f60ed`
**Platform:** `265748dbfb99d390555caa62373cbc9bb7952662`
**Content Extractor:** `c58a097c3a6bb0744b3ea929a5a8a5512375d72e`
**Strategy:** `semantic-benchmark`; provider `regex`
**Images:** `run6a-265748db`

## Result: FAILED — mention extraction blocked by ontology selection

- Canonical/chunk baseline: PASS.
  - 14/14 section paths; 3 HEADING containers; 1 atomic TABLE.
  - All offsets populated; book preamble present; Appendix A/B conditional ranges match.
- Mention extraction: FAIL.
  - Extraction consumer error: `No active ontology release for tenant synthetic-ingestion`.
  - `extraction_status=EXTRACTION_FAILED`; `extraction_results` rows `0`.
  - No mentions or types were produced.
- Mention typing: NOT_RUN.
- Canonical resolution: NOT_RUN.
- Relation extraction: NOT_EVALUATED; no candidates, no promotion, no graph writes.
- Ontology validation / evidence binding / graph: NOT_RUN.
- Follow-up: #987 and #989.

## Interpretation

The IT Books schema was activated and its digest matches the pinned release. The remaining blocker is ontology selection: the extraction resolver requests the default `supply-chain` ontology, not `it-books`. This is a preflight/integration gap, not a canonical-evidence regression. Run-v5 remains the canonical baseline.

## Artifacts

`run-manifest.json`, `preflight.md`, `authorization.md`, `extraction-evidence.json`, `chunk-comparison.json`, `negative-assertions.json`, `stage-results.json`, API/raw captures, `SHA256SUMS`.
