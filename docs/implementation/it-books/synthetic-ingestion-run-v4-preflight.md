# Synthetic Ingestion Run v4 Preflight

**Status:** Executed; run-v5 canonical evidence PASS (overall PARTIAL). #21 table policy approved.<br>
**Tracker:** [#974](https://github.com/synanton/platform/issues/974)<br>
**Parent:** [#936 — Synthetic Ingestion Benchmark v1](https://github.com/synanton/platform/issues/936)<br>
**Baseline:** Platform `main` at `e0c55a1c12ad337a85d81af2afc9235fc76b12ba`; Content Extractor `main` at `c58a097c3a6bb0744b3ea929a5a8a5512375d72e`; merged benchmark implementation #972 at `7af7ff98`<br>
**Current benchmark evidence:** immutable run-v3 under `evaluation/it-books/synthetic-ingestion-v1/results/run-v3/`

## Gate

Do not start run-v4 until all required upstream gates are merged and verified against a real fixture
payload:

- [x] `content_extractor` #33 — merged in PR #35 at `c58a097`; canonical projection, identity, and UTF-16 ranges verified with the actual fixture payload.
- [x] `content_extractor` #34 — merged in PR #35; metadata preamble included as non-semantic canonical content and verified on the actual fixture.
- [x] #33/#34 payload contracts verified directly from the actual fixture payload through Platform `CanonicalTextEvidence`.
- [x] `content_extractor` #21 table decision — Option A approved: preserve the current table representation and record Appendix A/B as `CONDITIONAL_TABLE_REPRESENTATION` differences.
- **#32 (`schema_digest`) — recorded as OPEN; independent and non-blocking.** Record its state in the run manifest; it is not a run-v4 gate.
- [x] Final run-v4 authorization recorded: Platform #974 comment `7240261182`; execution completed.

If any required gate is missing or inconsistent, stop before ingestion. Do not substitute source
bytes, reparse text, or synthesize evidence.

## Run result

Run-v4 was executed on the authorized baselines and recorded as `PARTIAL`.

- Operation: `5711541f-b724-4eef-bee8-15a7754d0610`
- Ingestion run: `c6ea62f8-468d-3cf6-b185-3fb7b322ffc9`
- Processing run: `c07c1552-775a-3a00-9892-37c4186f60ed`
- Artifacts: `evaluation/it-books/synthetic-ingestion-v1/results/run-v4/`
- 14/14 section paths, container headings, and atomic Appendix A table passed.
- SCEP supplied one canonical projection and 51 canonical ranges, but Platform rejected them with
  `CANONICAL_ELEMENT_RANGE_INVALID` because `extraction_source_version` is blank.
- All offsets remain `-1`. The approved Appendix A/B conditional table comparison is `BLOCKED`,
  not `CONDITIONAL`, because the expected conditional ranges were not observed.
- Book preamble is absent because canonical binding failed.
- Follow-up defect: [#979](https://github.com/synanton/platform/issues/979).

## Run-v5 result

Run-v5 was executed after the #979 fix and recorded as `PARTIAL` overall with the canonical-evidence
gate passing.

- Platform: `d56f4ef412e226762e9f5b930bf91221a7c656d9`
- Content Extractor: `c58a097c3a6bb0744b3ea929a5a8a5512375d72e`
- Operation: `274751d5-2bf1-4e8f-92db-3d6737eca05d`
- Ingestion run: `3d2cb525-0fcf-33ae-8515-4f034e4d26a4`
- Processing run: `c07c1552-775a-3a00-9892-37c4186f60ed`
- Artifacts: `evaluation/it-books/synthetic-ingestion-v1/results/run-v5/`
- Source version `6937e6eb-0f26-570d-aed0-76b37c91cde1` propagated into the extraction request.
- All 51 canonical ranges accepted; all 14 chunk offsets populated.
- Book container `[0,309)` includes the metadata/comments preamble.
- Appendix A `[2265,2593)` and Appendix B `[2594,2791)` match the approved conditional ranges.
- Non-table sections match gold; containers differ only by the allowed trailing LF.
- Downstream mention/resolution/relation/ontology/evidence/graph stages remain NOT_RUN;
  retrieval is CONDITIONAL.
- Run-v4 remains unchanged.

## Preflight checklist

### 1. Platform baseline

- [ ] Record current `main` SHA and confirm #972 is an ancestor.
- [ ] Confirm the opt-in `semantic-benchmark` strategy is active for this run.
- [ ] Confirm production retrieval defaults are unchanged.
- [ ] Confirm no production code change is included in the run PR.
- [ ] Confirm production extraction remains SCEP-only: no local Tika, PDFBox, Markdown parsing, or
      `DocumentStructureService` invocation.

### 2. Immutable inputs

- [ ] Verify the byte-identical frozen source under
      `evaluation/it-books/synthetic-ingestion-v1/source/`.
- [ ] Verify the frozen gold manifest and its checksums.
- [ ] Verify the pinned IT Books ontology release and checksum.
- [ ] Record source, gold, ontology, scoring, and denominator identities in the run manifest.
- [ ] Do not edit fixture, gold, ontology, scoring, or denominators.

### 3. Runtime identity

- [ ] Record Platform and Content Extractor image digests.
- [ ] Record deployment/configuration identities used by the isolated local-real-demo path.
- [ ] Confirm SCEP reachability through the production wiring.
- [ ] Confirm the run uses the existing isolated local-real-demo ingestion path, not a parallel
      runner or bypass.

### 4. Canonical evidence contract

For at least one real fixture payload, verify:

- [ ] Projection ID `canonical-text`, contract `synanton.canonical-text`, version `1`.
- [ ] Format `text/plain; charset=utf-8`, outcome `PROJECTION_OUTCOME_SUCCESS_LOSSLESS`.
- [ ] `sha256:<64 lowercase hex>` digest matches the inline canonical bytes.
- [ ] `canonical_text_id == ct-v1:<canonical_text_digest>`.
- [ ] UTF-8 decoding succeeds and identity encoding is `UTF-8`.
- [ ] Source document/digest/version and execution identity match the payload.
- [ ] Normalization profile/version are present and consistent across elements.
- [ ] NFC normalization, LF line endings, UTF-16 code-unit unit, and half-open bounds are valid.
- [ ] Metadata preamble is present only through producer-supplied canonical text/evidence.
- [ ] Missing, mixed, invalid, or out-of-bounds evidence fails closed.

### 4a. Approved conditional table representation

`content_extractor` #21 Option A is approved: preserve the current canonical table representation
and classify only the resulting Appendix A/B offset differences as
`CONDITIONAL_TABLE_REPRESENTATION`.

Current representation:

- TABLE text joins cells with ` | ` and rows with LF.
- Outer pipes and the separator row are excluded from TABLE element/canonical text.
- TABLE range remains authoritative under A3; TABLE_ROW/TABLE_CELL ranges stay nested inside it.

Measured on the merged fixture (Content Extractor `c58a097`, Platform `8adc516b`):

| Chunk | Emitted range | Gold range | Classification |
|---|---|---|---|
| Appendix A | `[2265,2593)` | `[2235,2635)` | `CONDITIONAL_TABLE_REPRESENTATION` |
| Appendix B | `[2594,2791)` | `[2636,2833)` | `CONDITIONAL_TABLE_REPRESENTATION` |
| Canonical length | `2791` | `2833` | 42-unit table representation difference |

Comparison rules:

- [ ] Only the table-related Appendix A/B offsets and the 42-unit canonical-length shift may be
      classified `CONDITIONAL`.
- [ ] All non-table section paths still require exact gold offset equality.
- [ ] Container chunks may differ only by the trailing LF (`WHITESPACE_ONLY`).
- [ ] Independently enforce identity consistency, digest, UTF-8, source identity, normalization,
      range bounds, TABLE ownership, nested row/cell ranges, section ordering, atomic table behavior,
      and metadata non-semantic checks.
- [ ] A failure in any independent check is `FAIL`, never `CONDITIONAL`. The conditional exception
      must not mask missing, invalid, discontiguous, out-of-bounds, or mis-owned evidence.
- [ ] `chunk-comparison.json` records observed and expected offsets, classification, and reason for
      Appendix A/B. `report.md` states the 42-character difference explicitly.
- [ ] If observed table offsets differ from the recorded conditional values, fail and investigate;
      do not generalize the exception.
- [ ] Do not modify gold or scoring. If table parity changes later, update this preflight before
      rerunning.

### 5. Run artifacts

Produce a new immutable result set under:

`evaluation/it-books/synthetic-ingestion-v1/results/run-v4/`

- [ ] `manifest.json` — source/gold/ontology/image/config identities and checksums.
- [ ] `report.md` — stage-by-stage report and run-v3 comparison.
- [ ] `stage-results.json` — explicit `PASS`, `PARTIAL`, `FAIL`, `NOT_RUN`, or `CONDITIONAL` with
      denominators and artifact references.
- [ ] `extraction-evidence.json` — canonical projection/range evidence captured from the run.
- [ ] `chunk-comparison.json` — 14/14 section-path coverage, container headings, atomic table
      behavior, and Appendix A/B `CONDITIONAL_TABLE_REPRESENTATION` records with observed and
      expected offsets.
- [ ] `negative-assertions.json` — metadata non-semantic checks and other prohibited inferences.
- [ ] `raw/` — raw stage captures needed for reproducibility.
- [ ] `SHA256SUMS` — checksums for every artifact.

### 6. Required comparison with run-v3

- [ ] Canonical offsets are populated from verified SCEP ranges, not `-1` fallbacks.
- [ ] Book-container range starts at canonical offset zero and includes the metadata preamble.
- [ ] 14/14 section paths and expected container headings are preserved.
- [ ] Non-table section offsets match gold exactly; container chunks differ only by the trailing LF.
- [ ] Appendix A remains one atomic TABLE chunk with no duplicate row/cell chunk.
- [ ] Appendix A/B offsets match the recorded conditional values and are classified
      `CONDITIONAL_TABLE_REPRESENTATION`; they are not reported as plain `PASS`.
- [ ] Metadata remains non-semantic and creates no mentions or relations.
- [ ] Downstream stages report explicit status with denominators: source evidence, mentions,
      typing, resolution, relations, ontology validation, and evidence binding.
- [ ] Retrieval remains `CONDITIONAL` unless the existing harness supports it.
- [ ] Graph projection remains disabled unless existing isolated authorization is explicitly
      available.

## Stop conditions

Stop and report rather than run if:

- #33 or #34 is not merged or its real payload contract is not verified;
- canonical identity, digest, source identity, normalization, or ranges are inconsistent;
- TABLE ownership, nested row/cell ranges, ordering, or atomic table behavior fails independently;
- Appendix A/B offsets differ from the recorded conditional values;
- any attempt is made to classify an evidence defect as `CONDITIONAL`;
- any step requires source-byte translation, text search, reparsing, min/max synthesis, or guessed
  evidence;
- the run would require editing the fixture, gold, ontology, scoring, or denominators;
- the run would require reviving deferred production source-span integration (#954) or bundling a
  production fix.

## Boundaries

- No production code, persistence schema, evidence-consumer, ontology, fixture, gold, baseline,
  scoring, or denominator changes in the run task.
- No graph writes, semantic-model/GPU load, or authorization expansion.
- Keep run-v3 immutable; run-v4 must be a new immutable result set.
- One coherent PR contains the manifest, artifacts, and report. Do not auto-merge.
