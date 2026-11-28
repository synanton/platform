# V6-B Evidence, Identity, Ontology, and Provenance Contract

**Issue:** #999
**Parent:** #996
**Status:** DRAFT — contract/design only
**Execution status:** V6-A remains **FAILED**; V6-B execution is **NOT AUTHORIZED**
**Applies to:** V6-B evidence validation, identity verification, ontology resolution checks, and provenance acceptance
**Supersedes:** none. This document does not modify V6-A artifacts or acceptance.

---

## 0. Normative language and status vocabulary

The key words **MUST**, **MUST NOT**, **REQUIRED**, **SHALL**, and **SHALL NOT** are normative. A contract violation is fail-closed: no later evaluator, resolver, matcher, or persistence stage may promote an invalid record to a pass.

| Term | Meaning |
|---|---|
| `PRESENT` | Field exists, is well-formed, and is consistent with the authoritative value. |
| `NOT_APPLICABLE` | The field is genuinely outside the provider/stage contract. An explicit reason code is required. |
| `MISSING` | A required field is absent or null. |
| `UNKNOWN` | The field is applicable, but its value cannot be established. This is not a pass. |
| `MALFORMED` | The field exists but violates its type, format, or canonicalization rule. |
| `MISMATCHED` | The field is well-formed but conflicts with the authoritative identity. |
| `DEVIATION` | A declared, recorded environment difference that does not change content identity. Only permitted for ontology release UUID deviation. |

`PARTIAL` is a diagnostic outcome only. It is **not** a pass and MUST NOT satisfy a gate. `NOT_EVALUATED` and `BLOCKED` are also not passes.

---

## 1. Scope and authority

### 1.1 In scope

This contract defines:

- the minimum evidence required to accept a mention as evidence-backed;
- source, canonical, mention, execution, and ontology identity;
- ontology selection and release verification, including fail-closed behavior;
- extraction provenance completeness and `NOT_APPLICABLE` semantics;
- the evidence/provenance record schema and validation algorithm;
- the fail-closed matrix for missing, malformed, and mismatched fields;
- the required contract tests for #999.

### 1.2 Out of scope

The following remain out of scope and MUST NOT be inferred from this contract:

- authorization to execute V6-B;
- changes to frozen gold, fixture, ontology content, scoring, or historical run artifacts;
- production code, extraction behavior, or persistence schema changes;
- relation extraction acceptance, relation promotion, graph construction, or ontology promotion;
- reinterpretation or rescoring of run-v6a, run-v6a2, or run-v6a3;
- a decision that table mentions or structural headings are scored as lexical mentions.

Relation candidates remain `NOT_EVALUATED`. Graph writes remain zero.

---

## 2. Identity model

V6-B evidence is valid only when all identity layers below are independently verified. A value supplied by the extractor about itself is not authoritative.

| Layer | Identity | Authority | Fail-closed rule |
|---|---|---|---|
| Source | `(tenant_id, connector_id, source_id, resource_id)` plus `source_document_id`, `source_version_id`, `source_digest` | Source registry and registered source bytes | No registered version or digest mismatch → invalid |
| Canonical | `(projection_id, contract_id, contract_version, digest, canonical_text_id)` | SCEP canonical projection | Exactly one lossless `canonical-text` projection; no source-byte or re-rendered fallback |
| Mention | `(mention_id, provider_id, provider_version, extraction_execution_id, extraction_generation)` | Stable occurrence identity from the input contract, plus provider/run provenance | Missing or duplicate identity → invalid |
| Ontology | `(ontology_id, release_id, release_digest)` | Pinned fixture identity and immutable Syntology release | No tenant-default fallback; digest mismatch → fail |
| Execution | `(run_id, execution_id, timestamps, platform/extractor commits)` | Run manifest and operation record | Missing execution or run identity → fail |

Identity is content-first. Labels, filenames, active aliases, and mutable version strings are not identity proof.

---

## 3. Required input evidence

### 3.1 Source document identity and registered version

Every evidence record MUST carry the following source fields.

| Field | Requirement | Rule |
|---|---|---|
| `source.tenant_id` | REQUIRED | Must match the tenant that owns the registered source version. |
| `source.connector_id` | REQUIRED | Part of the source identity tuple. |
| `source.source_id` | REQUIRED | Stable source identity; not a display title. |
| `source.resource_id` | REQUIRED | Resource within the source identity. |
| `source.source_document_id` | REQUIRED | Stable document identity used by extraction. |
| `source.source_version_id` | REQUIRED | Immutable registered version ID. A filename, label, or caller-supplied revision string is not sufficient. |
| `source.source_digest` | REQUIRED | 64 lowercase hexadecimal SHA-256 of the registered source bytes. |
| `source.source_media_type` | REQUIRED | Declared media type used by extraction. |
| `source.registered_version_verified` | REQUIRED | Must be `true`. |
| `source.source_revision` | OPTIONAL | Additional registry revision identity, if exposed. |

Validation rules:

1. `source_version_id` MUST resolve to a registered source version.
2. The registered version’s content digest MUST equal `source_digest`.
3. The digest of the bytes actually supplied to extraction MUST equal `source_digest`.
4. Request, registry, and evidence `source_version_id` values MUST be identical. Any difference is `EVIDENCE_SOURCE_VERSION_MISMATCH`.
5. A local fixture path or local file hash MUST NOT substitute for a registered source version.
6. Source identity fields MUST be consistent with the canonical projection’s source identity fields.

### 3.2 Canonical projection identity and digest

V6-B consumes exactly one SCEP canonical projection. The following fields are REQUIRED.

| Field | Requirement | Rule |
|---|---|---|
| `canonical.projection_id` | REQUIRED | Must be exactly `canonical-text`. |
| `canonical.contract_id` | REQUIRED | Must be exactly `synanton.canonical-text`. |
| `canonical.contract_version` | REQUIRED | Must be the supported contract version, currently `1`. |
| `canonical.outcome` | REQUIRED | Must be `PROJECTION_OUTCOME_SUCCESS_LOSSLESS`. |
| `canonical.encoding` | REQUIRED | Must be `UTF-8`. |
| `canonical.digest` | REQUIRED | `sha256:` followed by 64 lowercase hexadecimal characters. |
| `canonical.canonical_text_id` | REQUIRED | Must be `ct-v1:<canonical.digest>`, for example `ct-v1:sha256:<hex>`. |
| `canonical.normalization_policy_id` | REQUIRED | Canonical normalization profile used before projection. |
| `canonical.normalization_policy_version` | REQUIRED | Immutable profile version. |
| `canonical.utf16_length` | REQUIRED | Length of the canonical text in UTF-16 code units. |
| `canonical.audit_text` | OPTIONAL | Non-authoritative derived text used for investigation only. |

Validation rules:

1. Exactly one canonical projection MUST be present. Zero → `EVIDENCE_CANONICAL_PROJECTION_MISSING`; more than one → `EVIDENCE_CANONICAL_PROJECTION_AMBIGUOUS`.
2. `canonical.digest` MUST be computed over the exact projection bytes emitted by SCEP, not over a re-rendered source, a chunk, a normalized copy, or a locally derived audit file.
3. `canonical_text_id` MUST be derived from `canonical.digest`. A mismatch is `EVIDENCE_CANONICAL_ID_MISMATCH`.
4. `utf16_length` MUST equal the number of UTF-16 code units in the decoded canonical text.
5. A locally derived audit text is not a canonical projection. If recorded, it MUST be labeled `audit_text.authoritative: false` and MUST NOT satisfy canonical identity. Substituting it for the projection digest is `EVIDENCE_CANONICAL_DERIVED_TEXT_SUBSTITUTION`.

**Run-v6a3 observation, non-normative:** the run evidence records SCEP projection digest `sha256:5b26f0b3…`, while the investigation’s derived audit text has digest `7eb08310…`. These are distinct artifacts. V6-B MUST bind the SCEP projection digest and MUST NOT treat the audit text as an alternative canonical identity.

### 3.3 Canonical span: half-open UTF-16 range

Every mention span MUST be a half-open range `[start, end)` in UTF-16 code units into the canonical projection.

