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

## Exact surface identity (owner decision 2026-11-30)

Gold surface identity is exact and occurrence-oriented.

- `node` and `nodes` are distinct surface occurrences.
- Do not silently normalize plural or inflected forms to a singular Gold surface.
- If both forms are in scope, annotate each independently with its own exact span.
- A candidate span is valid only when the canonical slice exactly equals the annotated
  surface and the span is a full source token.
- Lexical normalization, concept identity, and alias linking remain separate from
  occurrence-level scoring.
- Evidence quotes must contain the exact annotated surface. A quote that merely
  contains it as a substring does not establish a different surface boundary.

For combined expressions, `Remote Procedure Call (RPC)` is one occurrence when the
source presents it as one expression. Do not create a separate overlapping positive
occurrence for the embedded abbreviation. An independent `RPC` elsewhere is a separate
occurrence.

Token-boundary semantics (`gold-v2-exact-surface-v1`):

- Word characters are Unicode letters, numbers, and underscore.
- Whitespace, punctuation, parentheses, hyphens, quotes, brackets, slashes, and
  Markdown emphasis markers are boundaries.
- Hyphens are boundaries under v1; a compound-term policy would require a new
  versioned decision.
- No Unicode normalization is applied; code points must match exactly.
- Combined-expression overlap is checked separately: a token-valid embedded
  abbreviation is still rejected if it overlaps an accepted positive combined
  expression.

The deterministic helper is
[`surface_policy.py`](../../../tools/knowledge-annotation/surface_policy.py).

## Revision 3 legacy limitation

Revision 3 predates the exact-surface decision and includes singular `node`
annotations inside plural `nodes` tokens. Revision 3 remains immutable. Do not
silently reinterpret those spans as `nodes`, and do not treat overlap-only matches as
exact matches. Future Gold revisions must apply the exact-surface rule and re-annotate
such spans explicitly.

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
