# V6-A mention/typing contract decision and next reference baseline

**Issue:** #992
**Status:** Decision record for the next bounded V6-A attempt; no new V6-A run has been executed by this change.
**Date:** 2026-12-20
**Frozen inputs:** #936 fixture source `db4f2e99...` and gold manifest `f12619bd...` (unchanged)
**Baseline evidence:** `evaluation/it-books/synthetic-ingestion-v1/investigations/v6a3/` and V6-A3 failure artifacts.

**Execution update (2026-12-20):** the new immutable run was executed as
`evaluation/it-books/synthetic-ingestion-v1/results/run-v6a4/` (`REPORT.md`, `run-manifest.json`).
Result: **V6-A still FAILED** — structural PASS, metadata/negative-assertion PASS, provenance PASS by
contract, lexical **7/11 exact-span+type** (4 plain lexical surfaces missed; 0 type mismatches; extra candidates
remain). The frozen source/gold/ontology and historical run-v6a3 evidence are unchanged. Do not silently switch
providers or tune to gold; #992 remains open.

**Lexical error analysis (2026-12-20):** run-v6a4 misses/candidate-noise classification and proposed next-run thresholds are in
`evaluation/it-books/synthetic-ingestion-v1/investigations/v6a4/README.md`. Confirmed generic extraction defects were fixed with
regression fixtures; no new V6-A run was executed by that follow-up.

**Next-run configuration (prepared, not authorized):** `evaluation/it-books/synthetic-ingestion-v1/configs/v6a-next/`
(`run-config-v1.json`, `extraction-profile-v1.json`, `acceptance-v1.json`), with extractor commit frozen at
`6013cfd5`; `PREPARED_NOT_AUTHORIZED` — no new V6-A run has been executed. See
`docs/implementation/it-books/v6a-next-run-configuration.md`.

## Decision

1. **Split mention production by responsibility instead of scoring one mixed regex contract.**
   - **Structural track:** Book/Chapter/Section/Appendix headings and hierarchy come from the existing P1
     `DocumentStructure`/SCEP evidence. A lexical extractor must not re-create structural headings as candidates.
   - **Metadata track:** the Author value is document metadata; metadata labels (`Author`, `Edition`,
     `Document ID`, `SPDX-License-Identifier`, comment/header labels) are forbidden lexical mentions.
   - **Lexical track:** domain concepts and algorithms (including `Algorithm` type) are the semantic extraction
     target, evaluated against the frozen gold's lexical expectations using exact span + type as the primary
     criterion and overlap only as a diagnostic.
   - `v6a_eval.py` already has separate structural, metadata, lexical, provenance and cross-track evaluators;
     this decision makes the producer responsibility explicit for the next run and prevents tuning regex to a
     mixed structural/metadata/lexical denominator.

2. **Select the deterministic `RegexExtractorAdapter` control for the next V6-A attempt.**
   - No LLM model, prompt, hosted provider or GPU execution is authorized by this decision.
   - First make deterministic defects fail closed: mask HTML comments, Markdown headings and Markdown metadata
     label lines before lexical collection; never cross line boundaries in phrase/quoted patterns; suppress
     stopword tokens/phrases and emphasis markup leakage; recognize emphasized terms and explicit
     `"X is a ... algorithm"` definitions as candidate `Concept`/`Algorithm` mentions; require exact offsets.
   - A separately authorized LLM reference remains a distinct future experiment requiring pinned model id,
     prompt/schema/runtime identities, provider authorization and a fresh immutable run. Do not switch provider
     silently after the deterministic run.

3. **Freeze the next run configuration and acceptance criteria below.** The deterministic implementation is a
   control/baseline, not a claim that V6-A now passes; a newly recorded immutable V6-A run must produce the
   evidence.

## Next run configuration (frozen for the attempt)

| Item | Pin |
|---|---|
| Fixture / source | #936 `synthetic-ingestion-v1`; source SHA `db4f2e992df82deb62578b0245eed4e99c04cb6bc16c88674820fbcb73add063` |
| Gold | `evaluation/it-books/synthetic-ingestion-v1/gold/manifest.json`; SHA `f12619bd00056e7e996c776f288c2c814840dae31549936e9cbb61b41f04411b` |
| Ontology | IT Books `it-books`, release `47fe38f8-9f72-481b-826a-6c5b12a6027a`, digest `3a4a5edf...` |
| Chunking | existing `semantic-benchmark` path; structural baseline unchanged |
| Extractor | deterministic `EXTRACTION_PROVIDER=regex` (`RegexExtractorAdapter`, with producer-split defect fixes) |
| Disabled | canonical resolution, ontology validation, evidence binding, graph construction, retrieval; relation candidates `NOT_EVALUATED`; capture disabled |
| Provenance | regex prompt/schema/fields explicitly `NOT_APPLICABLE`; provider/config/source/generation identity recorded; no fabricated model identity |
| Output | new immutable run directory + `SHA256SUMS`; no edits to frozen source/gold/ontology/historical runs |

## Acceptance criteria for the next V6-A evidence

1. **Structural:** existing 14/14 gold chunk/section paths, heading levels, reading order and canonical offsets
   remain PASS (no regression).
2. **Metadata:** Author metadata value matches gold; metadata-label leakage count is **0**; negative metadata
   assertions (`SPDX-License-Identifier`, `Author`) pass at mention level.
3. **Lexical:** evaluate the frozen lexical gold set separately (Concept/Algorithm) under
   `SELECTED_OCCURRENCE` semantics; report exact-span, exact-span+type, wrong-type, overlap-only, evidence-invalid,
   duplicate and unmatched counts. Primary acceptance is exact span + correct type for the full lexical gold
   set; overlap is diagnostic only. Do not pad with structural/metadata types.
4. **Provenance:** complete provider/engine/config/source/generation record; deterministic regex fields marked
   `NOT_APPLICABLE`; no unknown prompt/model claims.
5. **Failure preservation:** all candidates, quarantines, omissions and errors remain in the immutable report;
   no retry/repair or gold changes.
6. **Boundaries:** canonical resolution, ontology admission, evidence binding, graph and retrieval remain
   `NOT_RUN`; relation candidates remain `NOT_EVALUATED`; V6-B remains unauthorized.

## Deterministic defect fixes in this increment

`java/extraction-engine/src/main/java/org/synanton/extraction/engine/regex/RegexExtractorAdapter.java` now:

- masks HTML comments, Markdown headings and Markdown metadata-label lines without changing source offsets;
- prevents capitalized/quoted phrase matches from crossing line boundaries;
- filters stopwords in phrase and token candidates;
- recognizes Markdown emphasis terms (`**...**`/`__...__`) and parenthetical acronyms as lexical candidates;
- classifies explicit `"X is a ... algorithm"` definitions as `Algorithm`;
- retains deterministic provider provenance and emits candidates only (no resolution, admission or graph write).

Regression coverage is in `java/extraction-engine/src/test/java/org/synanton/extraction/engine/regex/RegexExtractorAdapterTest.java`.
These changes establish a cleaner deterministic control; they do not replace the required new V6-A run or prove
the full lexical acceptance criteria, and they do not authorize a model run or V6-B.