| Field | Requirement | Rule |
|---|---|---|
| `span.unit` | REQUIRED | Must be `OFFSET_UNIT_UTF16_CODE_UNIT`. |
| `span.start` | REQUIRED | Integer, inclusive, `>= 0`. |
| `span.end` | REQUIRED | Integer, exclusive, `> start`. |
| `span.utf16_length` | REQUIRED | Derived as `end - start` and validated against the slice. |
| `span.mapping.source` | REQUIRED | `DIRECT_CANONICAL` or `CHUNK_RELATIVE`. |
| `span.mapping.chunk_id` | CONDITIONAL | Required when `mapping.source = CHUNK_RELATIVE`. |
| `span.mapping.mapping_policy_id` | CONDITIONAL | Required when `mapping.source = CHUNK_RELATIVE`. |
| `span.mapping.mapping_policy_version` | CONDITIONAL | Required when `mapping.source = CHUNK_RELATIVE`. |
| `span.mapping.mapping_status` | CONDITIONAL | Must be `EXACT`; anything else is invalid. |

Validation rules:

1. `start < end`; empty and reversed spans are `EVIDENCE_SPAN_INVALID`.
2. `0 <= start < end <= canonical.utf16_length`; otherwise `EVIDENCE_SPAN_OUT_OF_RANGE`.
3. `start` and `end` MUST fall on UTF-16 code-unit boundaries. A boundary that splits a surrogate pair is `EVIDENCE_SPAN_SPLIT_SURROGATE`.
4. Byte offsets, Unicode code-point offsets, and chunk-relative offsets MUST NOT be accepted as canonical offsets.
5. Chunk-relative offsets MUST be translated through an exact, recorded mapping from chunk text to the canonical slice. Arithmetic `chunk_start + charStart` is permitted only for an identity mapping where the chunk text is exactly equal to the canonical slice.
6. If a mention surface exists only in a chunk prefix outside the chunk’s canonical range, it is `UNMAPPED_CHUNK_PREFIX` and MUST be invalid. It MUST NOT be clipped or silently remapped.
7. The mapping policy ID and version MUST be recorded so the mapping is reproducible.

### 3.4 Surface equality against the canonical slice

`mention.surface` MUST equal the canonical slice decoded from the UTF-16 span exactly.

Validation rules:

1. Surface equality is ordinal, case-sensitive, and whitespace-sensitive.
2. Trimming, case folding, Unicode normalization, quote normalization, and whitespace collapsing MUST NOT be applied during evidence validation.
3. A difference of one character, one normalization form, or one whitespace character is `EVIDENCE_SURFACE_MISMATCH`.
4. Matching normalization MAY be used by a separate matching layer, but it MUST be recorded as matching policy and MUST NOT make invalid evidence valid.
5. An empty or missing surface is `EVIDENCE_SURFACE_MISSING`.

### 3.5 Mention producer, execution, generation, and mention identity

Every mention MUST carry the following.

| Field | Requirement | Rule |
|---|---|---|
| `mention.mention_id` | REQUIRED | Stable occurrence identity per `input-contract.md` §8: `v6b:mention:<64 lowercase hex>`. It MUST NOT be a provider-generated UUID. |
| `mention.producer.provider_id` | REQUIRED | Example: `regex`. |
| `mention.producer.provider_version` | REQUIRED | Immutable provider or commit identity. |
| `mention.producer.engine_impl` | REQUIRED | Implementation class or adapter identity. |
| `mention.producer.engine_version` | REQUIRED | Immutable engine version or commit. |
| `mention.extraction_execution_id` | REQUIRED | Must equal the declared execution identity for the evidence record. |
| `mention.extraction_generation` | REQUIRED | Must equal the declared generation for the evidence record. |
| `mention.source_version_id` | REQUIRED | Must equal `source.source_version_id`. |

The mention identity tuple is:

```text
(mention_id, provider_id, provider_version,
 extraction_execution_id, extraction_generation)
```

`mention_id` is the stable occurrence identity defined in `input-contract.md` §8. Provider and execution fields are provenance bindings; they do not create the occurrence identity. A provider-generated UUID may be retained as a separate provider record ID, but it MUST NOT replace `mention_id`.

A duplicate tuple is `EVIDENCE_MENTION_ID_DUPLICATE`. A missing tuple member is `EVIDENCE_MENTION_ID_MISSING` or `EVIDENCE_EXECUTION_MISSING`.

`mention_id` is an evaluation identity, not a persistence primary key.

### 3.6 Semantic type and context qualifiers

Every mention MUST carry a semantic type and context qualifiers.

| Field | Requirement | Rule |
|---|---|---|
| `semantic.type_id` | REQUIRED | Case-sensitive type identifier declared by the resolved ontology release. |
| `semantic.type_namespace` | REQUIRED | Must equal the resolved `ontology_id`. |
| `semantic.context.producer_track` | REQUIRED | One of `STRUCTURAL`, `METADATA`, `LEXICAL`, `TABLE`. |
| `semantic.context.chunk_id` | REQUIRED | Must identify the chunk that produced or contains the mention context. |
| `semantic.context.section_path` | REQUIRED | Must match the chunk’s section path. |
| `semantic.context.heading_level` | REQUIRED | Integer matching the chunk heading level. |
| `semantic.context.context_kind` | REQUIRED | `BODY_TEXT`, `HEADING`, `TABLE`, `METADATA`, or `CODE`. |
| `semantic.context.table_cell` | CONDITIONAL | Required when `context_kind = TABLE`; otherwise omitted or `NOT_APPLICABLE`. |
| `semantic.context.negated` | REQUIRED | Boolean; indicates explicit negation in the source context. |
| `semantic.context.language` | OPTIONAL | Omit if not declared; do not use `UNKNOWN`. |

Validation rules:

1. `type_id` MUST be declared by the resolved ontology release. An undeclared type is `EVIDENCE_TYPE_INVALID`.
2. A `STRUCTURAL` type produced by a `LEXICAL` provider is `EVIDENCE_CROSS_TRACK_TYPE_MISMATCH`.
3. A metadata label or metadata value produced as a `LEXICAL` mention where the metadata policy forbids it is `EVIDENCE_METADATA_LEAKAGE`.
4. `TABLE` mentions are declared but their lexical scoring scope is an owner decision. If table mentions are out of V6-B lexical scope, they MUST be `OUT_OF_SCOPE`, not counted as false positives.
5. `producer_track` is part of evidence. It is not a cosmetic annotation.

### 3.7 Minimum evidence summary

| Evidence group | Minimum required fields | Cannot be `NOT_APPLICABLE` |
|---|---|---|
| Source | identity tuple, document ID, version ID, digest, media type, registered verification | Yes |
| Canonical | projection ID, contract ID/version, outcome, encoding, digest, canonical text ID, normalization, UTF-16 length | Yes |
| Span | unit, start, end, mapping source/status | Yes |
| Surface | exact surface string | Yes |
| Mention | mention ID, producer, execution, generation | Yes |
| Semantic | type ID, namespace, producer track, chunk, section path, heading level, context kind, negation | Type and context fields: yes |
| Ontology | ontology ID, release ID, release digest | Yes |
| Provenance | provider, resolver, config digest, matching policy, normalization policy, identities, execution, timestamps | Config, policies, identities, execution: yes |

---

## 4. Ontology identity

### 4.1 Identity tuple

Ontology identity is the tuple:

```text
(ontology_id, release_id, release_digest)
```

| Component | Authority | Meaning |
|---|---|---|
| `ontology_id` | Explicit namespace | Logical ontology, for example `it-books`. It is not a tenant default. |
| `release_id` | Immutable per-release UUID | Deployment/activation identity for a specific release. |
| `release_digest` | 64 lowercase hexadecimal SHA-256 of the canonical release manifest | Content identity. This is authoritative for ontology content. |

A mutable `version` or `label` is never proof of content identity.

The evidence record MUST carry a `pinned_expected` identity supplied by the frozen fixture/gold contract:

```json
{
  "pinned_expected": {
    "ontology_id": "it-books",
    "release_id": "47fe38f8-9f72-481b-826a-6c5b12a6027a",
    "release_digest": "3a4a5edf876792ac92fa63494bd7181e4d8eb3826fb70e6fe4112d796be3831c"
  }
}
```

The resolver’s response MUST NOT be used as its own expected value. A missing pinned expected identity is `ONTOLOGY_PIN_MISSING`.

### 4.2 Explicit selection; no tenant-default fallback

The resolver MUST receive an explicit `ontology_id`. If `ontology_id` is absent, the resolver MUST return `ONTOLOGY_SELECTION_MISSING` and MUST NOT query the tenant’s default active release.

The following are contract violations:

- falling back to the tenant default ontology, including `supply-chain`;
- treating “no ontology requested” as “use whatever is active”;
- selecting an active release for a different `ontology_id`;
- using the active alias as proof of content identity;
- accepting a resolver response without comparing it to the pinned expected identity.

Normative resolution algorithm:

