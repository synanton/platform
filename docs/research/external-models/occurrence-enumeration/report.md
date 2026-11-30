# Occurrence Enumeration Diagnosis (#1042)

**Status:** Offline diagnosis complete. No provider calls.
**Frozen baselines:** GLM and Luna run packages are unchanged.

## Why this investigation exists

The GPT-6 Luna extraction response was complete (`status=completed`, 252 of 16,384
output tokens, no `incomplete_details`). Truncation is therefore ruled out. Luna
resolved 8/8 returned mentions with 100% type accuracy, but recovered only 8 of 44
positive Gold occurrences.

Offline attribution showed:

- 7 whole-surface omissions;
- 25 additional-occurrence omissions;
- 4 surface-variant non-bindings;
- 6 out-of-scope occurrences.

The central failure is occurrence enumeration, not evidence binding.

## Synthetic diagnosis

The fixture contains 11 textual occurrences, including repeated `RPC`, `node`, and
`message` surfaces, a combined expression, a table, capitalization variants, and a
Unicode quote. It compares two synthetic model outputs:

| Variant | Returned | Candidate recall | Additional-occurrence recall | Type accuracy | Evidence resolution | False positives |
|---|---:|---:|---:|---:|---:|---:|
| Representative-only | 6 | 54.5% | 0% | 100% | 100% | 0 |
| Occurrence-complete | 11 | 100% | 100% | 100% | 100% | 0 |
| Invalid quote | 1 | 0% | 0% | n/a | 0% | 0 |

## Interpretation

The representative-only output reproduces Luna’s behavior: evidence binding and types
are good, but repeated occurrences are collapsed. An explicitly occurrence-complete
output reaches 100% recall without degrading type accuracy, evidence resolution, or
false-positive control.

The revised prompt must define the output unit as a textual occurrence, explicitly
forbid surface-level deduplication, require every occurrence in the bounded chunk, and
keep the combined-expression rule. The deterministic binder and Gold v2 revision 3 do
not need to change.

## Next

1. Use `occurrence-prompt-v1.txt` in a new Luna preflight.
2. Keep the contextual binder and Gold rev3 unchanged.
3. Run offline regression before requesting a new durable authorization.
4. Do not test another model until occurrence enumeration is accepted offline.

Artifacts: `diagnosis.json`, `synthetic-canonical.txt`, `occurrence-prompt-v1.txt`.
