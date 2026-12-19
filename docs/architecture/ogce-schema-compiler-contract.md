---
title: "OGCE Schema Compiler Contract (ontology release -> extraction schema + digest)"
status: "contract-for-implementation"
last_reviewed: "2026-12-19"
issue: "#827"
---

# OGCE Schema Compiler Contract

**Tracking:** [#827](https://github.com/synanton/platform/issues/827)
**Implementation:** [#832](https://github.com/synanton/platform/issues/832) (separate follow-up; no implementation is claimed here)
**Decision context:** [ADR-044](./decisions/adr-044-ontology-grounded-chunk-extraction.md)
**Digest authority:** [OGCE Digest Contract](./ogce-digest-contract.md) (#831)
**JSONL framing authority:** [#824/#825 JSONL structural-integrity contract](../implementation/it-books/p0-prompt-hydration.md), implemented by `JsonlLineParser`

## 1. Scope and boundary

This document defines the API contract for compiling a pinned ontology release into a
versioned, immutable extraction schema artifact and for consuming that artifact at the
model-adapter seam. It is contract-only:

- No compiler implementation, prompt tuning, inference, GPU, model, training, evaluation,
  frozen-gold, F1, gate, profile, UI, or production behavior is changed or claimed.
- Implementation belongs to #832. The existing IT Books P0 compiler
  (`java/extraction-compiler` / #902) is a domain-specific implementation precedent, not
  a substitute for this contract; its historical artifacts remain immutable.
- No new deployable, queue, database, or public service boundary is introduced (ADR-044
  decision 6). The compiler is a Syntology-owned module/callable; the adapter consumes
  its immutable artifact.

Normative words **MUST**, **MUST NOT**, **SHOULD**, and **MAY** have their usual RFC-2119
meaning for #832 and downstream consumers.

## 2. Input contract

A compile request pins an immutable ontology release and compiler/format versions:

```json
{
  "schema_format_version": "1.0.0",
  "compiler_version": "ogce-schema-compiler-0.1.0",
  "ontology_release": {
    "ontology_id": "it-books",
    "release_id": "47fe38f8-9f72-481b-826a-6c5b12a6027a",
    "release_digest": "<64 lowercase hex>",
    "ir_digest": "<64 lowercase hex>"
  },
  "ontology_ir": {
    "ontology": {"id": "it-books"},
    "classes": [],
    "relations": []
  }
}
```

Required rules:

- `schema_format_version` and `compiler_version` MUST be non-blank pinned version strings.
- `ontology_release` MUST identify an immutable release by `release_id`, not by a mutable
  `version` label. `ontology_release.version`, active-ontology aliases, environment paths,
  and caller-local state MUST NOT be inputs to compilation or the digest.
- `ontology_release.ontology_id`, `release_id`, `release_digest`, and `ir_digest` MUST be
  present; digests MUST be 64 lowercase hexadecimal SHA-256 characters.
- `ontology_ir` MUST be the immutable release's stored schema/materialization IR. The
  compiler MUST verify `ir_digest = canonical_sha256(ontology_ir)` and that the IR
  ontology identity matches `ontology_id`; a mismatch fails closed.
- The release lookup path MUST use the release ID read path (as in the existing Syntology
  release-by-ID API); it MUST NOT consult the active-ontology alias.
- The compiler MUST fail closed on malformed, contradictory, or unsupported ontology
  input (§6). It MUST NOT silently discard classes, properties, aliases, domains/ranges,
  or unsupported constructs to produce a partial artifact.
- There is no unversioned vocabulary or hard-coded class/predicate fallback. Any future
  compile profile (for example a subset) MUST be its own versioned request member included
  in canonical identity and reviewed before use; profiles are not part of v1.

## 3. Output contract: extraction schema artifact

The compiler emits one canonical JSON document (canonicalization in §4):

```json
{
  "schema_id": "synanton.extraction.schema",
  "schema_format_version": "1.0.0",
  "compiler_version": "ogce-schema-compiler-0.1.0",
  "ontology_release": {
    "ontology_id": "it-books",
    "release_id": "47fe38f8-9f72-481b-826a-6c5b12a6027a",
    "release_digest": "<64 lowercase hex>",
    "ir_digest": "<64 lowercase hex>"
  },
  "classes": [
    {
      "id": "Book",
      "label": "Book",
      "description": null,
      "aliases": ["volume"],
      "parents": ["Thing", "PartOfObject"]
    }
  ],
  "properties": [
    {
      "id": "AUTHORED_BY",
      "label": "authored by",
      "description": null,
      "aliases": [],
      "kind": "object",
      "domain": ["Book"],
      "range": "Author",
      "inverse_of": null
    }
  ],
  "line_schema": {
    "jsonl_contract_version": "synanton.extraction.jsonl/v1",
    "json_schema": {
      "$schema": "https://json-schema.org/draft/2020-12/schema",
      "type": "object",
      "oneOf": [
        {"$ref": "#/$defs/entityLine"},
        {"$ref": "#/$defs/relationLine"}
      ],
      "$defs": {}
    }
  },
  "schema_digest": "<64 lowercase hex>"
}
```

Normative output rules:

- `schema_id` MUST be `synanton.extraction.schema`.
- `classes` MUST contain every ontology class accepted by the compiler, with stable
  source `id` (not a label), `label`, `description` (string or `null`), normalized
  `aliases`, and sorted direct parent class IDs. `classes` MUST be sorted by `id`.
- `properties` MUST contain every accepted ontology property, with stable source `id`,
  `label`, `description` (string or `null`), normalized `aliases`, `kind`
  (`"object"` or `"datatype"`), sorted `domain` class IDs, `range` (class ID for object
  properties; datatype identifier for datatype properties), and `inverse_of` (string or
  `null`). `properties` MUST be sorted by `id`.
- Class/property IDs and domain/range references MUST be valid within the artifact:
  every referenced class/datatype MUST exist and MUST be supported; the subclass graph MUST
  be acyclic. Labels and aliases are prompt hints only and MUST NOT be used as IDs or as an
  unversioned lookup fallback.
- `line_schema.jsonl_contract_version` is the versioned JSONL seam. `json_schema` MUST be
  the JSON Schema (draft 2020-12) for one JSON object line, with:
  - entity line: `type="entity"`, required non-empty `surfaceForm` and `proposedType`,
    `proposedType` constrained to the artifact class IDs, optional numeric
    `charStart`/`charEnd`;
  - relation line: `type="relation"`, required non-empty `subjectForm`, `predicate`,
    `objectForm`, `evidenceQuote`, `predicate` constrained to artifact property IDs;
  - no additional unversioned type or predicate vocabulary. Domain/range compatibility is
    checked by the adapter after parsing because JSON Schema alone does not express
    ontology endpoint typing.
  - The line schema MUST be derived solely from the artifact content and MUST NOT contain
    timestamps, hostnames, absolute paths, deployment images, or run-specific values.
- `schema_digest` MUST be a 64-character lowercase hex SHA-256 of the canonical artifact
  payload excluding the `schema_digest` member (§4). Any consumer MUST verify it before
  use.
- No timestamps, environment paths, deployment image names, tokens, caller identity,
  run IDs, or other nondeterministic metadata may appear in the canonical artifact.

## 4. Canonicalization and digest

Canonical form follows #831 exactly:

- SHA-256 over UTF-8 bytes; lowercase hexadecimal, 64 characters; no prefix, salt,
  truncation, or alternate encoding.
- JSON object keys sorted lexicographically at every level; UTF-8; no insignificant
  whitespace; line endings LF.
- Semantic arrays have defined deterministic order: classes and properties by `id`;
  `aliases`, `parents`, `domain`, and type/predicate enum lists sorted lexicographically;
  JSON Schema arrays preserve their declared schema order.
- `schema_digest = sha256(canonical_json(artifact_without_schema_digest))`.
  The emitted artifact MUST include the digest; recomputing over the artifact with
  `schema_digest` removed MUST equal it. A mismatch is a hard failure, never repaired.
- `schema_format_version`, `compiler_version`, and the immutable ontology release identity
  (`ontology_id`, `release_id`, `release_digest`, `ir_digest`) are in the digest input.
  Mutable version/label strings, execution image, timestamps, tenant display metadata,
  and environment paths are excluded.
- Same pinned release + compiler version + schema format version => byte-identical
  artifact and same digest. A change to release content/identity, compiler version, or
  schema format version => new digest. A new canonicalization algorithm requires a new
  schema format/contract version, not a silent digest change.

## 5. Versioning and digest-transition semantics

- `schema_digest` is the authoritative schema generation key input. `schema_version`/
  labels are mutable display values and never prove identity.
- New ontology releases and compiler/schema-format changes produce new schema artifacts
  and generation identities. Historical extraction results and facts are not mutated;
  replay under a different schema creates a separate generation. Incompatible changes
  require re-extraction from persisted chunks.
- Extraction provenance and cache inputs MUST record both the schema label/version and
  `schema_digest`; the generation key MUST read the populated digest field, not use a
  null check or fallback to current schema. #831's null/legacy rule applies: a null
  historical digest means historical/unverified, never “same as current”; do not backfill
  by hashing current files. A recorded digest may be replayed only after verifying the
  recorded canonical artifact bytes.
- #832 MUST include tests for both the transitional-null historical case and populated
  generation-key case, plus the digest transitions in §7.

## 6. Structured errors and fail-closed behavior

Compiler/API errors MUST be structured and MUST NOT emit a partial artifact or mutate
prior artifacts. Error fields: stable `code`, human-readable `message`, optional `field`,
`ontology_id`, `release_id`, `release_digest`, `expected`, `actual`. Stable compiler
codes include:

| Code | Condition |
|---|---|
| `SCHEMA_REQUEST_INVALID` | Missing/blank required field, invalid digest shape, or invalid request shape |
| `SCHEMA_FORMAT_UNSUPPORTED` | Unknown `schema_format_version` |
| `COMPILER_VERSION_UNSUPPORTED` | Unknown compiler version |
| `ONTOLOGY_RELEASE_NOT_FOUND` | Pinned release cannot be resolved by release ID |
| `ONTOLOGY_RELEASE_DIGEST_MISMATCH` | Supplied release identity disagrees with resolved release |
| `ONTOLOGY_IR_DIGEST_MISMATCH` | Supplied IR bytes do not match `ir_digest` |
| `ONTOLOGY_ID_MISMATCH` | IR ontology identity disagrees with release ontology identity |
| `ONTOLOGY_IR_MALFORMED` | IR is not valid canonical input/parses incorrectly |
| `ONTOLOGY_DUPLICATE_ID` | Duplicate class/property ID |
| `ONTOLOGY_UNKNOWN_REFERENCE` | Unknown superclass, property domain/range, or inverse reference |
| `ONTOLOGY_SUBCLASS_CYCLE` | Class inheritance cycle |
| `ONTOLOGY_DATATYPE_UNSUPPORTED` | Datatype outside the supported validation set |
| `ONTOLOGY_CONSTRUCT_UNSUPPORTED` | Valid-looking ontology construct the v1 compiler cannot represent |

Adapter/consumer codes at the seam:

| Code | Condition |
|---|---|
| `SCHEMA_VERSION_REQUIRED` | Artifact or execution lacks a pinned schema format/compiler version |
| `SCHEMA_ARTIFACT_INVALID` | Artifact is not canonical valid JSON/shape |
| `SCHEMA_DIGEST_REQUIRED` | Artifact or provenance lacks `schema_digest` |
| `SCHEMA_DIGEST_MISMATCH` | Recomputed canonical digest differs from declared digest |
| `LINE_SCHEMA_UNSUPPORTED` | `jsonl_contract_version`/line schema dialect is unsupported |
| `JSONL_SCHEMA_REJECTED` | A JSONL line violates the schema/type/predicate constraints |

On `SCHEMA_DIGEST_MISMATCH`, the adapter MUST fail closed: do not render/use the prompt,
do not read or write a cache entry, and do not extract under the mismatched schema.
JSONL line-level failures map to the existing #824/#825 structural/semantic quarantine
reason taxonomy; no malformed line silently falls back to an unversioned vocabulary.

## 7. Adapter seam (named components)

The seam is explicit and unversioned fallback is forbidden:

```text
Pinned ontology release + compiler/schema versions
        │  compile (#827 contract; #832 implementation)
        ▼
ExtractionSchemaArtifact (canonical bytes + schema_digest)
        │  artifact/digest verification
        ├─► Schema-constrained prompt hydration (labels/aliases/allowed types/predicates)
        └─► LineSchema (embedded JSON Schema + jsonl_contract_version)
                     │  independent per-line validation
                     ▼
             JSONL model output -> JsonlLineParser / adapter admission
```

Adapter MUSTs:

1. Accept only a complete `ExtractionSchemaArtifact` with pinned
   `schema_format_version`, `compiler_version`, and verified `schema_digest`.
   Missing/unknown/unsupported artifact or digest fails closed.
2. Render the prompt vocabulary and allowed type/predicate lists solely from the
   verified artifact; record schema label/version and `schema_digest` in provenance and
   cache/generation identity. No hard-coded/unversioned vocabulary fallback.
3. Validate each non-empty JSONL line independently against the artifact's
   `line_schema.json_schema` and JSONL framing contract; enforce subject/object domain and
   range from `properties` after parsing; reject unknown types/predicates and
   out-of-domain/range relations rather than coercing them.
4. Preserve raw rejected lines/evidence per #824/#825; a rejected line does not mutate the
   artifact or imply vocabulary changes.

## 8. Test plan for #832 (implementation prerequisite)

1. **Determinism:** compile the same pinned fixture twice -> byte-identical canonical
   artifact and identical `schema_digest`; independent of input object key order,
   filesystem path, image, timestamp, or caller environment. Include #831 canonical
   digest vectors and at least one full artifact golden vector.
2. **Digest changes:** changed release ID/digest/IR -> new digest/generation; changed
   compiler version or schema format version -> new digest; changed mutable display label,
   execution image, timestamp, or path -> same digest; canonicalization change requires a
   new format version.
3. **Malformed/unsupported input:** cover every error code in §6, including missing
   release/identity, bad digest shape, unknown/active-label-only release, IR digest/id
   mismatch, duplicate IDs, unknown references, subclass cycle, unsupported datatype and
   unsupported construct. Assert structured error, no partial artifact, and no prior
   artifact mutation.
4. **Adapter seam/JSONL:** verify digest before prompt/render; digest mismatch fails
   closed with no cache read/write; unknown type/predicate and domain/range violations
   fail closed; line-schema `entity`/`relation` shapes and JSONL framing align with
   #824/#825 parser tests; provenance/cache/generation carry populated
   `schema_digest`; null historical digest is not treated as current or backfilled.
5. **Boundary:** tests use deterministic synthetic/offline fixtures only; no GPU, model
   call, frozen-gold, F1, gate, profile, or production path is a prerequisite.

## 9. Design-review checklist and closure boundary

Before #832 implementation, the implementing team must record review of this contract
against: release-by-ID input fetchability and digest verification; canonical artifact and
line-schema implementability; #831 digest-vector compatibility; structured error
behavior; adapter prompt/cache/provenance integration; and no-conflict with #824/#825
JSONL handling. #827 is closed only when this contract is merged **and** that design
review records the contract implementable as written. Any gap returns to #827 with a
specific required contract change; implementation remains #832.
