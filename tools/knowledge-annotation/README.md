# Gold v2 Knowledge Annotation Schema

**Status:** Candidate schema for review. Not an authoritative gold dataset.
**Tracker:** [#1005](https://github.com/synanton/platform/issues/1005), parent [#1004](https://github.com/synanton/platform/issues/1004)

This directory provides a format-neutral, ontology-aware annotation schema for a new exhaustive occurrence inventory (Gold v2). It does not modify or replace the frozen 25-occurrence Gold v1.

## Files

| File | Purpose |
|---|---|
| `gold-v2.schema.json` | JSON Schema for annotation datasets |
| `validate_gold_v2.py` | Structural/semantic validation without modifying the dataset |
| `test_validate_gold_v2.py` | Regression tests for valid and invalid datasets |

## Design

- **Format-neutral:** `source.sourceFormat` and `source.mediaType` support Markdown, PDF, and other adapters with the same schema.
- **Canonical evidence:** every occurrence carries canonical projection identity and a half-open UTF-16 span.
- **Track separation:** `STRUCTURAL`, `METADATA`, `LEXICAL`, `RELATION`, `ONTOLOGY`.
- **Annotation status:** `POSITIVE`, `NEGATIVE`, `AMBIGUOUS`, `OUT_OF_SCOPE`; `UNREVIEWED` is allowed only in candidate datasets.
- **Review status:** `PROPOSED`, `HUMAN_ADJUDICATED`, `REJECTED`.
- **Model candidates:** `MODEL` provenance requires model, prompt, schema, configuration, and ontology release identities. Model output is never auto-promoted.
- **Adjudicated datasets:** every occurrence must be `HUMAN_ADJUDICATED` with reviewer and review timestamp; `UNREVIEWED` is rejected.

## Validation

```bash
python3 tools/knowledge-annotation/validate_gold_v2.py path/to/dataset.json
```

The validator checks required fields, enums, source/canonical consistency, span validity, surface/canonical-slice equality, duplicate occurrence identities, model provenance completeness, and adjudication requirements. It does not verify the ontology content or the canonical text bytes; those remain separate evidence checks.

## Tests

```bash
python3 -m unittest discover -s tools/knowledge-annotation -p 'test_*.py' -v
```

## Boundaries

- Gold v1, historical runs, ontology content, and scoring remain unchanged.
- No model-generated annotation becomes gold without human adjudication.
- No authoritative benchmark run or V6-B execution is authorized by this schema.
