# Model-Facing Semantic Extraction and Deterministic Evidence Binding

**Status:** Proposed contract for #1029; implementation prototype and tests included.
**Dependency:** #1030 adapts the GPU-7 runner to this contract.
**Authorization:** No inference, provider spend, GPU allocation, K8S operation, or V6-A/V6-B execution.

## 1. Problem

The consumed GPU-7 `glm-5.3-flash` run returned `finish_reason=length`,
`message.content=null`, and 4,096 reasoning tokens. The model spent its output
budget reasoning about UTF-16 offsets and Markdown boundaries instead of returning
semantic candidates.

The correction is architectural: models provide semantic interpretation;
deterministic infrastructure owns structural processing, identity, offsets, and
evidence validation.

## 2. Responsibility separation

| Responsibility | Owner | LLM involvement |
|---|---|---|
| Document parsing and canonical text | SCEP | None |
| Chunking and structural hierarchy | Platform / deterministic chunker | None |
| Chunk identity and source references | Platform | None |
| Lexical mention discovery | LLM or deterministic lexical producer | Yes |
| Semantic classification | LLM | Yes |
| Concept normalization and ontology mapping | Semantic resolution stage | Yes, assisted by deterministic rules |
| Character offsets | Deterministic evidence binder | None |
| Source identity and provenance | Platform | None |
| Relationship validation | Deterministic validation + semantic producer | Yes, for interpretation |
| Gold comparison and scoring | Evaluation harness | None |

The model must never calculate UTF-16 offsets, hashes, source IDs, or provenance.

## 3. Model-facing contract

The contextual contract returns a chunk reference, semantic mentions, and one
verbatim evidence quote per mention:

```json
{
  "chunk_id": "canonical-full",
  "mentions": [
    {
      "text": "RPC",
      "type": "Concept",
      "confidence": 0.96,
      "evidence_quote": "Remote Procedure Call (RPC) is used to"
    }
  ]
}
```

Rules:

- `chunk_id` must reference a known chunk.
- `text` is an exact source substring, without Markdown markup.
- `type` is the semantic class.
- `confidence` is bounded `[0, 1]`.
- `evidence_quote` is an exact source substring containing `text`.
- No offsets, hashes, source IDs, evidence records, or free-form reasoning.
- Schemas: [`lexical-mentions-v1.schema.json`](../../../tools/it-books-synthetic/model_benchmark/contracts/lexical-mentions-v1.schema.json)
  and [`lexical-mentions-context-v1.schema.json`](../../../tools/it-books-synthetic/model_benchmark/contracts/lexical-mentions-context-v1.schema.json).

## 4. Deterministic evidence binder

[`evidence_binder.py`](../../../tools/it-books-synthetic/model_benchmark/evidence_binder.py)
resolves model mentions within the referenced chunk. The contextual binder first
locates the verbatim quote, then locates the target text inside that quote.

| Status | Meaning |
|---|---|
| `RESOLVED` | Exactly one target occurrence inside a unique quote; canonical UTF-16 span assigned. |
| `AMBIGUOUS` | Quote or target occurs more than once; candidate spans recorded, no guess. |
| `NOT_FOUND` | Text is absent from the referenced chunk. |
| `QUOTE_NOT_FOUND` | Evidence quote is missing or absent from the referenced chunk. |
| `TEXT_NOT_IN_QUOTE` | Target text is not inside the supplied quote. |
| `INVALID_CHUNK` | Unknown or invalid chunk reference. |

The binder owns canonical UTF-16 offsets and never performs best-effort guessing.
Markdown markup is not included in a resolved span. Table-cell text is resolved
inside the table chunk. Repeated text remains ambiguous unless the contract is
extended with deterministic context narrowing.

## 5. Two evaluation dimensions

Semantic quality and evidence quality are reported independently:

| Semantic result | Evidence result | Interpretation |
|---|---|---|
| Correct | Resolved | Success |
| Correct | Ambiguous | Semantic success, evidence unresolved |
| Correct | Not found | Model text not present in referenced chunk |
| Incorrect | Resolved | Valid span, incorrect semantic interpretation |
| Missing | N/A | Extraction recall failure |

Gold v2 exact occurrence identity and human-adjudicated spans remain authoritative.
The simpler model-facing contract does not weaken Gold or change revision 3.

## 6. Implementation and tests

- `contracts/lexical-mentions-v1.schema.json` — model-facing schema.
- `contracts/lexical-mentions-context-v1.schema.json` — contextual schema.
- `evidence_binder.py` — deterministic binder plus contextual quote binding.
- `test_evidence_binder.py` — Unicode surrogate pairs, Markdown markup, tables,
  repeated terms, quotes, missing text, invalid chunks, and chunk-window enforcement.
- `simulate_contextual_binding.py` — offline Gold-derived quote simulation.

## 6.1 Contextual binding simulation

Using verbatim quotes derived from Gold spans for binder testing only:

- 50/50 lexical occurrences resolved.
- 32/32 previously binder-ambiguous correct-type occurrences resolved.
- 44/44 positive occurrences resolved.
- 0 ambiguous, 0 quote-not-found, 0 text-not-in-quote.

This proves the binder can disambiguate repeated surfaces when given a unique
verbatim quote. It does not prove a model will produce such quotes.

## 7. Next steps

1. Review and merge #1029.
2. #1030 adapts the GPU-7 runner: 16K output ceiling, exposed reasoning disabled,
   genuine structured-output enforcement, pre-call spend bounds, truncation and
   invalid-output rejection, and correct token/cost accounting.
3. Prepare a revised preflight and request a new owner authorization.
4. Only then run a new GPU-7 experiment against unchanged Gold v2 revision 3.

The previous two-call authorization is exhausted. Neither this contract nor its
tests authorize inference or spend.
