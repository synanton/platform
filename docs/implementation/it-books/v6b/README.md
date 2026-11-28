# V6-B Canonical Resolution Contracts

**Status:** Draft contract set for owner review. V6-A remains FAILED; V6-B execution is NOT AUTHORIZED.
**Parent:** [#996 — Prepare V6-B canonical resolution](https://github.com/synanton/platform/issues/996)
**First-wave work packages:** [#997](https://github.com/synanton/platform/issues/997), [#998](https://github.com/synanton/platform/issues/998), [#999](https://github.com/synanton/platform/issues/999)

## Documents

| Document | Owner issue | Scope |
|---|---|---|
| [input-contract.md](input-contract.md) | #997 | Eligible resolver input, producer boundaries, stable mention identity, idempotency |
| [resolution-outcomes.md](resolution-outcomes.md) | #998 | RESOLVED/AMBIGUOUS/UNRESOLVED semantics, match classes, ranking, ambiguity policy |
| [evidence-provenance.md](evidence-provenance.md) | #999 | Evidence validation, ontology identity, provenance, fail-closed matrix |

## Precedence

If the drafts disagree, apply this precedence:

1. **Input eligibility and stable mention identity** — `input-contract.md`.
2. **Resolver outcomes, match classes, ambiguity, and ranking** — `resolution-outcomes.md`.
3. **Evidence fields, ontology verification, and provenance** — `evidence-provenance.md`.

The input contract defines `mentionId` as `v6b:mention:<sha256>` from the source occurrence. Provider UUIDs and extraction-generation IDs are provenance fields and MUST NOT replace the stable mention identity.

## Non-negotiable boundaries

- No V6-B execution, ingestion activation, persistence change, graph write, relation promotion, or ontology mutation.
- No changes to frozen fixture, selected-occurrence gold, ontology content, scoring, or historical runs.
- V6-A3 candidates are exploratory only and cannot satisfy authoritative V6-B input prerequisites.
- `AMBIGUOUS` and `UNRESOLVED` remain distinct.
- Invalid evidence cannot produce `RESOLVED`.
- Ontology selection is explicit; no tenant-default fallback.

## Reference identity helper

`tools/it-books-synthetic/v6b_identity.py` implements the #997 occurrence identity formula for contract tests. `test_v6b_identity.py` rejects malformed/legacy IDs and verifies that semantic type and provider identity are not identity inputs.

## Next work

- #1000 builds the isolated harness after these contracts stabilize.
- #1001 may run a non-authoritative replay against immutable V6-A3 captures.
- #1002 prepares acceptance criteria and a draft preflight. Execution still requires separate explicit authorization.