```text
resolve(request, pinned_expected, policy):
  if request.ontology_id is absent:
      fail ONTOLOGY_SELECTION_MISSING          # no default lookup
  if pinned_expected is absent:
      fail ONTOLOGY_PIN_MISSING

  if request.selection_mode == IMMUTABLE_RELEASE_ID:
      if request.release_id is absent:
          fail ONTOLOGY_RELEASE_ID_MISSING
      resolved = read_release_by_id(request.release_id)
  elif request.selection_mode == ACTIVE_BY_ONTOLOGY:
      resolved = active_release_for(request.ontology_id)
      if resolved is absent:  fail ONTOLOGY_RELEASE_ABSENT
      if resolved is multiple: fail ONTOLOGY_RELEASE_AMBIGUOUS
  else:
      fail ONTOLOGY_SELECTION_MODE_INVALID

  if resolved.ontology_id != pinned_expected.ontology_id:
      fail ONTOLOGY_ID_MISMATCH
  if resolved.release_digest is absent or malformed:
      fail ONTOLOGY_RELEASE_DIGEST_MISSING
  if resolved.release_digest != pinned_expected.release_digest:
      fail ONTOLOGY_RELEASE_DIGEST_MISMATCH

  if resolved.release_id != pinned_expected.release_id:
      require a declared ENVIRONMENT_RELEASE_UUID_DEVIATION
      with both release IDs and the matching digest
      else fail ONTOLOGY_RELEASE_ID_DEVIATION_UNDECLARED

  if resolved.active is false and policy.allow_inactive_release is not true:
      fail ONTOLOGY_RELEASE_INACTIVE

  return PASS, or PASS_WITH_RECORDED_DEVIATION
```

### 4.3 Absent, inactive, mismatched, or ambiguous

| Condition | Code | Outcome |
|---|---|---|
| `ontology_id` absent | `ONTOLOGY_SELECTION_MISSING` | `BLOCKED` |
| `ontology_id` unknown | `ONTOLOGY_NOT_FOUND` | `BLOCKED` |
| Pinned expected identity absent | `ONTOLOGY_PIN_MISSING` | `BLOCKED` |
| Requested release absent | `ONTOLOGY_RELEASE_ABSENT` | `BLOCKED` |
| Multiple active releases for the ontology | `ONTOLOGY_RELEASE_AMBIGUOUS` | `BLOCKED` |
| Release inactive and inactive replay not authorized | `ONTOLOGY_RELEASE_INACTIVE` | `BLOCKED` |
| Release inactive and explicitly authorized for immutable replay | `ONTOLOGY_RELEASE_INACTIVE_REPLAY` | `PASS_WITH_RECORDED_DEVIATION` |
| Release digest missing or malformed | `ONTOLOGY_RELEASE_DIGEST_MISSING` | `FAIL` |
| Release digest differs from pinned digest | `ONTOLOGY_RELEASE_DIGEST_MISMATCH` | `FAIL` |
| Resolved `ontology_id` differs from pinned `ontology_id` | `ONTOLOGY_ID_MISMATCH` | `FAIL` |
| Release UUID differs, digest matches, deviation undeclared | `ONTOLOGY_RELEASE_ID_DEVIATION_UNDECLARED` | `FAIL` |
| Release UUID differs, digest matches, deviation declared | `ONTOLOGY_RELEASE_ID_DEVIATION_RECORDED` | `PASS_WITH_RECORDED_DEVIATION` |
| Resolver attempts tenant-default fallback | `ONTOLOGY_DEFAULT_FALLBACK_FORBIDDEN` | `FAIL` |
| Selection mode not recognized | `ONTOLOGY_SELECTION_MODE_INVALID` | `FAIL` |

`BLOCKED` is not a pass and not a quality measurement. It means the prerequisite for evaluation was absent.

### 4.4 Release UUID deviation versus content digest identity

These are separate dimensions and MUST NOT be conflated.

| Dimension | Field | Authoritative for content? | Mismatch behavior |
|---|---|---|---|
| Ontology namespace | `ontology_id` | Yes | Fail. A digest from another ontology is not this ontology. |
| Release content | `release_digest` | Yes | Fail. Never repair by hashing current files. |
| Release deployment | `release_id` | No; per-activation UUID | Record as a declared environment deviation if the digest matches. Undeclared deviation fails. |
| Release label | `version` / `label` | No | Record only. Never use as proof. |

A release UUID difference with an identical `ontology_id` and `release_digest` is an **environment release-UUID deviation**, not a content mismatch. It MAY be accepted only when:

1. `ontology_id` matches the pinned expected identity;
2. `release_digest` matches the pinned expected digest;
3. an `environment_deviations` entry declares `ENVIRONMENT_RELEASE_UUID_DEVIATION`;
4. the entry records both the pinned and resolved release IDs, the matching digest, and the approval reference.

The result is `PASS_WITH_RECORDED_DEVIATION`, not a clean `PASS`.

**Run-v6a3 observation, non-normative:** pinned release `47fe38f8…` and active release `7f627815…` share digest `3a4a5edf…`. Under this contract that is a recordable environment UUID deviation with matching content identity. It MUST be machine-readable in the evidence record, not only prose in a preflight document.

A release UUID match with a digest mismatch is also a failure. Immutability means the same UUID cannot legitimately change content.

---

## 5. Provenance

### 5.1 Required provenance fields

Every evidence record MUST carry the following provenance. Provenance is part of the evidence, not a narrative appendix.

| Area | Field | Requirement | Rule |
|---|---|---|---|
| Provider | `provider.id` | REQUIRED | Immutable provider identifier. |
| Provider | `provider.version` | REQUIRED | Immutable provider version or commit. |
| Resolver | `ontology_resolver.impl` | REQUIRED | Implementation identity. |
| Resolver | `ontology_resolver.version` | REQUIRED | Immutable version or commit. |
| Resolver | `canonical_resolver.impl` | CONDITIONAL | Required when canonical resolution runs; otherwise explicit `NOT_APPLICABLE`. |
| Resolver | `canonical_resolver.version` | CONDITIONAL | Same rule. |
| Configuration | `configuration.digest` | REQUIRED | `sha256:<64 lowercase hex>` over the effective extraction configuration. |
| Configuration | `configuration.canonicalization_version` | REQUIRED | Must be `json-v1:sorted-keys,utf8,no-whitespace,sha256`. |
| Configuration | `configuration.scope` | REQUIRED | Declared list of behavior-affecting settings included in the digest. |
| Matching | `matching_policy.id` | REQUIRED | Policy identity. |
| Matching | `matching_policy.version` | REQUIRED | Immutable version. |
| Matching | `matching_policy.digest` | OPTIONAL | Required if the policy is content-addressed. |
| Normalization | `normalization.canonical.policy_id` | REQUIRED | Canonical text normalization. |
| Normalization | `normalization.canonical.version` | REQUIRED | Immutable version. |
| Normalization | `normalization.matching.policy_id` | REQUIRED | Surface/alias matching normalization. |
| Normalization | `normalization.matching.version` | REQUIRED | Immutable version. |
| Ontology | `ontology_release.ontology_id` | REQUIRED | Must equal resolved ontology ID. |
| Ontology | `ontology_release.release_id` | REQUIRED | Resolved immutable release UUID. |
| Ontology | `ontology_release.release_digest` | REQUIRED | Resolved content digest. |
| Source | `source_identity.source_document_id` | REQUIRED | Must equal source document identity. |
| Source | `source_identity.source_version_id` | REQUIRED | Must equal registered source version. |
| Source | `source_identity.source_digest` | REQUIRED | Must equal source content digest. |
| Canonical | `canonical_identity.projection_id` | REQUIRED | Must equal `canonical-text`. |
| Canonical | `canonical_identity.digest` | REQUIRED | Must equal canonical projection digest. |
| Canonical | `canonical_identity.canonical_text_id` | REQUIRED | Must equal canonical text ID. |
| Execution | `execution.run_id` | REQUIRED | Benchmark run identity. |
| Execution | `execution.execution_id` | REQUIRED | Extraction execution identity. |
| Execution | `execution.extraction_generation` | REQUIRED | Generation identity. |
| Timestamps | `timestamps.started_at` | REQUIRED | RFC 3339 UTC with `Z`. |
| Timestamps | `timestamps.completed_at` | REQUIRED | RFC 3339 UTC with `Z`; not earlier than start. |
| Timestamps | `timestamps.recorded_at` | REQUIRED | RFC 3339 UTC with `Z`; not earlier than completion. |
| Build | `build.platform_commit` | REQUIRED | Must match authorized platform commit. |
| Build | `build.extractor_commit` | REQUIRED | Must match authorized extractor commit. |
| Build | `build.image_digest` | OPTIONAL | Record when available; not a semantic input. |
| LLM | `prompt_version`, `prompt_compiled_digest`, `prompt_rendered_digest` | CONDITIONAL | Required for LLM providers; explicit `NOT_APPLICABLE` for deterministic providers. |
| LLM | `model_id`, `model_revision`, `schema_version`, `schema_digest`, `finish_reason` | CONDITIONAL | Required for LLM providers; explicit `NOT_APPLICABLE` for deterministic providers. |
| LLM | `gateway_request_id`, `gateway_execution_id` | CONDITIONAL | Required when a gateway is used; otherwise explicit `NOT_APPLICABLE`. |

