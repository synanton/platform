# Synthetic Ingestion v1 — run-v6a4

**Operation:** `c8ab29ba-158a-47b5-97f6-dc37e665d69f` (`SUCCEEDED`, outcome `PARTIAL`)
**Ingestion run:** `7b5ff8bd-e9fc-33e3-81c4-1fabdd6da2f4`
**Source version:** `6937e6eb-0f26-570d-aed0-76b37c91cde1`
**Processing run:** `c07c1552-775a-3a00-9892-37c4186f60ed`
**Platform:** `30a365608f07418e4df25ca13c712b99a41a0c70`
**Content Extractor:** `c58a097c3a6bb0744b3ea929a5a8a5512375d72e`
**Strategy:** `semantic-benchmark`; provider `regex`
**Images:** `run6a4-30a36560`

## Result: FAILED — lexical extraction completeness

This is a new immutable V6-A run under the #992 deterministic control decision. Historical run-v6a3 and all prior evidence remain unchanged.

- **Structural/chunk baseline: PASS** — 14/14 section paths, offsets, preamble and conditional table ranges.
- **Ontology selection: PASS** — active IT Books release `5bc62f8b-5cd9-44f7-a6be-9b31fec712fa` has pinned digest `3a4a5edf876792ac92fa63494bd7181e4d8eb3826fb70e6fe4112d796be3831c`; UUID differs from pinned release ID as documented deviation.
- **Metadata track: PASS** — Author metadata value matches `Alex Morgan`; metadata-label leakage **0**; negative mention assertions PASS.
- **Lexical extraction: FAIL** — **7/11** lexical gold mentions matched exact span+type (63.6%); **4 missed** (`Message passing`, `leader election`, `log replication`, `fault tolerance`); **0 type mismatches**; **62 total candidates** (53 Concept, 8 Identifier, 1 Algorithm), including heading/table fragments and numeric section identifiers.
- **Mention typing:** all 7 matched exact-span candidates had correct types (including `Raft` as `Algorithm`); typing cannot compensate for missing lexical recall.
- **Negative mention assertions:** `SPDX-License-Identifier` and `Author` absent — PASS.
- **Existing layered evaluator cross-check:** `v6a-layered-evaluator.json` — structural PASS, metadata PASS, provenance PASS, cross-track PASS, lexical FAIL (7/11 exact-span+type; 50 unclassified, 1 overlap-only, 4 evidence-invalid table-mapping candidates, 58 candidates after scope). Both the Factory compare report and the existing evaluator agree on 7/11 exact-span+type.
- **Provenance:** PASS by #992 contract — provider/engine/generation/source recorded; regex prompt/schema fields classified `NOT_APPLICABLE`; raw legacy fields preserved.
- **Relations/graph/resolution:** 5 relation candidates `NOT_EVALUATED`; canonical resolution, ontology validation, evidence binding, graph projection and retrieval `NOT_RUN`; graph writes 0.
- **Security:** capture disabled; synthetic fixture only; no model/hosted calls or production graph writes.

## Interpretation

The #992 deterministic defect fixes eliminated metadata leakage, comment/heading masking issues, line-boundary crossings, and wrong-type errors, and improved lexical exact-span+type recall versus the corrected V6-A3 baseline (2/11 to 7/11 for lexical gold). The deterministic control still does **not** satisfy the frozen lexical acceptance criteria because four plain lexical surfaces are not recovered and candidate noise remains.

V6-A therefore remains **FAILED** for this run. Do not change gold, tune to the fixture, or silently switch to a model; decide separately on a further deterministic rule increment or an explicitly authorized LLM reference. #992 remains open; V6-B remains unauthorized.

## Artifacts

`run-manifest.json`, `preflight.md`, `authorization.md`, `stage-results.json`, `chunk-comparison.json`, `mention-comparison.json`, `metadata-comparison.json`, `negative-assertions.json`, `extraction-evidence.json`, `v6a-layered-evaluator.json`, `chunks.csv`, `mentions-extracted.csv`, `runs.csv`, API/raw captures, `SHA256SUMS`.
