# INV-3 — Structural, Metadata, and Lexical Responsibility Split

**Question:** Which V6-A mention categories should be produced by document structure, metadata handling, or semantic mention extraction?<br>
**Status:** Complete. Current V6-A conflates three different producers.

## Artifacts examined

- Gold types and spans (`f12619bd…`)
- P1 structural contract and chunker output in run-v6a3
- `RegexExtractorAdapter` at Platform `6308462b`
- V6-A preflight and #984 scope

## Responsibility matrix

| Category | Gold examples | Natural producer | Current V6-A expectation | Assessment |
|---|---|---|---|---|
| Structural headings | Book, Chapter 1/2, Section 1.1–2.4, Appendix A/B | SCEP heading elements and section hierarchy | Regex mention extraction | Mismatch. Regex emits `Chapter`, `1.1`, `Appendix A` fragments, not complete structural mentions. |
| Metadata value | Alex Morgan | Document metadata plus source mention evidence | Regex mention extraction | Partly plausible, but type must be `Author`, not `Concept`. |
| Metadata label | Author, Edition, Document ID | Must not be a mention | Regex extraction | Regex leakage violates the negative assertion. |
| Lexical/domain concept | distributed system, node, message, message passing, RPC, consensus, replicated log, fault tolerance, leader election, log replication | Semantic mention extraction | Regex extraction | Regex can find some surfaces but not reliably with evidence and types. |
| Algorithm | Raft | Semantic mention extraction with typing | Regex extraction | Regex emits Raft only as `Concept`; cannot satisfy `Algorithm`. |
| Table terms | Appendix A terms | Table structure plus mention extraction | Chunk-level conditional table policy | Mention-span comparison is not covered by the chunk-range policy. |

## Findings

- The gold mixes structural, metadata, and lexical expectations in one mention list.
- Regex emits only `Concept`, `Identifier`, and `Metric`; it cannot produce Book, Chapter, Section, Author, or Algorithm types.
- Structural headings are already available from SCEP/SectionNode data. Requiring regex to reconstruct them duplicates structure and produces fragments.
- Metadata labels must remain forbidden mentions; regex metadata leakage is a genuine defect.
- Appendix A/B table mentions need a separate table-aware mention policy; the approved `CONDITIONAL_TABLE_REPRESENTATION` policy currently governs chunk ranges only.
- A mention can be structurally correct, metadata-derived, or semantically extracted. One acceptance score cannot fairly represent all three.

## Recommendation

Clarify the V6-A contract before changing the extractor:

1. Define which mention categories are produced by structural SCEP data.
2. Define which metadata values are mention targets and which labels are forbidden.
3. Require lexical/domain and Algorithm mentions from the semantic provider only.
4. Define table mention-span comparison separately from the conditional chunk-range policy.
5. Avoid duplicate producers for headings and metadata values.

Do not weaken negative assertions or gold. Any contract change requires owner approval and a new benchmark version or explicit V6-A acceptance clarification.

## Impact on V6-A acceptance

The current single scorecard is not a clean measure of semantic extraction. V6-A remains failed, but the failure should be interpreted by producer:
- structural extraction: passed elsewhere in the pipeline;
- metadata negative assertions: failed in regex;
- lexical/type extraction: failed in regex.

## Not changed

Gold, source, ontology, scoring, run artifacts, production code, and extractor implementation.
