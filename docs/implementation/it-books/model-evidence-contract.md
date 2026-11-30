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

The model returns a chunk reference and semantic mentions only:

```json
{
  "chunk_id": "chunk-123",
  "mentions": [
    {"text": "Remote Procedure Call", "type": "Concept", "confidence": 0.96}
  ]
}
```

Rules:

- `chunk_id` must reference a known chunk.
- `text` is an exact source substring, without Markdown markup.
- `type` is the semantic class.
- `confidence` is optional, bounded `[0, 1]`.
- No offsets, hashes, source IDs, evidence records, or free-form reasoning.
- The model output schema is [`lexical-mentions-v1.schema.json`](../../../tools/it-books-synthetic/model_benchmark/contracts/lexical-mentions-v1.schema.json).

## 4. Deterministic evidence binder

[`evidence_binder.py`](../../../tools/it-books-synthetic/model_benchmark/evidence_binder.py)
resolves model mentions within the referenced chunk.

| Status | Meaning |
|---|---|
| `RESOLVED` | Exactly one occurrence; canonical UTF-16 span assigned. |
| `AMBIGUOUS` | More than one occurrence; candidate spans recorded, no guess. |
| `NOT_FOUND` | Text is absent from the referenced chunk. |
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

- `contracts/lexical-mentions-v1.schema.json` — model-facing JSON schema.
- `evidence_binder.py` — deterministic binder.
- `test_evidence_binder.py` — Unicode surrogate pairs, Markdown markup, tables,
  repeated terms, missing text, invalid chunks, chunk-window enforcement, and
  confidence preservation.

## 7. Next steps

1. Review and merge #1029.
2. #1030 adapts the GPU-7 runner: 16K output ceiling, exposed reasoning disabled,
   genuine structured-output enforcement, pre-call spend bounds, truncation and
   invalid-output rejection, and correct token/cost accounting.
3. Prepare a revised preflight and request a new owner authorization.
4. Only then run a new GPU-7 experiment against unchanged Gold v2 revision 3.

The previous two-call authorization is exhausted. Neither this contract nor its
tests authorize inference or spend.