### 5.2 `NOT_APPLICABLE` versus missing, unknown, and malformed

`NOT_APPLICABLE` is a positive statement that the provider or stage contract does not define the field. It is not a synonym for “absent,” “null,” “empty,” or “unknown.”

| Situation | Stored form | Validator state | Gate effect |
|---|---|---|---|
| Genuinely inapplicable | Key in `not_applicable` map with a reason code | `NOT_APPLICABLE` | Allowed only for allowlisted fields |
| Required field absent | Field absent or null | `MISSING` | `FAIL` |
| Applicable field unresolved | `"unknown"`, null, or empty sentinel | `UNKNOWN` | `FAIL` |
| Field present but malformed | Bad type/format | `MALFORMED` | `FAIL` |
| Field present but inconsistent | Well-formed wrong value | `MISMATCHED` | `FAIL` |
| Declared UUID environment deviation | Value plus deviation entry | `DEVIATION` | Conditional pass with record |

The following are always applicable and MUST NOT be `NOT_APPLICABLE`:

- source identity, source version, source digest;
- canonical projection identity, canonical digest, canonical text ID;
- span unit, start, end;
- mention ID, producer, execution, generation;
- semantic type and context;
- ontology ID, release ID, release digest;
- configuration digest, matching policy, normalization policy;
- run ID, execution ID, timestamps.

Allowlisted `NOT_APPLICABLE` cases:

| Field group | Reason code | Permitted when |
|---|---|---|
| LLM prompt/schema/gateway fields | `DETERMINISTIC_PROVIDER_NO_LLM_CALL` | Provider is deterministic and makes no LLM call. |
| `canonical_resolver.*` | `STAGE_NOT_IN_SCOPE` | Canonical resolution is explicitly outside the authorized stage. |
| `span.mapping_policy_version` | `DIRECT_CANONICAL_OFFSET` | Provider emits canonical offsets directly with no chunk-relative mapping. |
| `context.table_cell` | `NOT_A_TABLE_MENTION` | Mention is not from a table. |

### 5.3 Configuration, matching, and normalization identity

`configuration.digest` MUST be computed over deterministic UTF-8 JSON of the effective extraction configuration:

- provider and engine identity;
- ontology selection and pinned release identity;
- chunk strategy;
- matching policy ID/version;
- canonical and matching normalization policy ID/version;
- feature flags that affect extraction;
- model/prompt/schema identity when applicable.

The canonical JSON form SHALL use recursively sorted object keys, preserved array order, UTF-8 encoding, no insignificant whitespace, and lowercase SHA-256. Timestamps, hostnames, absolute paths, secrets, tokens, and deployed image tags MUST be excluded. The deployed image digest MAY be recorded separately in `build.image_digest` but MUST NOT enter `configuration.digest`.

`matching_policy.version` and `normalization.matching.version` are independent of `normalization.canonical.version`. A change to matching or normalization behavior requires a new version. Silent policy changes are contract violations.

A recorded configuration digest that does not equal a recomputation from the recorded effective configuration is `PROVENANCE_CONFIG_DIGEST_MISMATCH`.

### 5.4 SCEP descriptor `schema_digest` is separate

The SCEP payload descriptor’s `schema_digest` is a SCEP serialization field. It is not the extraction schema provenance field and not the prompt/schema identity of the mention provider.

Rules:

1. Record the SCEP descriptor `schema_digest` verbatim under `provenance.scep_descriptor.schema_digest`.
2. An empty string is a separate SCEP finding, tracked as content_extractor #32. It MUST NOT be reported as `NOT_APPLICABLE`.
3. It MUST NOT be used as `provenance.schema_digest`.
4. For a deterministic regex provider, extraction `schema_digest` is `NOT_APPLICABLE` with `DETERMINISTIC_PROVIDER_NO_LLM_CALL`; the empty SCEP descriptor value does not change that classification.

---

## 6. Evidence/provenance schema and validation rules

### 6.1 Normative envelope

The following is the normative shape. `NOT_APPLICABLE` fields appear only in the `not_applicable` map. Null is never used for `NOT_APPLICABLE`.

