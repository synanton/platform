# Occurrence-Prompt v2 Regression Suite

**Status:** Offline prompt-contract regression. No model calls.
**Frozen baselines:** GLM and Luna run packages unchanged.

## Purpose

Prompt v2 targets the four failure patterns identified in #1050:

1. exact surface boundaries and inflection;
2. headings, definitions, tables, and body occurrences independently;
3. combined expressions as one occurrence;
4. Concept vs Algorithm discipline.

The tests validate prompt-contract expectations, not model quality. A synthetic
output passing these tests does not prove a model will follow the prompt.

## Cases

| Test | Positive control | Negative/known limitation |
|---|---|---|
| Surface boundary | `nodes` resolves as a full token | Binder alone still accepts `node` inside `nodes` as a substring; prompt contract must reject non-token boundaries |
| Heading/definition/body | Three `Raft` occurrences resolve to three distinct spans | A heading-only output would lose two occurrences |
| Combined expression | `Remote Procedure Call (RPC)` is one span; later `RPC` is separate | Splitting the combined expression into overlapping components is rejected |
| Type discipline | `Raft`, `leader election`, `log replication` → Algorithm; `node`, `message` → Concept | Misclassifying leader election/log replication as Concept fails the contract |

## Policy decision

The exact-surface and combined-expression rules are now recorded in the Gold v2
annotation policy. Revision 3 remains frozen; its legacy singular-inside-plural spans
are not reinterpreted.

## Important limitation

The deterministic binder remains exact-substring based. It cannot, by itself, enforce
whole-word/token boundaries. Prompt v2 requires full-token source forms, and the
regression suite checks that rule separately from binder resolution.

## Files

- `occurrence-prompt-v1.txt` — previous occurrence prompt (frozen).
- `occurrence-prompt-v2.txt` — targeted prompt revision.
- `test_prompt_v2_contract.py` — six prompt-contract tests.

No provider calls were made for this suite.
