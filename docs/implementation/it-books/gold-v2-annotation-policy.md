# Gold v2 Annotation Policy: Occurrence-Level Annotation

**Status:** Owner decision recorded 2026-11-29.
**Scope:** Gold v2 annotation, evaluation, revisioning, and alias handling.
**Baseline:** Revision 2 digest `sha256:97737d97385e7e337fd40ed5bce2319883134f684eabe043a773603bf0ced70b`.

## Owner decision

Gold v2 is occurrence-oriented. Each distinct textual mention is independently
annotated, even when multiple mentions represent the same concept or use
different aliases. A combined expression such as "Remote Procedure Call (RPC)"
is one occurrence when presented as a single textual mention. Concept
normalization and alias equivalence do not collapse occurrence identities.

## Rules

1. **Every distinct textual occurrence is independently annotated.**
   If the same concept appears in prose, a glossary, or a table, each distinct
   source span is a separate Gold v2 occurrence.

2. **Capitalization does not determine occurrence identity.**
   The exact source surface and UTF-16 span are preserved. `Fault tolerance` and
   `fault tolerance` are distinct occurrences when they occur at distinct spans.

3. **Combined expressions are one occurrence.**
   `Remote Procedure Call (RPC)` is one full-span occurrence, not two
   overlapping occurrences. An independent `RPC` mention is a separate
   occurrence.

4. **Occurrence, concept, and alias identity are separate.**
   - Occurrence identity: `gold2:occ:<sha256>` for a specific source span.
   - Concept identity: the normalized semantic concept.
   - Alias relationship: links textual forms to a concept without collapsing
     occurrence records.

5. **Occurrence-level scoring does not collapse aliases.**
   Recognizing one occurrence must not count as recognizing every alias or
   mention of that concept. Concept normalization and alias linking remain
   separate from occurrence recall, span accuracy, type accuracy, and evidence
   validity.

6. **Table and glossary mentions are eligible lexical occurrences.**
   Their inclusion and labels remain subject to human adjudication. Table or
   glossary context does not automatically make a candidate positive.

## Revision 3 application

The initial revision-3 candidate set is:

| Track | Candidate | Treatment |
|---|---|---|
| Structural | `Preface` | One structural occurrence |
| Metadata | `Edition` value | One metadata occurrence |
| Metadata | `Document ID` value | One metadata occurrence |
| Metadata | `SPDX-License-Identifier` value | One metadata occurrence |
| Metadata | `Source` value | One metadata occurrence |
| Metadata | `Version` value | One metadata occurrence |
| Lexical | `Remote Procedure Call (RPC)` | One full-span occurrence |
| Lexical | bold `Fault tolerance` | One occurrence |
| Lexical | table `Node` | One occurrence |
| Lexical | table `Message` | One occurrence |
| Lexical | table `Replicated log` | One occurrence |
| Lexical | table `Fault tolerance` | One occurrence |

All candidates remain `UNREVIEWED` until human adjudication. Revision 2 remains
unchanged; revision 3 must record its `previousDatasetDigest`.

## Evaluation implications

- Occurrence recall is measured per span, not per concept.
- Alias coverage is a separate downstream measure.
- Table/glossary occurrences count independently.
- Overlapping occurrences for one combined expression are prohibited.
- Improved annotation coverage is not evidence of improved model quality.
