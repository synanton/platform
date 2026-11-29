# Gold v2 Adjudication and Coverage Report

**Status:** initial human-adjudicated revision; coverage intentionally limited.

## Dataset

- Dataset: `it-books-gold-v2-candidate`
- Revision: `2`
- Status: `ADJUDICATED`
- Digest: `sha256:97737d97385e7e337fd40ed5bce2319883134f684eabe043a773603bf0ced70b`
- Previous digest: `sha256:f540937d6406181c1e544ebfe9ccaf6d828362e860902ce1aad5dd9521497d7f`
- Occurrences: `58`

## Adjudication

| Metric | Value |
|---|---|
| POSITIVE | 53 |
| OUT_OF_SCOPE | 5 |
| HUMAN_ADJUDICATED | 58 |
| Unresolved decisions | 0 |
| Unresolved disagreements | 0 |
| Decision-log entries | 58 |
| Rationale retained | 58 |
| Source context retained | 58 |

### Excluded occurrences

| Surface | Type | Track | Span |
|---|---|---|---|
| `node` | Concept | LEXICAL | 2661–2665 |
| `node` | Concept | LEXICAL | 2682–2686 |
| `node` | Concept | LEXICAL | 2689–2693 |
| `node` | Concept | LEXICAL | 2711–2715 |
| `message` | Concept | LEXICAL | 2671–2678 |

## Coverage by track

| Track | Occurrences | Covered chars | Coverage | Gap ranges |
|---|---:|---:|---:|---:|
| LEXICAL | 44 | 310 | 10.94% | 45 |
| METADATA | 1 | 11 | 0.39% | 2 |
| STRUCTURAL | 13 | 311 | 10.98% | 13 |

Source length: **2833** UTF-16 code units.

## Offline replay

| Metric | Value |
|---|---|
| Replay status | **PASS** |
| Evaluated outcome | **PASS** |
| Gold digest | `sha256:97737d97385e7e337fd40ed5bce2319883134f684eabe043a773603bf0ced70b` |
| Producer | deterministic seed inventory |
| EXACT_MATCH | 39 |
| OUT_OF_SCOPE | 5 |
| Checksums verified | True |

The replay uses the 44 lexical seed occurrences as a deterministic baseline. It is **not** a model-quality result.

## Limitations

- This is an initial reviewed regression set, not an exhaustive Gold v2 corpus.
- Coverage is limited to the 25 original Gold v1 surfaces.
- Lexical coverage remains low and has 45 uncovered ranges.
- Structural and metadata tracks require independent expansion and evaluation adapters.
- No inference, spend, GPU allocation, K8S operation, or authoritative run occurred.
