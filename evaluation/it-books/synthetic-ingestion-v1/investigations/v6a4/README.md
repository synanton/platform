# V6-A run-v6a4 lexical error analysis

**Baseline:** immutable `run-v6a4` (`evaluation/it-books/synthetic-ingestion-v1/results/run-v6a4/`, PR #1136)  
**Scope:** diagnosis and targeted deterministic defect fixes; **no new V6-A run** and **no change to run-v6a4**  
**Gold/source:** frozen #936 fixture and gold; no gold tuning, no sealed-set access  
**Status:** Analysis complete; 3 confirmed deterministic defects fixed with regression tests; 4 lexical misses and remaining noise classes require an explicitly approved next configuration before another run.

## Summary

Run-v6a4 remains the immutable V6-A baseline: structural, metadata, negative-assertion and provenance checks pass,
while the lexical track is **FAIL** at **7/11 exact-span+type** with **4 misses**, **0 type mismatches**, and **55
unmatched candidates** out of 62 emitted candidates. The existing `v6a_eval.py` cross-check agrees.

## Four missed lexical gold candidates

| Gold surface | Span | Observed behavior | Root cause | Classification |
|---|---:|---|---|---|
| `Message passing` | `[993, 1008)` | Candidate `Message` emitted at `[993, 1000)` only | Capitalized phrase pattern stops at the first capitalized token and does not consume the following lowercase token; no lexicon | Candidate generation / phrase boundary |
| `leader election` | `[1679, 1694)` | No candidate | Lowercase multiword noun phrase has no emphasis/capitalized/lexicon signal | Candidate generation gap |
| `log replication` | `[1699, 1714)` | No candidate | Lowercase multiword noun phrase has no emphasis/capitalized/lexicon signal | Candidate generation gap |
| `fault tolerance` | `[2173, 2188)` | `Fault tolerance` emitted at `[2018, 2033)` (emphasized first occurrence) but not the selected plain lowercase occurrence | No case-insensitive multiword term propagation/lexicon; selected-occurrence gold only keeps one span | Candidate generation / occurrence matching |

The first and fourth are confirmed extractor defects/limitations; the two lower-case multiword gaps cannot be fixed
reliably by adding fixture-specific strings. They need either a controlled lexical/ontology signal or structural context
in an approved next configuration.

## 55 unmatched candidates by category

| Category | Count | Explanation / examples |
|---|---:|---|
| `alternate_gold_surface_occurrence` | 16 | Additional occurrences/case variants of lexical gold surfaces not selected by the selected-occurrence gold (e.g. repeated `RPC`, `Consensus`, `Node`, `Message`, `Raft`, table/heading occurrences). These are candidate/gold-scope issues, not false knowledge. |
| `numeric_section_identifier` | 8 | Plain section numbers (`1.1`, `1.2`, … `2.4`) emitted as `Identifier` candidates from plain heading lines. Confirmed deterministic defect. |
| `subphrase_or_expansion_fragment` | 10 | Fragments such as `Remote Procedure`, `Procedure Call`, `Short Technical`, `Technical Primer`, `Fault`, and expanded phrase fragments from bold/table text. Confirmed deterministic expansion defect. |
| `structural_heading_or_title_fragment` | 12 | Plain title/heading fragments not masked by Markdown `#` rules (`Distributed Systems`, `Preface`, `Definition`, `Nodes`, `Communication`, `Acronym`, `Coordination`, `Reliability`, `Appendix B`, `Code Example`). Structural-context gap. |
| `table_header_or_description_fragment` | 7 | Table headers/descriptions scanned as prose (`Term`, `Short`, `Information`, `Agreement`, `Replicated`, `Fault`, `Continued`, `Compact Reference`). Structural table-policy gap. |
| `missed_gold_partial_candidate` | 1 | `Message` at `[993, 1000)` is a partial boundary candidate for missed `Message passing`. |
| `unsupported_generic_concept` | 1 | Generic `Replication` token not present in lexical gold. |

Detailed per-candidate evidence is in [data/unmatched-candidates.csv](data/unmatched-candidates.csv); machine-readable
summary is in [data/classification-summary.json](data/classification-summary.json); misses are in
[data/misses.csv](data/misses.csv).

## Confirmed deterministic defects and targeted fixes (no new run)

Implemented as generic extractor fixes, not fixture-specific terms:

1. **Emphasis spans no longer leak inner subphrases/tokens:** capitalized candidates contained inside an emphasized
   span are suppressed, while acronyms/full terms remain. This removes bold `Fault`/`Remote Procedure…` fragments.
2. **No adjacent capitalized subphrase expansion:** full capitalized phrase and eligible single tokens remain, but
   adjacent windows like `Short Technical`, `Technical Primer`, `Remote Procedure`, `Procedure Call` are not emitted.
3. **Bare decimal section numbers are not identifiers:** decimal identifier matching now requires an explicit `v`
   prefix (version-style); plain `1.1`/`2.1` section numbers are not emitted as `Identifier`.

Regression coverage: `java/extraction-engine/src/test/java/org/synanton/extraction/engine/regex/RegexExtractorAdapterTest.java`
plus fixture `java/extraction-engine/src/test/resources/fixtures/regex/v6a4-confirmed-defects.json` (covers emphasis
subphrase suppression, section-number suppression, metadata/comment/heading masking, line boundaries, stopwords,
emphasis concepts and `Algorithm` typing).

## Remaining limitations / decisions before another run

- **Plain lowercase multiword terms (`leader election`, `log replication`, `Message passing`, plain `fault tolerance`
  occurrence):** deterministic capitalization/emphasis rules cannot discover these with acceptable precision without a
  lexical/ontology signal or an explicitly approved semantic extractor. Do not hardcode fixture strings.
- **Plain canonical headings and table contents:** Markdown-only masking cannot distinguish them once the canonical
  text has no Markdown markers. The next configuration should pass structural line/heading/table context (or use the
  structural producer's exclusions) rather than heuristics that could suppress real prose.
- **Selected-occurrence gold vs alternate occurrences:** 16 candidates are repeated/case variants of lexical gold
  surfaces; the current selected-occurrence gold intentionally keeps one occurrence. Report alternate occurrences
  separately or use an adjudicated exhaustive inventory in a future protocol; do not call them semantic false positives.
- **Type behavior:** all 7 exact-span matches had correct types; fixing generation/boundaries is the priority, not typing.

## Proposed measurable acceptance thresholds for the next approved V6-A run

Freeze these **before** running and preserve run-v6a4 as baseline:

1. Structural/chunk track: 14/14 section paths, offsets and conditional table ranges **PASS**.
2. Metadata track: Author value exact; metadata-label leakage **0**; negative mention assertions **PASS**.
3. Lexical track: exact-span+type recall **11/11 (100%)**; exact-span+type mismatches **0**; negative metadata and
   boundary-crossing candidates **0**.
4. Noise ceilings: numeric section identifiers **0**; subphrase/expansion fragments **0**; plain heading/title
   fragments **0**; table header/description candidates **0**; unsupported non-gold concepts **0**.
5. Alternate occurrences of gold surfaces must be reported separately with their spans; they are not counted as
   semantic false positives unless an exhaustive adjudicated inventory says so.
6. Provenance: provider/engine/generation/source present; regex prompt/schema fields explicitly `NOT_APPLICABLE`;
   raw legacy fields preserved.
7. Scope: resolution/ontology validation/evidence binding/graph/retrieval `NOT_RUN`; relation candidates
   `NOT_EVALUATED`; capture disabled; no model/hosted call unless separately authorized; no gold/source/ontology change.
8. New immutable run directory and newly assigned run/operation IDs; historical run-v6a3 and run-v6a4 unchanged;
   `SHA256SUMS` verifies; independent evaluator reproduces the result.

If the deterministic control cannot meet the lexical threshold under an approved configuration, the next decision is a
separately authorized model reference with complete pinned identities, not silent tuning to gold. #992 remains open;
V6-B remains unauthorized.