```json
{
  "contract": {
    "id": "v6b-evidence-v1",
    "version": 1
  },
  "run": {
    "run_id": "synthetic-ingestion-v1-run6a3",
    "execution_id": "1582429b-a059-400b-b41c-1f2ca1a1313a",
    "extraction_generation": "b23ed587-7fea-4e10-94df-605d1df63937",
    "started_at": "2026-11-28T18:19:45.360Z",
    "completed_at": "2026-11-28T18:19:46.540Z",
    "platform_commit": "6308462b5b3ebf8805f31a80ccb755011d77163e",
    "extractor_commit": "c58a097c3a6bb0744b3ea929a5a8a5512375d72e"
  },
  "source": {
    "tenant_id": "synthetic-ingestion",
    "connector_id": "upload",
    "source_id": "synthetic-distributed-systems-primer-v1",
    "resource_id": "distributed-systems-primer.md",
    "source_document_id": "73ca6582-709d-5239-a870-16bf2a22f021",
    "source_version_id": "6937e6eb-0f26-570d-aed0-76b37c91cde1",
    "source_digest": "db4f2e992df82deb62578b0245eed4e99c04cb6bc16c88674820fbcb73add063",
    "source_media_type": "text/markdown",
    "registered_version_verified": true
  },
  "canonical": {
    "projection_id": "canonical-text",
    "contract_id": "synanton.canonical-text",
    "contract_version": "1",
    "outcome": "PROJECTION_OUTCOME_SUCCESS_LOSSLESS",
    "encoding": "UTF-8",
    "digest": "sha256:5b26f0b3e7708d4f9ec57bbc7134ed5144a4d9674a044b50ac188731f4ed30cf",
    "canonical_text_id": "ct-v1:sha256:5b26f0b3e7708d4f9ec57bbc7134ed5144a4d9674a044b50ac188731f4ed30cf",
    "normalization_policy_id": "p1-markdown",
    "normalization_policy_version": "1",
    "utf16_length": 2833
  },
  "ontology": {
    "pinned_expected": {
      "ontology_id": "it-books",
      "release_id": "47fe38f8-9f72-481b-826a-6c5b12a6027a",
      "release_digest": "3a4a5edf876792ac92fa63494bd7181e4d8eb3826fb70e6fe4112d796be3831c"
    },
    "requested": {
      "ontology_id": "it-books",
      "selection_mode": "ACTIVE_BY_ONTOLOGY"
    },
    "resolved": {
      "ontology_id": "it-books",
      "release_id": "7f627815-b9f8-43a0-8785-751188e7d944",
      "release_digest": "3a4a5edf876792ac92fa63494bd7181e4d8eb3826fb70e6fe4112d796be3831c",
      "active": true
    },
    "verification": {
      "ontology_id_matches_pinned": true,
      "release_digest_matches_pinned": true,
      "release_id_matches_pinned": false,
      "deviation_code": "ENVIRONMENT_RELEASE_UUID_DEVIATION"
    }
  },
  "mention": {
    "mention_id": "v6b:mention:0000000000000000000000000000000000000000000000000000000000000000",
    "surface": "RPC",
    "span": {
      "unit": "OFFSET_UNIT_UTF16_CODE_UNIT",
      "start": 1222,
      "end": 1225,
      "utf16_length": 3,
      "mapping": {
        "source": "CHUNK_RELATIVE",
        "chunk_id": "gold:chunk:section-1-4",
        "mapping_policy_id": "chunk-to-canonical",
        "mapping_policy_version": "1",
        "mapping_status": "EXACT"
      }
    },
    "producer": {
      "provider_id": "regex",
      "provider_version": "c58a097c3a6bb0744b3ea929a5a8a5512375d72e",
      "engine_impl": "RegexExtractorAdapter",
      "engine_version": "c58a097c3a6bb0744b3ea929a5a8a5512375d72e"
    },
    "extraction_execution_id": "1582429b-a059-400b-b41c-1f2ca1a1313a",
    "extraction_generation": "b23ed587-7fea-4e10-94df-605d1df63937",
    "source_version_id": "6937e6eb-0f26-570d-aed0-76b37c91cde1",
    "semantic": {
      "type_id": "Concept",
      "type_namespace": "it-books",
      "context": {
        "producer_track": "LEXICAL",
        "chunk_id": "gold:chunk:section-1-4",
        "section_path": "Distributed Systems: A Short Technical Primer > 1.4 Acronym: RPC",
        "heading_level": 3,
        "context_kind": "BODY_TEXT",
        "negated": false
      }
    }
  },
  "provenance": {
    "provider": {
      "id": "regex",
      "version": "c58a097c3a6bb0744b3ea929a5a8a5512375d72e"
    },
    "ontology_resolver": {
      "impl": "OntologyReleaseResolver",
      "version": "1"
    },
    "configuration": {
      "digest": "sha256:0000000000000000000000000000000000000000000000000000000000000000",
      "canonicalization_version": "json-v1:sorted-keys,utf8,no-whitespace,sha256",
      "scope": [
        "provider",
        "ontology_selection",
        "chunk_strategy",
        "matching_policy",
        "normalization_policy",
        "feature_flags"
      ]
    },
    "matching_policy": {
      "id": "v6b-mention-match",
      "version": "1"
    },
    "normalization": {
      "canonical": {
        "policy_id": "p1-markdown",
        "version": "1"
      },
      "matching": {
        "policy_id": "v6b-surface-match",
        "version": "1"
      }
    },
    "ontology_release": {
      "ontology_id": "it-books",
      "release_id": "7f627815-b9f8-43a0-8785-751188e7d944",
      "release_digest": "3a4a5edf876792ac92fa63494bd7181e4d8eb3826fb70e6fe4112d796be3831c"
    },
    "source_identity": {
      "source_document_id": "73ca6582-709d-5239-a870-16bf2a22f021",
      "source_version_id": "6937e6eb-0f26-570d-aed0-76b37c91cde1",
      "source_digest": "db4f2e992df82deb62578b0245eed4e99c04cb6bc16c88674820fbcb73add063"
    },
    "canonical_identity": {
      "projection_id": "canonical-text",
      "digest": "sha256:5b26f0b3e7708d4f9ec57bbc7134ed5144a4d9674a044b50ac188731f4ed30cf",
      "canonical_text_id": "ct-v1:sha256:5b26f0b3e7708d4f9ec57bbc7134ed5144a4d9674a044b50ac188731f4ed30cf"
    },
    "execution": {
      "run_id": "synthetic-ingestion-v1-run6a3",
      "execution_id": "1582429b-a059-400b-b41c-1f2ca1a1313a",
      "extraction_generation": "b23ed587-7fea-4e10-94df-605d1df63937"
    },
    "timestamps": {
      "started_at": "2026-11-28T18:19:45.360Z",
      "completed_at": "2026-11-28T18:19:46.540Z",
      "recorded_at": "2026-11-28T18:19:47.000Z"
    },
    "build": {
      "platform_commit": "6308462b5b3ebf8805f31a80ccb755011d77163e",
      "extractor_commit": "c58a097c3a6bb0744b3ea929a5a8a5512375d72e"
    }
  },
  "environment_deviations": [
    {
      "code": "ENVIRONMENT_RELEASE_UUID_DEVIATION",
      "field": "ontology.resolved.release_id",
      "pinned_release_id": "47fe38f8-9f72-481b-826a-6c5b12a6027a",
      "resolved_release_id": "7f627815-b9f8-43a0-8785-751188e7d944",
      "release_digest": "3a4a5edf876792ac92fa63494bd7181e4d8eb3826fb70e6fe4112d796be3831c",
      "approval_ref": "preflight:run-v6a3"
    }
  ],
  "not_applicable": {
    "provenance.prompt_version": "DETERMINISTIC_PROVIDER_NO_LLM_CALL",
    "provenance.prompt_compiled_digest": "DETERMINISTIC_PROVIDER_NO_LLM_CALL",
    "provenance.prompt_rendered_digest": "DETERMINISTIC_PROVIDER_NO_LLM_CALL",
    "provenance.model_id": "DETERMINISTIC_PROVIDER_NO_LLM_CALL",
    "provenance.model_revision": "DETERMINISTIC_PROVIDER_NO_LLM_CALL",
    "provenance.schema_version": "DETERMINISTIC_PROVIDER_NO_LLM_CALL",
    "provenance.schema_digest": "DETERMINISTIC_PROVIDER_NO_LLM_CALL",
    "provenance.finish_reason": "DETERMINISTIC_PROVIDER_NO_LLM_CALL",
    "provenance.gateway_request_id": "DETERMINISTIC_PROVIDER_NO_LLM_CALL",
    "provenance.gateway_execution_id": "DETERMINISTIC_PROVIDER_NO_LLM_CALL",
    "provenance.canonical_resolver": "STAGE_NOT_IN_SCOPE"
  }
}
```

Illustrative values are taken from run-v6a3 where available. Their presence does not constitute V6-B authorization or an acceptance claim.

### 6.2 Field rules

| Path | Type | Requirement | Rule |
|---|---|---|---|
| `contract.id` | String | REQUIRED | Must be `v6b-evidence-v1`. |
| `contract.version` | Integer | REQUIRED | Must be `1`. |
| `run.run_id` | String | REQUIRED | Non-empty; unique run identity. |
| `run.execution_id` | String | REQUIRED | Non-empty; must equal mention and provenance execution ID. |
| `run.extraction_generation` | String | REQUIRED | Non-empty; must equal mention and provenance generation. |
| `run.started_at`, `run.completed_at` | String | REQUIRED | RFC 3339 UTC with `Z`; start ≤ completion. |
| `run.platform_commit`, `run.extractor_commit` | String | REQUIRED | Must match authorized commits. |
| `source.*` | Object | REQUIRED | Per §3.1. |
| `source.source_digest` | String | REQUIRED | 64 lowercase hex. |
| `canonical.*` | Object | REQUIRED | Per §3.2. |
| `canonical.digest` | String | REQUIRED | `sha256:` plus 64 lowercase hex. |
| `canonical.canonical_text_id` | String | REQUIRED | `ct-v1:<canonical.digest>`. |
| `canonical.utf16_length` | Integer | REQUIRED | `>= 0`. |
| `ontology.pinned_expected.*` | Object | REQUIRED | Per §4.1; source must be the frozen fixture/gold contract. |
| `ontology.requested.ontology_id` | String | REQUIRED | Non-empty; no default fallback. |
| `ontology.requested.selection_mode` | Enum | REQUIRED | `IMMUTABLE_RELEASE_ID` or `ACTIVE_BY_ONTOLOGY`. |
| `ontology.requested.release_id` | String | CONDITIONAL | Required for `IMMUTABLE_RELEASE_ID`. |
| `ontology.resolved.*` | Object | REQUIRED | Actual resolver result. |
| `ontology.resolved.release_digest` | String | REQUIRED | 64 lowercase hex. |
| `ontology.verification.*` | Boolean | REQUIRED | All three match booleans present. |
| `mention.mention_id` | String | REQUIRED | Non-empty; unique tuple. |
| `mention.surface` | String | REQUIRED | Non-empty; exact canonical slice. |
| `mention.span.unit` | Enum | REQUIRED | `OFFSET_UNIT_UTF16_CODE_UNIT`. |
| `mention.span.start`, `end` | Integer | REQUIRED | Half-open; `0 <= start < end <= utf16_length`. |
| `mention.span.mapping.source` | Enum | REQUIRED | `DIRECT_CANONICAL` or `CHUNK_RELATIVE`. |
| `mention.span.mapping.mapping_status` | Enum | CONDITIONAL | Must be `EXACT` for chunk-relative. |
| `mention.producer.*` | Object | REQUIRED | Provider, engine, and versions present. |
| `mention.extraction_execution_id` | String | REQUIRED | Must equal `run.execution_id`. |
| `mention.extraction_generation` | String | REQUIRED | Must equal `run.extraction_generation`. |
| `mention.semantic.type_id` | String | REQUIRED | Declared in resolved ontology release. |
| `mention.semantic.type_namespace` | String | REQUIRED | Must equal resolved `ontology_id`. |
| `mention.semantic.context.*` | Object | REQUIRED | Per §3.6. |
| `provenance.provider.*` | Object | REQUIRED | ID and version present. |
| `provenance.configuration.digest` | String | REQUIRED | `sha256:` plus 64 lowercase hex. |
| `provenance.configuration.canonicalization_version` | String | REQUIRED | Fixed canonicalization identifier. |
| `provenance.matching_policy.version` | String | REQUIRED | Non-empty immutable version. |
| `provenance.normalization.canonical.version` | String | REQUIRED | Non-empty immutable version. |
| `provenance.normalization.matching.version` | String | REQUIRED | Non-empty immutable version. |
| `provenance.execution.*` | Object | REQUIRED | Must equal `run` identity. |
| `provenance.timestamps.*` | Object | REQUIRED | RFC 3339 UTC with `Z`. |
| `environment_deviations[]` | Array | CONDITIONAL | Required for declared UUID deviation. |
| `not_applicable.*` | Object | CONDITIONAL | Only allowlisted fields; reason code required. |

