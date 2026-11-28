# Reverse-Generated Synthetic Fixtures

## Principle

For controlled synthetic tests, define the expected semantic result first and generate the source document from it. Work backwards from the test oracle to the source representation rather than starting with an arbitrary document and trying to infer a complete gold result afterward.

The semantic specification is the source of truth for the experiment. A distribution step turns its facts and structures into a document; a format renderer serializes that document as Markdown (initially) or another supported format. The normal extraction and processing pipeline receives only the rendered source, never the gold specification.

## Generation flow

```mermaid
flowchart TD
  Gold[Expected semantic result / test oracle] --> Spec[Semantic test specification]
  Spec --> Dist[Distribution into document structure and language]
  Dist --> Render[Format renderer]
  Render --> Source[Generated source document]
  Source --> Pipeline[Normal extraction and semantic pipeline]
  Pipeline --> Actual[Recovered mentions, entities, relations and evidence]
  Actual --> Compare[Compare actual results with independent gold]
  Gold --> Compare
```

Keep these responsibilities separate:

1. **Semantic specification:** defines expected concepts, mentions, types, relations, claims, ambiguity, unresolved cases, and negative assertions.
2. **Distribution engine:** places that information into sections, paragraphs, headings, lists, tables, references, and deliberately varied or conflicting contexts.
3. **Source renderer:** emits a concrete document format. Markdown is the preferred initial format because it is easy to generate deterministically and inspect, diff, and validate.
4. **Gold projector:** creates the independent expected extraction/evaluation artifacts and provenance from the semantic specification.
5. **Evaluator:** compares recovered results with gold, including evidence ranges, identity, precision/recall, ambiguity handling, and explicitly expected absences.

## Invariants

- **No oracle leakage:** gold, semantic specifications, generator metadata, and expected labels must not be passed to extraction, resolution, or other inference stages. The pipeline sees only the source document and its ordinary request context.
- **Independent artifacts:** generated source, semantic specification, gold, ontology/version, generator version, seed, and run configuration are separately identifiable and checksummed.
- **Deterministic reproduction:** record generator version and seed; the same inputs must reproduce byte-identical source when deterministic rendering is intended.
- **Evidence remains real:** expected evidence is projected from the rendered source. Do not copy intended offsets from the semantic specification; derive and validate them against the actual rendered bytes/text under the applicable evidence-coordinate contract.
- **Negative cases are first-class:** generate missing facts, distractors, ambiguous references, contradictory statements, unsupported relations, and deliberately unresolvable mentions—not only positive examples.
- **Production realism:** synthetic shapes must still be inputs the real production path can receive. Do not invent internal-only payloads that bypass source parsing, adapter contracts, or normal validation.
- **Format neutrality:** the semantic specification should not encode Markdown-specific assumptions. Format-specific renderers may represent the same semantic content differently; each adapter must satisfy the shared downstream contract and its own evidence semantics.
- **Immutable experiments:** once a run is executed, its source, gold, ontology, configuration, manifest, and outputs remain immutable. Corrections produce a new fixture/run version, not edits to historical evidence.

## Why Markdown first

Markdown is a practical first renderer for reverse-generated fixtures: it supports deterministic headings, paragraphs, lists, links, code blocks, and tables; its output is readable and easy to review; and generated documents can be constructed directly from expected semantic structures. This makes it useful for isolating semantic pipeline behavior before introducing additional document-parser variables.

Markdown is a reference test format, not a privileged production format. After the full chain is validated, render equivalent semantic specifications as PDF and other formats and verify that each adapter preserves the common content/evidence contract. Do not assume Markdown source-span semantics transfer to PDF; PDF layout, reading order, tables, OCR, and geometry require format-specific fixtures and acceptance criteria.

## Experiment progression

Start with small, fully controlled cases and increase complexity deliberately:

- one mention and one unambiguous entity;
- multiple mentions resolving to one entity;
- aliases, coreference, ambiguity, and unresolved mentions;
- relations with explicit endpoints and supporting evidence;
- nested sections, lists, and tables;
- cross-section references and long-distance evidence;
- contradictory claims, temporal changes, and context-dependent interpretations;
- malformed, incomplete, and adversarial distractors.

Each experiment should state which stages are enabled and which remain `NOT_RUN`. Do not conflate extraction correctness with resolution success or downstream graph acceptance.

## Relationship to existing benchmarks

This principle guides the design of future generators and controlled synthetic experiments. It does not authorize rewriting existing frozen fixtures, gold manifests, ontology releases, scoring rules, or historical run artifacts. In particular, the IT Books synthetic-ingestion benchmark remains governed by its own pinned source, gold, and run manifests; any reverse-generated successor must receive a distinct fixture/version and independent validation.

## Agent guidance

When asked to create a synthetic benchmark or fixture, consider whether the expected semantic outcome can be specified first and rendered into source. Prefer this approach when controllable ground truth, negative assertions, reproducibility, or cross-format comparisons matter. Keep generator code, gold projection, and runtime inference isolated, and document when a fixture is intentionally authored source-first instead.
