# Findings — Remaining Luna 8K Occurrence Omissions

**Source:** frozen `gpu7-gpt-6-luna-occurrence-v2-8k` run.
**Provider calls for this analysis:** 0.

## Scope

The diagnostic contains 17 rows:

- 14 `MODEL_OCCURRENCE_OMISSION`
- 2 `RESOLVED_WRONG_TYPE`
- 1 `MODEL_OMISSION` (the combined expression `Remote Procedure Call (RPC)`)

Sixteen rows have the same surface returned elsewhere; nine have a resolved model
mention that overlaps the missed Gold span.

## Hypothesis ranking

### 1. Surface-boundary / pluralization mismatch (dominant for `node`)

Most `node` misses are plural source forms such as `nodes`, `computing nodes`, or
`participating nodes`. The model returns the full plural surface and resolves it;
Gold annotates the singular substring `node` inside the plural token. These are
overlaps, not semantic omissions, and exact-span scoring treats them as misses.

This is a Gold-vs-model surface-boundary policy issue, not simply under-enumeration.

### 2. Heading vs definition and adjacent duplicates

The model sometimes returns a heading occurrence and omits the immediately following
definition occurrence (or vice versa): `RPC` in `1.4 Acronym: RPC`, `Raft` at
`**Raft** is a consensus algorithm`, and the later `Consensus` sentence. This is a
context/deduplication bias across adjacent occurrences.

### 3. Combined-expression splitting

The model splits `Remote Procedure Call (RPC)` into `Remote Procedure Call` and `RPC`
rather than returning the combined expression as one occurrence. The full phrase is
the sole whole-surface omission.

### 4. Type errors

`leader election` and one `log replication` occurrence are typed `Concept`; Gold
requires `Algorithm`.

## Recommended offline next step

Draft an occurrence-prompt v2 that explicitly covers:

- lexical occurrences in headings, tables, glossary rows, and captions;
- no deduplication between a heading and its definition;
- combined-expression boundaries;
- a surface-boundary policy for plural/inflected forms — either model returns the
  Gold-compatible base substring with a quote containing the full word, or Gold
  policy is revised in a future dataset.

Test prompt variants against synthetic fixtures first. Do not change Gold rev3 or
run another provider experiment without a new authorization.