Unknown top-level or nested keys MUST be rejected unless they begin with `x-`. Unknown keys are not evidence.

### 6.3 Digest and format rules

| Identity | Format | Rule |
|---|---|---|
| Source content digest | 64 lowercase hex | No `sha256:` prefix; separate identity surface. |
| Canonical projection digest | `sha256:<64 lowercase hex>` | Authoritative canonical identity. |
| Canonical text ID | `ct-v1:sha256:<64 lowercase hex>` | Derived from projection digest. |
| Ontology release digest | 64 lowercase hex | Per immutable release manifest; no prefix. |
| Configuration digest | `sha256:<64 lowercase hex>` | Canonical JSON configuration. |
| Matching policy digest | `sha256:<64 lowercase hex>` if present | Must match recorded policy version. |

Rules:

1. No digest truncation, alternate encoding, uppercase hex, or salting.
2. A digest is of content, not of a version label.
3. A label change without a digest change is a provenance defect; a digest change with the same label is a new content identity.
4. A digest mismatch MUST NOT be repaired by hashing current files. Doing so manufactures provenance.

### 6.4 Validation algorithm

Validation proceeds in this order. Later checks MUST NOT repair an earlier fatal finding.

1. **Envelope validation.** Parse JSON, enforce types, reject unknown non-`x-` keys, validate required contract ID/version.
2. **Presence and field-state assignment.** Assign `PRESENT`, `NOT_APPLICABLE`, `MISSING`, `UNKNOWN`, `MALFORMED`, or `MISMATCHED` to every field. Reject `NOT_APPLICABLE` on always-applicable fields.
3. **Ontology verification.** Resolve the requested ontology without default fallback; compare `ontology_id` and `release_digest` to `pinned_expected`; evaluate inactive/absent/ambiguous conditions; require a declared deviation for UUID differences.
4. **Source verification.** Confirm registered version, digest, identity tuple, and request/registry/evidence version equality.
5. **Canonical verification.** Require exactly one `canonical-text` projection; recompute or verify the projection digest; verify canonical text ID and UTF-16 length; reject derived audit text substitution.
6. **Span verification.** Validate unit, half-open bounds, surrogate boundaries, and chunk mapping policy/status.
7. **Surface verification.** Decode the canonical slice from UTF-16 code units and compare exactly to `mention.surface`.
8. **Mention identity verification.** Validate uniqueness of the mention identity tuple.
9. **Semantic verification.** Validate type membership in the resolved release and context/type consistency with `producer_track`.
10. **Provenance verification.** Validate required fields, `NOT_APPLICABLE` reasons, configuration digest recomputation, and policy versions.
11. **Cross-field verification.** Require equality of source, canonical, ontology, execution, and generation identities across evidence and provenance.
12. **Aggregation.** Apply the fail-closed matrix and emit the final outcome.

### 6.5 Validation result shape

```json
{
  "status": "FAIL",
  "field_states": {
    "canonical.digest": "MISMATCHED",
    "provenance.prompt_version": "NOT_APPLICABLE"
  },
  "findings": [
    {
      "code": "EVIDENCE_CANONICAL_DIGEST_MISMATCH",
      "path": "canonical.digest",
      "severity": "FATAL",
      "message": "Recorded canonical digest does not match the SCEP projection digest."
    }
  ],
  "counts": {
    "fatal": 1,
    "warnings": 0
  }
}
```

`severity` is `FATAL` or `WARNING`. A warning MUST NOT waive a fatal finding. `NOT_APPLICABLE` is a field state, not a finding.

---

## 7. Fail-closed matrix

### 7.1 Input evidence

| ID | Condition | Code | Outcome | Effect |
|---|---|---|---|---|
| C-01 | `source_document_id` missing | `EVIDENCE_SOURCE_ID_MISSING` | `FAIL` | Candidate invalid |
| C-02 | `source_version_id` missing | `EVIDENCE_SOURCE_VERSION_MISSING` | `FAIL` | Candidate invalid |
| C-03 | `source_version_id` not registered | `EVIDENCE_SOURCE_VERSION_UNREGISTERED` | `FAIL` | Candidate invalid |
| C-04 | Request/registry/evidence source version mismatch | `EVIDENCE_SOURCE_VERSION_MISMATCH` | `FAIL` | Candidate invalid; source track fail |
| C-05 | `source_digest` missing or malformed | `EVIDENCE_SOURCE_DIGEST_MISSING` / `_MALFORMED` | `FAIL` | Candidate invalid |
| C-06 | `source_digest` differs from registered bytes | `EVIDENCE_SOURCE_DIGEST_MISMATCH` | `FAIL` | Candidate invalid |
| C-07 | Canonical projection missing | `EVIDENCE_CANONICAL_PROJECTION_MISSING` | `FAIL` | All spans invalid |
| C-08 | More than one canonical projection | `EVIDENCE_CANONICAL_PROJECTION_AMBIGUOUS` | `FAIL` | All spans invalid |
| C-09 | Projection contract/outcome invalid | `EVIDENCE_CANONICAL_PROJECTION_INVALID` | `FAIL` | All spans invalid |
| C-10 | Canonical digest missing or malformed | `EVIDENCE_CANONICAL_DIGEST_MISSING` / `_MALFORMED` | `FAIL` | All spans invalid |
| C-11 | Canonical digest mismatch | `EVIDENCE_CANONICAL_DIGEST_MISMATCH` | `FAIL` | All spans invalid |
| C-12 | `canonical_text_id` inconsistent with digest | `EVIDENCE_CANONICAL_ID_MISMATCH` | `FAIL` | All spans invalid |
| C-13 | Derived audit text substituted for projection | `EVIDENCE_CANONICAL_DERIVED_TEXT_SUBSTITUTION` | `FAIL` | All spans invalid |
| C-14 | Span unit is not UTF-16 code units | `EVIDENCE_SPAN_UNIT_INVALID` | `FAIL` | Candidate invalid |
| C-15 | Span missing, empty, or reversed | `EVIDENCE_SPAN_INVALID` | `FAIL` | Candidate invalid |
| C-16 | Span outside canonical bounds | `EVIDENCE_SPAN_OUT_OF_RANGE` | `FAIL` | Candidate invalid |
| C-17 | Span splits a surrogate pair | `EVIDENCE_SPAN_SPLIT_SURROGATE` | `FAIL` | Candidate invalid |
| C-18 | Chunk mapping missing or not `EXACT` | `EVIDENCE_SPAN_MAPPING_UNVERIFIED` | `FAIL` | Candidate invalid |
| C-19 | Surface missing or empty | `EVIDENCE_SURFACE_MISSING` | `FAIL` | Candidate invalid |
| C-20 | Surface differs from canonical slice | `EVIDENCE_SURFACE_MISMATCH` | `FAIL` | Candidate invalid |
| C-21 | Mention ID missing | `EVIDENCE_MENTION_ID_MISSING` | `FAIL` | Candidate invalid |
| C-22 | Duplicate mention identity tuple | `EVIDENCE_MENTION_ID_DUPLICATE` | `FAIL` | Duplicate invalid |
| C-23 | Producer identity missing | `EVIDENCE_PRODUCER_MISSING` | `FAIL` | Candidate invalid |
| C-24 | Execution or generation missing | `EVIDENCE_EXECUTION_MISSING` | `FAIL` | Candidate invalid |
| C-25 | Semantic type missing or not in release | `EVIDENCE_TYPE_INVALID` | `FAIL` | Candidate invalid |
| C-26 | Context missing or malformed | `EVIDENCE_CONTEXT_INVALID` | `FAIL` | Candidate invalid |
| C-27 | Lexical mention is a metadata label or value | `EVIDENCE_METADATA_LEAKAGE` | `FAIL` | Cross-track fail |
| C-28 | Structural type produced by lexical provider | `EVIDENCE_CROSS_TRACK_TYPE_MISMATCH` | `FAIL` | Cross-track fail |

