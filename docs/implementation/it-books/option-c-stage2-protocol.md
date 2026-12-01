# Option C Stage 2 protocol: fixed-document replay

Status: deterministic offline replay for #1067.
Evidence class: `FIXED_DOCUMENT_REPLAY`.

## Question

Does Option C's architecture-preservation behavior hold on real Synanton documents and the adjudicated Gold v2 revision-3 material when every arm receives the same captured candidate inventory?

This stage does **not** test whether a model or extraction strategy would discover those candidates. Captured candidates are frozen. Deterministic replay can measure evidence handling, alignment, conflict, and re-alignment; it cannot measure discovery behavior.

## Pinned inputs

- Gold v2 revision-3 adjudicated dataset.
- Original Markdown source and P-1 canonical projection.
- Frozen Luna V3 candidate output and evaluated findings.
- Candidate inventory derived from the frozen candidates.
- Ontology v1 release from Gold.
- Explicit v2 release-change fixture, marked synthetic.
- Arm adapter policies A, B, C.
- Protocol, inventory, and adapter checksums in `manifest.json`.

Historical extraction provenance is retained: run ID, model, prompt digest, schema digest, configuration digest, and approval ID.

## Inputs are frozen, not normalized

The captured candidates retain their original surfaces, spans, proposed types, extraction generation, and evaluator categories. The replay does not rewrite candidate evidence or claim that adapter outputs are new model outputs.

## Shared candidate inventory

All three arms receive every candidate in the inventory. Every arm must account for every candidate; Stage 2 does not permit silent omission or arm-specific candidate sets.

## Arm adapters

| Arm | Alignment releases | Conflict behavior | Ontology change |
|---|---|---|---|
| A | v1 only | resolve by precedence | re-extract |
| B | v1 and v2 | preserve conflict | re-align post-hoc |
| C | v1 and v2 | preserve conflict | re-align with versioned alignment |

The adapters are deterministic policy projections, not model runs. They test what each architecture can preserve given the same candidates.

## Dimensions

| Dimension | Status |
|---|---|
| Semantic discovery | `INCONCLUSIVE_SHARED_CANDIDATES` — all arms receive the same captured candidates. |
| Evidence binding | Shared baseline from frozen candidates. |
| Alignment | Measured for v1, v2, and conflict preservation. |
| Re-alignment | Measured as adapter policy cost. |
| Entity resolution | `NOT_APPLICABLE` — no entity-resolution outputs were captured. |
| Derived facts | `NOT_APPLICABLE` — no derived-fact outputs were captured. |
| Execution history | `NOT_CAPTURED` — no repeated alignment executions exist for this material. |

Ambiguous candidates are reported separately from strict false positives. The evaluator flagged no valid-unannotated candidates; unresolved ambiguous candidates are not silently counted as false positives.

## Uncertainty

The result is allowed to be inconclusive. A dimension is not scored if the captured material cannot fairly distinguish the arms. The report must separate:

- measured architecture behavior;
- shared observed quality;
- missing evidence;
- capabilities that require Stage 3.

## Decision rule

- A fails if it requires re-extraction on ontology change or collapses a genuine conflict.
- B and C pass re-alignment/conflict where measured.
- C cannot claim an advantage over B on semantic discovery from this replay.
- No production change, Gold mutation, or Stage 3 authorization follows from this stage alone.

## Reproduction

```bash
python3 tools/knowledge-annotation/stage2_comparison.py \
  --root evaluation/it-books/synthetic-ingestion-v1/investigations/option-c-stage2 \
  --out /tmp/option-c-stage2
```

The harness refuses inputs whose checksums do not match the manifest.
