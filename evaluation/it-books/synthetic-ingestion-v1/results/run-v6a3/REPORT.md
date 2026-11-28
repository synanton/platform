# Synthetic Ingestion v1 — run-v6a3

**Operation:** `1582429b-a059-400b-b41c-1f2ca1a1313a` (`SUCCEEDED`, outcome `PARTIAL`)
**Ingestion run:** `3e70ac62-78c8-399e-af64-ade073a87a56`
**Source version:** `6937e6eb-0f26-570d-aed0-76b37c91cde1`
**Processing run:** `c07c1552-775a-3a00-9892-37c4186f60ed`
**Platform:** `6308462b5b3ebf8805f31a80ccb755011d77163e`
**Content Extractor:** `c58a097c3a6bb0744b3ea929a5a8a5512375d72e`
**Strategy:** `semantic-benchmark`; provider `regex`
**Images:** `run6a3-6308462b`

## Result: FAILED — mention extraction/typing acceptance

V6-A executed end to end for the first time: the extraction consumer ran, selected `it-books`, and produced mention/type output. The acceptance criteria are not met.

- Canonical/chunk baseline: PASS (14/14, offsets, preamble, conditional table ranges).
- Ontology selection: PASS. Active IT Books release `7f627815-b9f8-43a0-8785-751188e7d944` has pinned digest `3a4a5edf876792ac92fa63494bd7181e4d8eb3826fb70e6fe4112d796be3831c`.
- Mention extraction: FAIL.
  - 85 mentions extracted.
  - 1 exact match / 17 overlap-matched against 25 gold mentions.
  - 68 false positives.
- Mention typing: FAIL.
  - 3 of 17 matched mentions typed correctly.
  - Extractor emitted only `Concept` and `Identifier`; gold expects Book, Author, Chapter, Section, Algorithm, and Concept.
- Negative mention assertions: FAIL.
  - `SPDX-License-Identifier` emitted as a mention.
  - `Author` label emitted as a mention.
- Relation extraction: 8 candidates, `NOT_EVALUATED`; no promotion or graph writes.
- Canonical resolution / ontology validation / evidence binding / graph: `NOT_RUN`.
- Provenance: PARTIAL — regex provider; `prompt_version=unknown`, schema version/digest absent.

## Interpretation

The integration path now works, but the deterministic regex reference is not sufficient for mention extraction or typing. V6-A is not passed; V6-B remains unauthorized. Run-v6a and run-v6a2 remain unchanged.

## Follow-up

[#992](https://github.com/synanton/platform/issues/992) tracks the mention extraction/typing acceptance failure.

## Artifacts

`run-manifest.json`, `preflight.md`, `authorization.md`, `extraction-evidence.json`, `mention-comparison.json`, `negative-assertions.json`, `chunk-comparison.json`, `mentions-extracted.csv`, `stage-results.json`, API/raw captures, `SHA256SUMS`.
