# Synthetic Ingestion v1 — run-v6a

**Operation:** `50f62621-a65b-4f35-8f64-d8556d50ff01` (`SUCCEEDED`, outcome `PARTIAL`)
**Ingestion run:** `f2a910fc-3b64-3dae-94f0-33e51e942d9a`
**Source version:** `6937e6eb-0f26-570d-aed0-76b37c91cde1`
**Processing run:** `c07c1552-775a-3a00-9892-37c4186f60ed`
**Platform:** `265748dbfb99d390555caa62373cbc9bb7952662`
**Content Extractor:** `c58a097c3a6bb0744b3ea929a5a8a5512375d72e`
**Strategy:** `semantic-benchmark`; provider `regex`
**Images:** `run6a-265748db`

## Result: FAILED — mention extraction blocked before provider execution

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
- Follow-up: #987.

## Interpretation

This is a preflight/environment prerequisite gap, not a canonical-evidence or mention-extraction regression. Run-v5 remains the canonical baseline. The next V6-A attempt requires an approved active-ontology strategy for the isolated `synthetic-ingestion` tenant.

## Artifacts

`run-manifest.json`, `preflight.md`, `authorization.md`, `extraction-evidence.json`, `chunk-comparison.json`, `negative-assertions.json`, `stage-results.json`, API/raw captures, `SHA256SUMS`.
