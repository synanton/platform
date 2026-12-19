# P1/A2/A4 Evidence Compatibility Migration (#947)

**Status:** Compatibility migration implemented for test/evaluation consumers.
**Canonical producer baseline:** `synanton/content_extractor` `c58a097c3a6bb0744b3ea929a5a8a5512375d72e`.
**Frozen references:** unchanged P1/A2/A4 artifacts; new comparison reference in
`java/synflux/src/test/resources/fixtures/scep/compatibility-reference.json`.

## Scope

Historical evaluation/conformance consumers now map canonical `DocumentPayload` fixtures into the
existing `DocumentStructure`/`EvidenceBinder` evidence model instead of invoking the Platform
Markdown parser:

- `P1ExitConformanceTest`, `P1FixtureConformanceTest`
- `A2FixtureValidationTest`, `SyntheticFixtureValidationTest`
- `EvidenceBinderTest`
- `RegexBaselineSmoke`, `RegexBaselineA4`, `GpuSemanticEvaluation`

Under #947 the former Platform parser implementations (`DocumentStructureService`, PDF/Markdown
adapters, legacy builder/source helpers) moved from `src/main` to `src/test`; #948 then removed
those unused parser helpers entirely and removed the Platform PDFBox dependency from every module.
`EvidenceBinder`, `StructuralArtifactDigest`, and `StructuralEvidenceResolver` remain test-scoped
evaluation compatibility helpers. Production source sets contain no document-format parser and no
PDFBox/Tika/OpenDataLoader dependency. `checkNoPlatformDocumentExtraction` now enforces this final
boundary across production sources and module build files. The `DocumentStructure` data record
remains in main only because `ParsedDocument.structure()` still exposes the null compatibility
field. Canonical payload fixtures and `CanonicalDocumentStructureMapper` replace the old parser
helpers for P1/A2/A4 reproduction.

## Adapter parity and provenance verification

- **Markdown (#21):** verified against Content Extractor's canonical Markdown output at the pinned
  commit. It provides headings/levels, paragraphs, nested list parent-child IDs, table/row/cell
  hierarchy, fenced code, excluded metadata/comment elements, canonical UTF-16 projection ranges,
  and separate original-source UTF-8 byte spans.
- **Source-location provenance (#22):** canonical Markdown source spans were verified against the
  actual source bytes (`EXACT` + `FROM_SOURCE`, `UTF8_BYTE`, `ORIGINAL_SOURCE`) and resolved through
  `EvidenceBinder.bindSourceSpan`; canonical-text UTF-16 offsets remain a separate coordinate space.
- **PDF (#20/#22):** Content Extractor PDF output still emits legacy `ElementLocation` page/bbox
  rather than typed `SourceLocation.pdf_geometry` at the pinned commit. The mapper consumes typed
  `pdf_geometry` when supplied (page, bbox, coordinate system, unit) and explicitly reports
  `UNTYPED_ELEMENT_LOCATION` / `GEOMETRY_UNAVAILABLE` as `UNAVAILABLE` instead of guessing a
  coordinate system. Ambiguous/invalid geometry is similarly `UNAVAILABLE` and recorded.

## Mapping contract

`CanonicalDocumentStructureMapper` (test/evaluation scope) returns two explicit views:

1. **Canonical view:** canonical `DocumentElement.id` identity, payload reading order, canonical
   projection text/UTF-16 ranges, full table/list hierarchy, typed source-location geometry, and
   source locations retained separately. Canonical metadata stays in `Mapping.metadata()` and is
   never emitted as structural elements.
2. **Legacy compatibility view:** frozen-reference projection for unchanged A2/A4/P1 comparisons.
   It preserves historical deterministic chunk/element UUIDs, section boundaries, offsets and
   provenance where the canonical representation permits; non-structural preamble segments are
   synthesized only in this view. Every intentional difference is reported in
   `Mapping.differences()`.

Chunk identity uses the existing deterministic `documentId|chunk|ordinal` UUID scheme. Preamble
canonical text remains in canonical `text`, while metadata/comment preamble is not a canonical
structural element.

## Frozen comparison results

Pinned canonical payload fixtures (`fixtures/scep/*.pb`, provenance manifest
`fixture-manifest.json`) are byte-checked in `CompatibilityReferenceTest`. Against the pre-migration
parser reference:

| Fixture | Legacy reference digest | Canonical-backed compatibility digest | Canonical structural digest | Intentional difference |
|---|---|---|---|---|
| P1 `p1-cc0` | `f6137a15…` | identical | `2a6fad9f…` | canonical IDs/provenance; preamble text non-structural in canonical view |
| A2 `think-python-2e` | `e4a8e98a…` | identical | `a657b42e…` | canonical IDs/provenance; preamble text non-structural in canonical view |
| A2 `computer-networks-6.1` | `9d91e23f…` | identical | `be739791…` | same; frozen annotation `m-cn-book` references the legacy metadata-comment preamble element, which canonical isolates from structural elements while keeping canonical text unchanged |
| Synthetic fixture | `25379a85…` | `fb5554b4…` (`-42` UTF-16 units after table) | `42350be2…` | approved conditional table representation: canonical table text omits raw pipe/separator syntax |

The synthetic table delta is the only structural text difference; all pre-table chunks, mentions,
and evidence coordinates match the frozen gold, and post-table offsets shift by the recorded
`-42` delta.

- **A4 baseline:** regenerated `results.json` SHA-256 is
  `8c9c3a2bca29abb12c6309783120f448aaa10be7d2ba102c9b90ed0ad5394eeb`, byte-identical to
  `evaluation/it-books/p3b-p4/a4-baseline-v1/results.json`.
- **A4.1 inspection:** regenerated `candidates.json` is byte-identical to
  `evaluation/it-books/p3b-p4/a4-inspection-v1/candidates.json`.
- No A2 annotations, A4 baseline, A4.1 inspection artifacts, A8/A9 results, ontology releases,
  scoring, denominators, or frozen evaluation files were modified.

## Guardrails

- Production ingestion does not invoke any Platform parser or compatibility mapper.
- Canonical payload fixtures are pinned to Content Extractor commit `c58a097`; regeneration is
  documented in `fixture-manifest.json`.
- Mapping tests cover headings, paragraphs, lists, tables, pages/bboxes, missing/untyped/ambiguous
  coordinates, hierarchy, source-location provenance, metadata isolation and frozen-reference
  digests.
- Subsequent parser/helper removal stays in #948; boundary enforcement remains #949.
