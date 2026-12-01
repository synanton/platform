# Gold v2 Knowledge Annotation Schema

**Status:** Candidate schema for review. Not an authoritative gold dataset.
**Tracker:** [#1005](https://github.com/synanton/platform/issues/1005), parent [#1004](https://github.com/synanton/platform/issues/1004)

This directory provides a format-neutral, ontology-aware annotation schema for a new exhaustive occurrence inventory (Gold v2). It does not modify or replace the frozen 25-occurrence Gold v1.

## Files

| File | Purpose |
|---|---|
| `gold-v2.schema.json` | JSON Schema for annotation datasets |
| `occurrence_identity.py` | Stable occurrence identity helper |
| `build_candidate_inventory.py` | Reproducible candidate inventory builder from canonical text + seed surfaces |
| `build_gold_v2_rev3_candidates.py` | Revision-3 occurrence-level candidate builder with lineage and overlap flagging |
| `review.py` | Review queue + human-adjudication workflow; preserves disagreements, rationale/sourceContext, lineage, carry-forward adjudications, target revisions, and rejects overlapping positive lexical occurrences and AI-proposed documents |
| `review_packet.py` | Human-readable review packet + per-track coverage/gap report; can merge AI proposal rationale/sourceContext |
| `surface_policy.py` | Exact-surface/token and combined-expression overlap policy checks |
| `option_c_contract.py` | Executable Option C identity, lifecycle, alignment, conflict, and derived-fact invariants |
| `abc_comparison.py` | Deterministic offline A/B/C comparison on frozen Option C fixtures |
| `stage2_comparison.py` | Fixed-document Stage 2 A/B/C replay over Gold rev3 and captured candidates |
| `stp_comparison.py` | Deterministic B-versus-C STP guidance comparison |
| `stp_calibration.py` | Diagnoses and calibrates STP over-constraint against the B/C baseline |
| `validate_gold_v2.py` | Structural/semantic validation without modifying the dataset |
| `test_validate_gold_v2.py` | Regression tests for valid and invalid datasets |
| `test_occurrence_identity.py` | Identity determinism and malformed-ID tests |
| `test_build_candidate_inventory.py` | Inventory generation/determinism tests |
| `test_review.py` | Queue, adjudication, disagreement, determinism, and lineage tests |
| `test_review_packet.py` | Context-window, gap, packet, and coverage tests |
| `test_surface_policy.py` | Exact-surface, inflection, repeated-occurrence, and combined-expression tests |
| `test_option_c_contract.py` | Option C conformance tests for identity, evidence, re-alignment, conflict, and derived premises |
| `test_abc_comparison.py` | Manifest parity, deterministic results, metric separation, and discriminating-case tests |
| `test_stage2_comparison.py` | Stage 2 input pinning, shared-candidate baseline, inconclusive dimensions, and replay tests |
| `test_stp_comparison.py` | B/C parity, dimension scoring, safeguards, mixed-decision, and negative-control tests |
| `test_stp_calibration.py` | Hard/soft rule separation, regression trace, calibration, unresolved preservation, and negative controls |

## Design

- **Format-neutral:** `source.sourceFormat` and `source.mediaType` support Markdown, PDF, and other adapters with the same schema.
- **Canonical evidence:** every occurrence carries canonical projection identity and a half-open UTF-16 span.
- **Track separation:** `STRUCTURAL`, `METADATA`, `LEXICAL`, `RELATION`, `ONTOLOGY`.
- **Annotation status:** `POSITIVE`, `NEGATIVE`, `AMBIGUOUS`, `OUT_OF_SCOPE`; `UNREVIEWED` is allowed only in candidate datasets.
- **Review status:** `PROPOSED`, `HUMAN_ADJUDICATED`, `REJECTED`.
- **Model candidates:** `MODEL` provenance requires model, prompt, schema, configuration, and ontology release identities. Model output is never auto-promoted.
- **Adjudicated datasets:** every occurrence must be `HUMAN_ADJUDICATED` with reviewer and review timestamp; `UNREVIEWED` is rejected.

### Annotation lifecycle

| Lifecycle state | Representation |
|---|---|
| Candidate | `reviewStatus=PROPOSED` |
| Reviewed | `reviewStatus=HUMAN_ADJUDICATED` with an explicit semantic status |
| Accepted | `reviewStatus=HUMAN_ADJUDICATED` and `annotationStatus=POSITIVE` |
| Rejected | `reviewStatus=REJECTED`, or `HUMAN_ADJUDICATED` with `annotationStatus=NEGATIVE` |
| Ambiguous | `annotationStatus=AMBIGUOUS` after human adjudication |
| Out of scope | `annotationStatus=OUT_OF_SCOPE` after human adjudication |

Model agreement never implies acceptance. An adjudicated dataset cannot contain `UNREVIEWED` occurrences.

### Occurrence identity

`occurrence_identity.py` derives:

```text
gold2:occ:<sha256>
```

from source document/version/digest, canonical projection digest, producer track, canonical span, and NFC surface. Model IDs, provider IDs, annotation generation, and review status are not identity inputs. Repeated occurrences at different canonical spans have different IDs.

### Dataset versioning and scope

- `datasetRevision` is an increasing integer.
- `datasetDigest` is the canonical JSON SHA-256 over the dataset excluding `datasetDigest`.
- Revisions greater than 1 require `previousDatasetDigest`.
- `annotationPolicy.scope` records the source scope, included tracks, and included/excluded regions. An inventory is exhaustive only relative to that declared scope.
- Creating a new revision MUST NOT silently rewrite an already evaluated dataset.

## Validation

```bash
python3 tools/knowledge-annotation/validate_gold_v2.py path/to/dataset.json
```

The validator checks required fields, enums, source/canonical consistency, stable occurrence identity, dataset revision/digest, span validity, surface/canonical-slice equality, duplicate occurrence identities, model provenance completeness, scope declaration, and adjudication requirements. It does not verify the ontology content or the canonical text bytes; those remain separate evidence checks.

## Tests

```bash
python3 -m unittest discover -s tools/knowledge-annotation -p 'test_*.py' -v
```

## Boundaries

- Gold v1, historical runs, ontology content, and scoring remain unchanged.
- No model-generated annotation becomes gold without human adjudication.
- No authoritative benchmark run or V6-B execution is authorized by this schema.
