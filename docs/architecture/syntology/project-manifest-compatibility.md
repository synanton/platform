---
title: "Syntology Project Manifest Compatibility and Implementation Readiness"
status: "current-assessment"
last_reviewed: "2026-12-17"
---

# Syntology Project Manifest Compatibility and Implementation Readiness

**Baseline:** `d42685e95df2d918e1062241ad7956fa316368a2`

**Related:** [#1085](https://github.com/synanton/platform/issues/1085), [#1079](https://github.com/synanton/platform/issues/1079), [#895](https://github.com/synanton/platform/issues/895), [#896](https://github.com/synanton/platform/issues/896)

**Scope:** Current-main compatibility evidence and follow-up sequencing; not a ProjectRelease implementation claim

## 1. Baseline and boundaries

The inspected `origin/main` commit is the merge of PR #1084. Its Project Manifest v1 implementation is therefore current-main content and is assessed directly, without copying or cherry-picking branch content. The handoff's reference to PR #1094 could not be resolved in `synanton/platform` and was not used as evidence.

Current `main` implements manifest modeling, strict validation, and deterministic digest generation. It does **not** implement ProjectRevision or ProjectRelease persistence, project publication, project-aware binding, or a project-manifest HTTP API. No production model, API behavior, database schema, active/default pointer, or published release is changed by this assessment.

## 2. Existing identity, digest, and validation contracts

| Contract | Current-main implementation | Compatibility consequence |
|---|---|---|
| Ontology release model | `java/syntology/src/main/java/org/synanton/syntology/domain/model/OntologyVersion.java` | `OntologyVersion` is the effective release record. It carries tenant, ontology, version, release ID, raw-hex digest, status, and timestamps. Compatibility constructors preserve legacy Supply Chain IDs and nullable legacy digests. |
| Ontology release digest | `java/syntology/src/main/java/org/synanton/syntology/domain/service/OntologyDigest.java` | `releaseDigest(format, components)` is the line-oriented `ontology-release-v1` algorithm over named component hashes. Stored and API values are bare lowercase hex; it is not an RFC 8785 manifest digest and must not be replaced. |
| HCL release creation | `java/syntology/src/main/java/org/synanton/syntology/domain/service/SchemaLoadService.java` | HCL publication hashes `tbox`, `shapes`, and `schema_ir`, inserts a new release, deprecates only the prior active release of the same tenant/ontology, and emits `VersionBumped`. It is not an atomic ProjectRelease transaction. |
| Project manifest model | `java/syntology/src/main/java/org/synanton/syntology/domain/model/project/ProjectManifest.java` | Versioned immutable records cover artifacts, stages, exact dependency edges, ontology modules, validation references, and provenance. The v1 schema is closed; unspecified fields fail rather than receiving invented semantics. |
| Project manifest digest | `java/syntology/src/main/java/org/synanton/syntology/domain/service/ProjectManifestDigest.java` | RFC 8785/JCS plus SHA-256, with only top-level `manifest_digest` excluded and `sha256:` prefixed output. Array order is preserved. Existing ontology release digests remain a separate contract. |
| Project manifest validation | `java/syntology/src/main/java/org/synanton/syntology/domain/service/ProjectManifestValidator.java` | Strict JSON/schema checks, exact positive revisions, duplicate detection, typed artifact-revision DAG validation, verified actor equality, digest verification, and exact same-tenant ontology release resolution. A valid result is not release eligibility. |
| Validation results | `java/syntology/src/main/java/org/synanton/syntology/domain/model/project/ProjectManifestValidationResult.java` | Contains `valid`, computed digest, and sorted diagnostics only. It has no persisted snapshot, validation-run identity, freshness proof, authorization decision, or release eligibility record. |

`ProjectManifestValidator` is a Spring service but currently has no production caller outside the domain API. Its tenant and actor arguments must be derived by a future caller from authenticated context; passing strings to the service does not authenticate them.

## 3. API, authorization, persistence, and audit inventory

### Existing APIs and tenant boundaries

- `java/syntology/src/main/java/org/synanton/syntology/api/rest/OntologyReleaseController.java` implements `GET /v1/tenants/{tenantId}/ontology-releases/{releaseId}`. It returns the existing camelCase release identity and raw-hex digest and rejects missing tenant context and path/context mismatch.
- `java/syntology/src/main/java/org/synanton/syntology/api/rest/ActiveOntologyVersionController.java` implements `GET /v1/tenants/{tenantId}/active-ontology-version`. Omitting `ontologyId` retains Supply Chain as the default; an explicit IT Books selection remains independent.
- `java/syntology/src/main/java/org/synanton/syntology/api/rest/OntologyAdminController.java` owns HCL bundle publication, preview, path-based loading, and stored IR retrieval. No project manifest or ProjectRelease route exists.
- `java/syntology/src/main/java/org/synanton/syntology/app/AppConfig.java` installs verified `TenantContextFilter` authentication by default, with a development-only anonymous tenant filter when authentication is disabled. `java/shared/common/src/main/java/org/synanton/common/tenant/TenantContext.java` exposes tenant and subject for a future project API.
- Some legacy ontology services retain configured default-tenant fallbacks. A ProjectRelease API must not copy those fallbacks or infer publication permission from tenant equality or filesystem UID/GID checks.

### Persistence and transaction boundaries

- `java/syntology/src/main/java/org/synanton/syntology/domain/port/out/MetadataRepository.java` is ontology-only. Its `findByReleaseId(tenantId, releaseId)` is the correct exact immutable-release resolution seam used by manifest validation.
- `java/syntology/src/main/java/org/synanton/syntology/infra/jdbc/H2MetadataRepository.java` performs independent JDBC operations. It has no project repository, connection-scoped package transaction, or ProjectRelease uniqueness constraint.
- `java/syntology/src/main/java/org/synanton/syntology/infra/jena/JenaTdb2Adapter.java` writes Turtle, SHACL, and JSON IR files separately from JDBC metadata. Existing HCL/Turtle publication therefore does not provide a cross-store atomic transaction that ProjectRelease creation could honestly claim.
- Existing migrations permit legacy nullable release IDs/digests and mutable active/deprecated status. Project persistence must enforce non-null tenant-scoped identities and immutable snapshots rather than copying those legacy compatibility concessions.
- `java/syntology/src/main/java/org/synanton/syntology/infra/events/SyntologyEventPublisher.java` supports ontology/entity events only. `SyntologyEventConfig.java` wires the shared outbox, and `java/eventing-outbox/src/main/java/org/synanton/eventing/outbox/OutboxEventPublisher.java` offers a `BusinessWork` transaction seam, but current Syntology publication does not expose an atomic project-release-plus-audit operation.

No database migration is included in this assessment. A ProjectRelease implementation will require a separately reviewed persistence/migration design.

## 4. Existing consumers that must remain compatible

| Consumer | Current contract | Required preservation |
|---|---|---|
| Extraction compiler | `java/extraction-compiler/src/main/java/org/synanton/extraction/compiler/ReleaseIdentity.java`, `SyntologyReleaseClient.java`, `Main.java`, `OntologyCompiler.java` | Exact release lookup by ID, raw 64-hex release digest, compiler provenance, and existing compilation identity. Its canonical JSON is a separate contract and is not the project JCS implementation. |
| Synflux release resolution | `java/synflux/src/main/java/org/synanton/synflux/extraction/ontology/HttpSyntologyOntologyReleaseResolver.java` and `java/synflux/src/main/java/org/synanton/synflux/config/ExtractionGraphProperties.java` | Current configured ontology resolution and Supply Chain default remain unchanged. Project-aware selection must be additive. |
| Processing generations and retries | `java/synflux/src/main/java/org/synanton/synflux/extraction/ExtractionConsumer.java` and `java/ingestion-cache/src/main/java/org/synanton/ingestioncache/client/IngestionCacheClient.java` | A retry reuses the persisted ontology release rather than following a changed active pointer. New project fields must not overwrite or reinterpret this identity. |
| Generation persistence/read models | `java/ingestion-cache/src/main/java/org/synanton/ingestioncache/quarantine/QuarantineGeneration.java`, CQL V39, and `java/synflux/src/main/java/org/synanton/synflux/api/ExtractionDocumentController.java` | Nullable legacy ontology fields and historical generation readability remain intact. Project release/digest fields require additive contracts, not a new meaning for existing fields. |
| Supply Chain and IT Books | `DemoDataLoader.java`, V6 migration, `SyntologyIntegrationTest`, and IT Books publication scripts | Supply Chain remains the default active ontology; IT Books activation does not replace it. Project publication must not deprecate or rebind either implicitly. |

## 5. Executable contract evidence

The existing `ProjectManifestDigestTest`, `ProjectManifestValidatorTest`, and fixtures under `src/test/resources/project-manifests/v1/` establish:

- Stable golden digests, deterministic repetition, object-key-order independence, ordered-array sensitivity, and digest-field exclusion.
- RFC 8785 primitive, difficult floating-point, Unicode escaping, and UTF-16 key-order vectors.
- Project identity/revision and artifact identity/revision participation in the canonical digest.
- Exact artifact revision resolution, malformed/floating/noncanonical revisions, duplicate identities, and malformed content/reference digests.
- Typed dependency relations, duplicate edge rejection, valid typed parallel edges and diamond DAGs, self/direct/transitive cycle rejection, and a 10,000-node acyclic chain.
- Unsupported versions, artifact kinds, applicability values, fields, malformed JSON, duplicate JSON keys, and invalid Unicode/noncharacters.
- Duplicate stage, validation-run, ontology-definition, and ontology-release references.
- Validation-reference structure, not-applicable rationale, provenance source references, and verified actor matching.
- Verified tenant requirements, rejection of client-supplied tenant fields, foreign-tenant release rejection, exact release ID/definition/digest matching, and no active/latest fallback.
- Representative valid project and ontology-project fixtures, including a retained deprecated exact ontology release.

The compatibility regression suites are `OntologyDigestTest`, `OntologyReleaseControllerTest`, `ActiveOntologyVersionControllerTest`, `SyntologyIntegrationTest`, `SyntologyReleaseClientTest`, `OntologyCompilerTest`, `HttpSyntologyOntologyReleaseResolverTest`, `ExtractionConsumerTest`, `QuarantineStoreTest`, and `ExtractionDocumentControllerTest`.

There is no project HTTP authorization boundary to test on current `main`. Manifest-level tests therefore cover verified tenant/actor inputs and tenant-isolated release resolution, while existing controller suites remain the API authorization evidence. Adding speculative project endpoint tests would invent an API contract.

## 6. Gaps that block an honest ProjectRelease claim

1. **Exact validated snapshot:** the current validation result does not retain the decoded immutable snapshot or tie validation to a validator/ruleset execution record.
2. **Artifact and validation availability:** content digests are checked syntactically, but artifact payload availability/content and validation-run existence, outcome, and freshness are not verified.
3. **Revision history and concurrency:** positive revisions are validated, but monotonicity, expected-revision compare-and-set, and conflict behavior are not implemented.
4. **Immutable package persistence:** there are no ProjectRevision, ProjectRelease, artifact-membership, or validation-reference records/repositories.
5. **Atomic publication and audit:** no transaction or outbox event atomically creates a package release and its audit record.
6. **Publication authorization:** no project role/policy check or server-derived publication audit identity exists.
7. **Public contract:** there is no generated project manifest/release API schema or capability response. The architecture example remains illustrative, not a deployed wire schema.
8. **Remaining manifest grammar:** stage-check/derived-output dependency references and unspecified stage configuration are intentionally rejected until versioned grammar is defined.

## 7. Ordered follow-up implementation plan

### Step 1 — Freeze the validated-snapshot contract

Extend the existing domain seam, rather than introducing another manifest model, so one operation retains the exact raw manifest, canonical digest, decoded immutable representation, validator/profile/ruleset identity, and diagnostics. Define which artifact availability, validation outcome, source-rights, compatibility, and authorization checks constitute release eligibility. Define stage-check/derived-output grammar before enabling those node types.

### Step 2 — Add project-owned persistence ports and schema

Add project-specific records and ports beside `ProjectManifest` under `domain/model/project` and `domain/port/out`, with a JDBC implementation under `infra/jdbc`. Persist tenant, stable project ID, immutable project revision, exact manifest bytes/digest, artifact and ontology module memberships, validation references, immutable ProjectRelease ID, and creation provenance. Enforce non-null tenant-scoped uniqueness and expected-revision checks in the database. Do not repurpose `OntologyVersion` or its mutable active status. Review the required migration explicitly before implementation.

### Step 3 — Implement atomic ProjectRelease creation

Add a Syntology domain service that reads one expected ProjectRevision, rechecks tenant/actor authorization and release eligibility against the same manifest digest, and persists the immutable release plus validation/audit records in one connection-scoped transaction. The existing outbox `BusinessWork` seam is a candidate only if its transaction semantics cover every write. Concurrent attempts must conflict deterministically or return the same idempotent release; neither may overwrite a snapshot. Active/default pointer updates and downstream recalculation remain separate operations.

### Step 4 — Extend the existing management API

Add project revision/release operations through the #895 Syntology boundary, deriving tenant and actor from `TenantContext`, requiring an expected revision, and returning stable conflict/validation diagnostics. Publish no mutable `latest` alias and do not copy legacy default-tenant or filesystem-permission behavior. Advertise only implemented manifest/release capabilities.

### Step 5 — Add project-aware binding without breaking ontology-only consumers

Extend #896 binding records with exact project release ID/digest and selected ontology definition/release ID/digest. Verify module membership in the containing project release. Persist both identities on new processing runs while retaining existing ontology-only bindings, raw ontology digest format, compiler provenance, nullable legacy generation fields, and retry pinning. Existing Supply Chain and IT Books defaults must not move unless an authorized binding operation explicitly changes future runs.

### Step 6 — Prove lifecycle and backward compatibility

Add tests for release atomicity, rollback after every write failure, immutable reads, revision conflicts, idempotent retries, validation freshness, artifact/module membership, publication authorization, audit identity, legacy bindings, generation provenance, and unchanged Supply Chain/IT Books defaults. Keep downstream graph/search/vector recalculation outside ProjectRelease creation.
