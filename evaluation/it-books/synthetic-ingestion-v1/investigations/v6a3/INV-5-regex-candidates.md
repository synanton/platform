# INV-5 — Regex Candidate and Type Diagnosis

**Question:** Which of the 85 regex candidates are implementation defects, inherent regex limitations, or valid but unannotated mentions?<br>
**Status:** Complete. Regex noise is real, but it is not a reliable semantic extractor for the full V6-A contract.

## Artifacts examined

- `results/run-v6a3/raw/extraction-results-json.txt`
- `results/run-v6a3/mention-comparison.json`
- `data/extracted-candidate-classification.csv`
- `java/extraction-engine/src/main/java/org/synanton/extraction/engine/regex/RegexExtractorAdapter.java` at Platform `6308462b`
- `LlmProvenance.NONE`

## Corrected candidate classification

| Category | Count | Meaning |
|---|---:|---|
| Exact span + type | 2 | RPC, Consensus |
| Exact span, wrong type | 2 | Alex Morgan (Concept vs Author), Raft (Concept vs Algorithm) |
| Valid unannotated gold-surface occurrence | 13 | Repeated body/table occurrences not annotated in gold |
| Metadata leakage | 7 | Author, Edition, Document ID, SPDX, CC0-1, Source, Version |
| Boundary crossing | 9 | Phrases containing paragraph/line separators, e.g. `Preface\n\nThis` |
| Heading fragment | 13 | `Chapter`, `Nodes`, `Definition`, `Appendix A`, etc. |
| Identifier/metric as mention | 9 | `1.0`, `1.1`, `2.4`, etc. |
| Stopword | 9 | `The`, `It`, `In`, `An` |
| Title fragment | 6 | `A Short`, `Short Technical`, `Technical Primer`, etc. |
| Phrase fragment | 4 | `Remote Procedure`, `Procedure Call` |
| Unmapped table prefix | 4 | Appendix A heading candidates outside the TABLE chunk range |
| Other candidate | 7 | `Remote Procedure Call`, `Replication`, `Information`, `Agreement`, etc. |

The full per-candidate classification is in `data/extracted-candidate-classification.csv`.

## Implementation behavior

`RegexExtractorAdapter` explains the pattern:

- It recognizes identifiers, metrics, quoted phrases, and capitalized terms.
- Capitalized phrases generate the full phrase, adjacent two-word combinations, and individual tokens.
- Its whitespace pattern permits matches across line breaks.
- Stopword filtering applies to selected single-token candidates, not all generated phrases.
- It emits only `Concept`, `Identifier`, and `Metric`.

This produces genuine defects (metadata leakage, boundary crossing, heading/title/phrase fragments, stopwords, identifiers as mentions) and inherent limitations (no Book, Chapter, Section, Author, or Algorithm type support).

## Genuine defects versus limitations

**Implementation defects / quality bugs:**
- metadata labels/comments emitted as mentions;
- matches crossing `\n\n`;
- heading/title fragments emitted as concepts;
- stopwords and numeric identifiers emitted as mentions;
- overlapping phrase components emitted alongside the full phrase.

**Inherent baseline limitations:**
- no structural type support;
- no Algorithm type;
- capitalization-based candidate generation cannot separate structural headings from concepts;
- no semantic disambiguation or evidence typing.

**Valid but unannotated:**
- 13 occurrences of gold surfaces, mostly repeated body/table occurrences.

## Recommendation

Do not tune the regex extractor to chase the current mixed gold before the contract split and completeness policy are agreed. Decide whether regex remains a limited deterministic reference or whether a separately authorized semantic model is the V6-A provider. If regex remains, narrow its acceptance expectations to lexical candidates it can produce and keep structural/metadata expectations on their proper producers.

## Impact on V6-A acceptance

V6-A remains failed. Regex is not a credible implementation of the complete gold type contract. This is a provider/contract mismatch, not merely a tuning issue.

## Not changed

Gold, source, ontology, scoring, run artifacts, production code, and extractor implementation.