A candidate with any C-code is `EVIDENCE_INVALID`. It cannot become an exact match, a valid unannotated occurrence, or a semantic success. If it would otherwise match a gold occurrence, it is counted as a false negative, not a true positive.

### 7.2 Ontology

| ID | Condition | Code | Outcome | Effect |
|---|---|---|---|---|
| O-01 | `ontology_id` absent | `ONTOLOGY_SELECTION_MISSING` | `BLOCKED` | No default lookup; no scoring |
| O-02 | `ontology_id` unknown | `ONTOLOGY_NOT_FOUND` | `BLOCKED` | No scoring |
| O-03 | Requested release absent | `ONTOLOGY_RELEASE_ABSENT` | `BLOCKED` | No scoring |
| O-04 | Release inactive without authorization | `ONTOLOGY_RELEASE_INACTIVE` | `BLOCKED` | No scoring |
| O-05 | Multiple active releases | `ONTOLOGY_RELEASE_AMBIGUOUS` | `BLOCKED` | No scoring |
| O-06 | Immutable mode missing `release_id` | `ONTOLOGY_RELEASE_ID_MISSING` | `FAIL` | Selection invalid |
| O-07 | Release digest missing or malformed | `ONTOLOGY_RELEASE_DIGEST_MISSING` | `FAIL` | Selection invalid |
| O-08 | Resolved `ontology_id` differs from pinned | `ONTOLOGY_ID_MISMATCH` | `FAIL` | Selection invalid |
| O-09 | Release digest differs from pinned | `ONTOLOGY_RELEASE_DIGEST_MISMATCH` | `FAIL` | Selection invalid |
| O-10 | Release UUID differs, digest matches, deviation undeclared | `ONTOLOGY_RELEASE_ID_DEVIATION_UNDECLARED` | `FAIL` | Selection invalid |
| O-11 | Release UUID differs, digest matches, deviation declared | `ONTOLOGY_RELEASE_ID_DEVIATION_RECORDED` | `PASS_WITH_RECORDED_DEVIATION` | Conditional acceptance |
| O-12 | Tenant-default fallback attempted | `ONTOLOGY_DEFAULT_FALLBACK_FORBIDDEN` | `FAIL` | Selection invalid |
| O-13 | Selection mode invalid | `ONTOLOGY_SELECTION_MODE_INVALID` | `FAIL` | Selection invalid |
| O-14 | Pinned expected identity missing | `ONTOLOGY_PIN_MISSING` | `BLOCKED` | No scoring |
| O-15 | Inactive release replayed with explicit authorization | `ONTOLOGY_RELEASE_INACTIVE_REPLAY` | `PASS_WITH_RECORDED_DEVIATION` | Conditional acceptance |

`FAIL` on ontology is stronger than `BLOCKED`: it indicates a positive contract violation, not merely an unavailable prerequisite.

### 7.3 Provenance

| ID | Condition | Code | Outcome | Effect |
|---|---|---|---|---|
| P-01 | Provider ID missing | `PROVENANCE_PROVIDER_MISSING` | `FAIL` | Provenance track fail |
| P-02 | Provider version missing | `PROVENANCE_PROVIDER_VERSION_MISSING` | `FAIL` | Provenance track fail |
| P-03 | Resolver implementation/version missing | `PROVENANCE_RESOLVER_MISSING` | `FAIL` | Provenance track fail |
| P-04 | Configuration digest missing or malformed | `PROVENANCE_CONFIG_DIGEST_MISSING` | `FAIL` | Provenance track fail |
| P-05 | Configuration digest mismatch on recomputation | `PROVENANCE_CONFIG_DIGEST_MISMATCH` | `FAIL` | Provenance track fail |
| P-06 | Matching policy ID/version missing | `PROVENANCE_MATCHING_POLICY_MISSING` | `FAIL` | Provenance track fail |
| P-07 | Normalization policy ID/version missing | `PROVENANCE_NORMALIZATION_POLICY_MISSING` | `FAIL` | Provenance track fail |
| P-08 | Ontology/source/canonical identity missing in provenance | `PROVENANCE_IDENTITY_MISSING` | `FAIL` | Provenance track fail |
| P-09 | Run or execution identity missing | `PROVENANCE_EXECUTION_MISSING` | `FAIL` | Provenance track fail |
| P-10 | Timestamp missing or malformed | `PROVENANCE_TIMESTAMP_MISSING` | `FAIL` | Provenance track fail |
| P-11 | LLM prompt/schema required but missing | `PROVENANCE_PROMPT_MISSING` / `PROVENANCE_SCHEMA_MISSING` | `FAIL` | Provenance track fail |
| P-12 | `NOT_APPLICABLE` used on an always-applicable field | `PROVENANCE_NA_FORBIDDEN` | `FAIL` | Provenance track fail |
| P-13 | Applicable field recorded as unknown | `PROVENANCE_FIELD_UNKNOWN` | `FAIL` | Provenance track fail |
| P-14 | Field malformed or empty string | `PROVENANCE_FIELD_MALFORMED` | `FAIL` | Provenance track fail |
| P-15 | Cross-field identity mismatch | `PROVENANCE_IDENTITY_MISMATCH` | `FAIL` | Provenance track fail |

Separate non-blocking finding:

| Condition | Code | Effect |
|---|---|---|
| SCEP descriptor `schema_digest` is empty | `SCEP_DESCRIPTOR_SCHEMA_DIGEST_EMPTY` | Separate content_extractor #32 finding; does not substitute for extraction schema identity and does not fail deterministic-regex provenance by itself |

### 7.4 Aggregation

| Situation | Overall outcome |
|---|---|
| Any candidate has a C-code | Candidate is `EVIDENCE_INVALID`; lexical/evidence track `FAIL` |
| Ontology is `BLOCKED` | Overall `BLOCKED`; no scoring |
| Ontology is `FAIL` | Overall `FAIL` |
| Any provenance P-code is `FATAL` | Overall `FAIL`, even if lexical scoring passes |
| Only a declared UUID deviation with matching digest | `PASS_WITH_RECORDED_DEVIATION`; not a clean `PASS` |
| Stage is `NOT_EVALUATED` | Overall `NOT_EVALUATED`; not a pass |
| Any `PARTIAL` diagnostic | Overall `FAIL` for gate purposes |

A clean `PASS` requires no fatal findings, no blocked prerequisite, no unresolved deviation, and no `NOT_EVALUATED` gate stage.

---

## 8. Test contract

### 8.1 Required tests

Tests MUST assert the error code, the affected field path, the track outcome, and that no candidate becomes semantically valid after a fatal finding. Tests MUST NOT execute a benchmark.

| Test | Setup | Expected code | Expected outcome |
|---|---|---|---|
| T-01 source-version mismatch | Registry version `V1`; request/evidence version `V2` | `EVIDENCE_SOURCE_VERSION_MISMATCH` | Candidate invalid; source track `FAIL` |
| T-02 canonical digest mismatch | Recorded `sha256:aaa…`; recomputed `sha256:bbb…` | `EVIDENCE_CANONICAL_DIGEST_MISMATCH` | All spans invalid |
| T-03 out-of-range span | `start = -1` or `end = utf16_length + 1` or `start == end` | `EVIDENCE_SPAN_OUT_OF_RANGE` / `EVIDENCE_SPAN_INVALID` | Candidate invalid |
| T-04 surface mismatch | Canonical slice `RPC`; surface `RPCs` | `EVIDENCE_SURFACE_MISMATCH` | Candidate invalid |
| T-05 missing ontology | Request omits `ontology_id` | `ONTOLOGY_SELECTION_MISSING` | `BLOCKED`; assert default resolver not called |
| T-06 wrong ontology | Requested `it-books`; resolved `supply-chain` | `ONTOLOGY_ID_MISMATCH` | `FAIL` |
| T-07 release digest mismatch | Pinned `3a4a…`; resolved `0000…` | `ONTOLOGY_RELEASE_DIGEST_MISMATCH` | `FAIL` |
| T-08 release absent | Active lookup returns no release | `ONTOLOGY_RELEASE_ABSENT` | `BLOCKED` |
| T-09 release inactive | Resolved release `active=false`, no replay authorization | `ONTOLOGY_RELEASE_INACTIVE` | `BLOCKED` |
| T-10 release UUID deviation | Unique release IDs, matching digest, declared deviation | `ONTOLOGY_RELEASE_ID_DEVIATION_RECORDED` | `PASS_WITH_RECORDED_DEVIATION` |
| T-11 undeclared UUID deviation | Unique release IDs, matching digest, no deviation entry | `ONTOLOGY_RELEASE_ID_DEVIATION_UNDECLARED` | `FAIL` |
| T-12 split surrogate | Span boundary splits a surrogate pair | `EVIDENCE_SPAN_SPLIT_SURROGATE` | Candidate invalid |
| T-13 non-exact chunk mapping | Chunk text differs from canonical slice; arithmetic mapping used | `EVIDENCE_SPAN_MAPPING_UNVERIFIED` | Candidate invalid |
| T-14 derived audit text substitution | Audit digest supplied as canonical digest | `EVIDENCE_CANONICAL_DERIVED_TEXT_SUBSTITUTION` | All spans invalid |
| T-15 duplicate mention ID | Same identity tuple emitted twice | `EVIDENCE_MENTION_ID_DUPLICATE` | Duplicate invalid |
| T-16 metadata leakage | Lexical provider emits `Author` label | `EVIDENCE_METADATA_LEAKAGE` | Cross-track `FAIL` |
| T-17 type not in release | `type_id` absent from resolved release | `EVIDENCE_TYPE_INVALID` | Candidate invalid |
| T-18 configuration digest mismatch | Recomputed digest differs from recorded | `PROVENANCE_CONFIG_DIGEST_MISMATCH` | Provenance track `FAIL` |
| T-19 `NOT_APPLICABLE` misuse | Regex prompt field `NOT_APPLICABLE` passes; configuration digest `NOT_APPLICABLE` fails | `PROVENANCE_NA_FORBIDDEN` for the latter | Mixed: provenance pass only when the reason is allowlisted |
| T-20 LLM missing prompt | Provider claims LLM; prompt fields absent | `PROVENANCE_PROMPT_MISSING` | Provenance track `FAIL` |

