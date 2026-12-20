# V6-A next-run configuration (prepared, not authorized)

**Status:** Prepared for owner review; **no new V6-A run has been executed**.  
**Issue:** #992  
**Extractor commit frozen:** `6013cfd5670518b7156df28a249eca40be85e68f`  
**Configuration artifacts:**
- `evaluation/it-books/synthetic-ingestion-v1/configs/v6a-next/run-config-v1.json`
- `evaluation/it-books/synthetic-ingestion-v1/configs/v6a-next/extraction-profile-v1.json`
- `evaluation/it-books/synthetic-ingestion-v1/configs/v6a-next/acceptance-v1.json`
- Threshold authority: `evaluation/it-books/synthetic-ingestion-v1/investigations/v6a4/README.md`

## What is frozen

- Frozen #936 source/gold/canonical-text hashes and IT Books ontology pins.
- Deterministic `RegexExtractorAdapter` implementation commit `6013cfd5`, with legacy defaults unchanged unless
  `EXTRACTION_LEXICAL_PROFILE_PATH` is configured.
- Versioned extraction profile `v6a-next-deterministic-v1` revision 1 (flags and file digest in run-config).
- Input corpus, chunking strategy, provider, tenant, ontology selection, disabled resolution/graph/capture,
  and evaluation contract/thresholds.
- Preservation rule: do not change gold, source, ontology, historical run-v6a3, or baseline run-v6a4.

## Limitations addressed by the profile

| Documented limitation | Configured treatment |
|---|---|
| Lowercase lexical phrases | `sentence_subject_phrases`, `cue_coordinated_phrases`, and `propagate_emphasis_terms` provide explicit deterministic candidate-generation signals without reading gold. |
| Structural line masking | `ExtractionConsumer` attaches heading-line `TextMask` ranges from `ChunkRow.heading`; profile masks heading/title lines while preserving offsets. |
| Table masking | `ExtractionConsumer` attaches `TABLE` `TextMask` ranges for table chunks; profile masks table chunks before lexical candidate collection. |
| Selected-occurrence accounting | Multiword emphasized terms propagate case-insensitively to other occurrences; alternate occurrences are counted/reported separately, not hidden as semantic false positives. |

## Acceptance contract

`acceptance-v1.json` makes the `investigations/v6a4/README.md` thresholds explicit and machine-readable: structural
14/14 PASS; metadata/negative assertions PASS with zero leakage; lexical exact-span+type 11/11, zero type mismatches,
zero boundary crossing, zero numeric-section/subphrase/heading/table/unsupported-generic candidates; provenance
PASS by contract; resolution/ontology/evidence/graph/retrieval NOT_RUN; relation candidates NOT_EVALUATED; capture
disabled; new immutable run identity required.

## Approval / execution gate

`run-config-v1.json` is marked `PREPARED_NOT_AUTHORIZED`, with execution allowed=false. Before any execution, an
owner must approve the exact frozen config/profile/acceptance digests and extractor commit, assign a new immutable
run ID distinct from run-v6a3/run-v6a4, build/pin the image digest from the frozen commit, use a fresh isolated data
root, and record failure/accuracy evidence. V6-B, model execution, relation promotion, graph writes, and capture
remain on hold.
