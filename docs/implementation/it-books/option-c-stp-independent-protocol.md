# Independent STP validation protocol

Status: proposed protocol for #1075. No sources or outputs are frozen yet.
Evidence class when run: `INDEPENDENT_SOURCE_FIXTURE`.

## Question

Does the calibrated STP distinction improve interpretation on independently sourced material, or does it only pass the authored #1074 controls?

This protocol is not a model evaluation. It compares deterministic B, original-C, and calibrated-C adapters over pre-adjudicated source cases. No inference is authorized.

## Source selection

Freeze sources before inspecting arm behavior.

1. Primary source: `evaluation/it-books/synthetic-ingestion-v1/source/distributed-systems-primer.md`.
2. Secondary source: `docs/architecture/syntology/ontology-governance.md`.
3. Candidate universe: natural-language sentences containing at least one of `or`, `and`, `nor`, `either`, `but`, or `not`, in source order.
4. Exclude headings, tables, code blocks, front matter, link-only lines, and sentences with no semantic predicate.
5. Pre-register a sample of 12 sentences using a fixed seed: rank each sentence by `sha256(sourceDigest + ':' + utf16Start + ':' + seed)` and take the lowest 12 across both sources.
6. Record every excluded sentence and the exclusion reason.

No sentence may be added or removed after arm outputs exist. #1074 cases are regression controls only and are excluded from the independent sample.

## Adjudication

Before any arm output is generated, create `gold.json` with:

- exact source quote, source path, source digest, and UTF-16 span;
- relation, subject, object/arguments, semantic type;
- modality, attribution, temporal qualification, qualifiers;
- interpretation status: `RESOLVED`, `UNRESOLVED`, `COMPATIBLE_ALTERNATIVES`, `COMPATIBLE_COORDINATION`, `NEGATED`, or `CONTRADICTION`;
- explicit coordination metadata: marker, source-supported, compatible, type;
- evidence validity.

Two adjudicators who do not see arm identities establish the expected interpretation. Disagreements are recorded and resolved before arm outputs. The merged gold file is digest-pinned in the manifest.

If independent adjudicators are unavailable, the run does not proceed. A single-agent pre-registered interpretation is not a substitute for independent adjudication.

## Arms

- **B**: ontology-independent semantic interpretation.
- **C-original**: #1072 STP behavior, including `STP-ARG-CARDINALITY-ONE`.
- **C-calibrated**: #1074 precedence, coordination scope, contradiction, and unresolved handling.

All arms receive the same source, candidates, evidence rules, ontology release, and downstream alignment. Candidate parity is mandatory.

## Separate outcomes

Measure independently:

- compatible-alternative preservation;
- explicit-conjunction preservation;
- negation preservation;
- false alternative creation from arbitrary lists;
- contradiction detection, or `NOT_APPLICABLE` if the frozen sample contains none;
- unresolved-interpretation handling;
- unsupported assertions;
- evidence fidelity;
- failure attribution: extraction, STP constraint, STP ranking, or adjudication policy.

Do not collapse these into one score.

## Negative controls

- A hard cardinality rule must fail on explicit compatible alternatives.
- Coordination must not apply outside explicit source-supported compatible scope.
- Contradictory coordination must become `CONTRADICTION`, not `UNRESOLVED` or a forced single reading.
- A soft preference must not delete a valid alternative.
- An arbitrary list must not become a set of alternatives without source support.
- A preserved interpretation must retain exact evidence and source identity.

## Decision rule

- `GENERALIZED_SUPPORT`: calibrated C improves at least one target dimension on independent cases, with no regression, no false alternative creation, no unsupported increase, and no fidelity loss.
- `PARTIAL_OR_MIXED`: gains and regressions coexist.
- `NO_GENERALIZED_ADVANTAGE`: no independent gain or regressions dominate.
- `INCONCLUSIVE`: sample, adjudication, or controls are insufficient.

A positive result remains bounded to the frozen sample. Stage 3 requires a separate, specific unresolved hypothesis and authorization.

## Artifacts

- `manifest.json` pinning sources, sample, gold, rule catalog, and arms.
- `gold.json` committed before arm outputs.
- `arms.json` and deterministic results with checksums.
- `DECISION.md` separating measured sample behavior from generalization.

## Boundary

Offline only. No model inference, provider calls, prompt iteration, Gold/ontology mutation, production changes, or Stage 3 authorization.