### 8.2 UTF-16 boundary test vector

Use the literal text:

```text
A😀B
```

UTF-16 code units:

| Index | Code unit | Content |
|---:|---|---|
| 0 | `0x0041` | `A` |
| 1 | `0xD83D` | high surrogate |
| 2 | `0xDE00` | low surrogate |
| 3 | `0x0042` | `B` |

`utf16_length = 4`.

| Span | Expected |
|---|---|
| `[0, 3)` | `A😀` valid |
| `[1, 3)` | `😀` valid |
| `[3, 4)` | `B` valid |
| `[2, 3)` | invalid; splits surrogate pair |
| `[0, 5)` | invalid; out of range |
| `[2, 2)` | invalid; empty |

This vector MUST be used to prove that the validator does not use Python code-point length or UTF-8 byte length as the canonical span unit.

### 8.3 Test constraints

- Tests MUST be evaluator/validator tests, not benchmark runs.
- Tests MUST use in-memory records or temporary files under `/tmp`; they MUST NOT mutate frozen gold, fixture, ontology, scoring, or historical artifacts.
- Tests MUST assert error codes, not only messages.
- T-05 MUST assert that the tenant-default resolver is never invoked.
- T-19 MUST assert that `NOT_APPLICABLE` is rejected for always-applicable fields.
- Tests MUST demonstrate that a fatal finding prevents semantic success even when the surface and span would otherwise match.

---

## 9. Acceptance mapping to #999

| #999 requirement | Contract section | Acceptance evidence |
|---|---|---|
| Source document identity and registered version | §3.1 | Field table; C-01–C-06; T-01 |
| Canonical projection identity and digest | §3.2 | Field table; C-07–C-13; T-02, T-14 |
| Canonical half-open UTF-16 span | §3.3 | Span rules; C-14–C-18; T-03, T-12, T-13; §8.2 vector |
| Surface equality against canonical slice | §3.4 | Exact equality rules; C-19–C-20; T-04 |
| Mention producer, execution, generation, mention identity | §3.5 | Identity tuple; C-21–C-24; T-15 |
| Semantic type and context qualifiers | §3.6 | Type/context table; C-25–C-28; T-16, T-17 |
| Explicit ontology identifier and immutable release ID/digest | §4.1–§4.2 | Ontology tuple; O-01–O-15; T-05, T-06 |
| No silent tenant-default fallback | §4.2 | Resolution algorithm; O-01, O-12; T-05 resolver spy |
| Absent, inactive, or digest-mismatched behavior | §4.3 | Ontology matrix; T-07, T-08, T-09 |
| Separate environment release-UUID deviation from content digest identity | §4.4 | Identity-dimension table; O-10, O-11; T-10, T-11 |
| Provider/resolver implementation and version | §5.1 | Provenance field table; P-01–P-03 |
| Configuration digest | §5.1, §5.3 | Canonicalization rule; P-04, P-05; T-18 |
| Matching-policy version | §5.1, §5.3 | Required field; P-06 |
| Normalization-policy version | §5.1, §5.3 | Required canonical and matching versions; P-07 |
| Ontology release identity | §5.1 | Provenance equality with resolved ontology; P-08, P-15 |
| Source/canonical identity | §5.1 | Provenance identity equality; P-08, P-15 |
| Execution ID and timestamp/run identity | §5.1 | Required execution and timestamps; P-09, P-10 |
| Explicit `NOT_APPLICABLE`, distinct from missing/unknown | §5.2 | State table and allowlist; P-12, P-13; T-19, T-20 |
| Evidence/provenance schema and validation rules | §6 | Normative envelope, field rules, algorithm |
| Fail-closed matrix | §7 | C/O/P matrices and aggregation |
| Required tests | §8 | T-01–T-20; §8.2 vector |
| Constraints and no-authorization statement | §10 | Explicit statement below |

Contract acceptance means this document is complete and internally consistent, the schema is normative, the matrix covers all required failure modes, and the tests are defined. It does **not** mean V6-B has executed or passed.

---

## 10. Constraints and no-authorization statement

**V6-A remains FAILED. V6-B execution is NOT AUTHORIZED.**

This document is contract/design work only. It does not authorize, schedule, or imply:

- a V6-B benchmark run;
- extraction execution, re-extraction, or provider comparison;
- ontology activation, publication, promotion, or mutation;
- relation extraction, relation promotion, or graph construction;
- canonical resolution, ontology validation, or graph projection;
- any change to production code or runtime behavior.

The following MUST NOT change under #999:

- frozen source, fixture, and gold;
- ontology content and release identity;
- scoring, denominators, and acceptance thresholds;
- historical run artifacts, including run-v6a, run-v6a2, and run-v6a3;
- production extraction code and the regex adapter;
- persistence schema.

### 10.1 No persistence schema change

This contract defines an evaluation-time evidence envelope. It does not define a database table, column, index, migration, or storage format. No persistence schema change is proposed.

A persistence change would require a concrete, named consumer (a service, stage, or issue that reads and writes the field) and a separate approved design. No such consumer is identified by #999. Until then, evidence records remain evaluation artifacts and MUST NOT be used to justify a schema migration.

### 10.2 Historical artifact immutability

Run-v6a3 is immutable. This contract MUST NOT be used to rewrite its JSON, rescore its mentions, or replace its recorded values. If V6-B later evaluates the same run, it MUST publish separate derived validation output and MUST preserve the original artifact and checksums.

### 10.3 Authorization gate

Any future V6-B execution requires a separate owner authorization that names:

- the authorized platform and extractor commits;
- the explicit ontology ID and pinned release ID/digest;
- the allowed environment deviations;
- the authorized stages and explicit `NOT_RUN`/`NOT_EVALUATED` stages;
- the provider and configuration digest;
- the matching and normalization policy versions.

This document does not satisfy that gate.

---

## 11. Owner ratification items

The contract defaults below are fail-closed. Owner ratification is required before V6-B execution.

| Item | Contract default | Ratification needed |
|---|---|---|
| `PASS_WITH_RECORDED_DEVIATION` for release UUID difference | Permitted only with a declared, approved deviation and matching digest | Confirm whether V6-B acceptance treats this as a pass or as a non-clean result |
| Inactive release replay | `BLOCKED` by default | Confirm whether immutable inactive replay is allowed and under what authorization |
| `NOT_APPLICABLE` allowlist | Deterministic regex LLM fields; out-of-scope resolver; direct canonical mapping; non-table cell | Confirm the exact allowlist and reason codes |
| Table mention scoring | Declared as `producer_track = TABLE`; out-of-scope if not authorized | Decide whether table mentions are scored lexically or excluded as `OUT_OF_SCOPE` |
| Structural/metadata responsibility split | Cross-track type mismatch and metadata leakage fail | Confirm producer ownership for Book, Author, Chapter, Section, Concept, Algorithm |
| SCEP descriptor `schema_digest` | Separate non-blocking finding; tracked as content_extractor #32 | Confirm it remains independent of extraction schema provenance |

No ratification item authorizes a run by itself.
