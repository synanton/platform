# Option C A/B/C comparison protocol

Status: deterministic offline fixture protocol for #1065.
Evidence class: `SYNTHETIC_CONTRACT_FIXTURE`. This validates the comparison instrument and the architecture's preservation properties. It is not evidence about a specific model's quality.

## Question

Can Synanton preserve source-grounded assertions while changing ontology interpretation, without paying re-extraction cost or silently losing evidence?

| Arm | Contract |
|---|---|
| A | Ontology-guided extraction: ontology slice in the prompt; model emits typed facts. |
| B | Ontology-independent extraction: assertions first; ontology alignment afterward. |
| C | Hybrid: STP-guided assertion extraction, ontology-independent evidence records, separately versioned alignment. |

The comparison must not collapse these into one F1 score.

## Required controls

| Dimension | Control |
|---|---|
| Inputs | Identical documents, canonical projections, and occurrence inventory. |
| Evidence | Same deterministic evidence-binding rules for every arm. |
| Gold | Same adjudicated revision and explicit annotation scope. |
| Ontology | Pinned releases, including a release-change case. |
| Evaluation | Separate extraction, evidence, alignment, resolution, and governance metrics. |
| Reproducibility | Immutable manifest, raw fixture arms, evaluated results, and SHA-256 checksums. |

## Fixture parity

Every arm consumes the same `fixture.json` source, Gold, ontology releases, and case definitions. Arms differ only in frozen outputs. No arm may add or remove source occurrences.

All candidate opportunities are listed once in `candidateInventory`. Each arm must account for every candidate either as an output or as an explicit exclusion with a reason and architectural constraint. Silent omission fails validation.

Gold is a limited adjudicated regression subset. Valid but unannotated candidates are reported separately and are not counted as false positives.

## Fairness and failure attribution

The fixture is not allowed to weaken an arm by hiding inputs. It may only encode behavior attributable to the arm's architecture.

Each failure must be declared in `failureAttribution` with:

- the case that failed;
- the architectural constraint that explains it.

The harness recomputes observed failures from the frozen outputs and rejects any mismatch between observed and declared failures. Missing implementation, silent candidate omission, or an un-attributed regression is a validation failure, not a comparison result.

## Required discriminating cases

1. One assertion that maps differently under ontology v1 and v2.
2. One genuinely conflicting same-release interpretation.
3. One derived fact whose accepted premise is later superseded, making it `STALE`.
4. Compatible alternate alignments that must not become conflicts.
5. Identical alignment reruns preserving both execution histories.

## Metrics

Each arm reports:

- an explicit `runStatus`;
- numerators, denominators, and `MEASURED`/`NOT_APPLICABLE` status for applicable metrics;
- semantic assertion precision and recall;
- valid-unannotated retention;
- evidence-binding validity;
- relation/argument completeness;
- alignment precision and conflict preservation;
- entity-resolution quality;
- re-alignment cost and information loss;
- provenance completeness;
- stale-derived correctness;
- execution-history retention;
- deterministic results checksum.

False positives exclude valid-unannotated candidates. Gold recall is reported separately from candidate discovery. A zero denominator is reported as `NOT_APPLICABLE`, never silently treated as a good score.

## Artifacts

- `manifest.json` pins the fixture and protocol by SHA-256.
- `fixture.json` contains source, Gold, ontologies, cases, and frozen arm outputs.
- `expected/results.json` is the deterministic evaluated result.
- `expected/results.md` is the human-readable comparison.
- `expected/SHA256SUMS` pins both result files.

Run:

```bash
python3 tools/knowledge-annotation/abc_comparison.py \
  --root evaluation/it-books/synthetic-ingestion-v1/investigations/option-c-abc \
  --out /tmp/option-c-abc
```

The harness refuses inputs whose checksums do not match the manifest. A clean replay can copy `manifest.json` and `fixture.json` to an empty directory and reproduce `results.json`, `results.md`, and `SHA256SUMS`.

## Negative controls

The suite must fail when:

- an arm silently omits a candidate;
- a preservation failure has no attribution;
- a false preservation claim is encoded;
- an execution history is lost;
- compatible alternatives are collapsed.

## Evidence stages

| Stage | Scope | Gate |
|---|---|---|
| 1 | Synthetic contract fixtures (this protocol) | Architecture mechanics and instrument validity |
| 2 | Fixed canonical documents and adjudicated Gold, using deterministic or previously captured outputs | Architecture behavior on real Synanton material without new inference |
| 3 | Controlled model evaluation, separately authorized | Remaining semantic-quality questions only |

Stage 2 must keep exhaustive candidate discovery separate from regression-Gold scoring. Stage 3 is out of scope until Stage 2 evidence justifies it.

## Decision rule

C is supported only if it preserves A's alignment quality while retaining B's valid-unannotated assertions and re-alignment freedom, and if governance cases remain correct (conflict preservation, stale derived facts, execution history).

A synthetic fixture can validate these architecture properties. It cannot establish model-quality superiority; that remains a separate, later evaluation. No inference, provider spend, production graph change, or Gold mutation is part of this protocol.
