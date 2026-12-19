# OGCE Schema Compiler v0.1 Implementation Note (#832)

**Contract:** [`docs/architecture/ogce-schema-compiler-contract.md`](../../architecture/ogce-schema-compiler-contract.md) (#827, closed)
**Status:** initial deterministic compiler + adapter-seam implementation; project lifecycle integration remains deferred.

## Implemented

- `java/extraction-compiler/.../SchemaCompiler.java`
  - Compiles a pinned immutable release identity + stored ontology IR.
  - Emits canonical `ExtractionSchemaArtifact` (`schema_id`, `schema_format_version`, `compiler_version`, immutable `ontology_release`, sorted classes/aliases/parents, sorted properties/aliases/domain/range, embedded JSONL `line_schema`, `schema_digest`); `writeTo` atomically replaces the artifact and leaves no temp/partial target on failure.
  - Resolves the release by pinned release id through a trusted read-only `ReleaseResolver` (production wiring: `SyntologyReleaseClient::resolveRelease`, never an active alias), then verifies resolved ontology id, release id, and release digest against the pinned request before compiling.
  - Verifies `ir_digest` and ontology identity, validates references/cycles/datatypes, rejects unsupported/malformed input with structured `SchemaCompileException` codes, and writes no partial artifact.
  - `SchemaCompileRequest.fromRelease` computes the pinned IR digest without using mutable version labels or active-alias lookup.
  - Existing P0 IT Books `OntologyCompiler` and its generated artifacts remain unchanged.
- `java/extraction-engine/.../ExtractionSchemaArtifactLoader.java`
  - Verifies schema id/version/compile metadata and recomputes canonical SHA-256 before use.
  - Fails closed on missing/mismatched digest or unsupported line-schema version.
  - Exposes only the artifact's classes/properties/domain-range and line schema; no legacy vocabulary fallback.
- `LlmExtractionAdapter` artifact-backed constructor paths hydrate prompt vocabulary and domain/range checks from the verified artifact, remove the undeclared `Concept` fallback hint on that path, and record `schemaVersion`/`schemaDigest` in provenance and cache keys.

## Golden result

For the committed IT Books v1 fixture (`it-books-v1-ir.json` + immutable release identity), the compiler produces deterministic canonical artifact digest:

`ba9273832d7f4420852a0d7ae7eb2813c81387035a4fc84afc97e303fa277043`

20 classes, 8 object properties, no aliases/descriptions on the fixture. The same request twice produces byte-identical `extraction-schema.json`.

## Verification

```bash
./gradlew :java:extraction-compiler:test --no-configuration-cache
./gradlew :java:extraction-engine:test --no-configuration-cache
```

Tests cover deterministic golden digest/output, input-key-order/Unicode/escaping stability, resolver-by-release-id lookup/missing release/identity-digest mismatch, release/compiler/format digest transitions and structured errors, malformed/unsupported ontology cases (duplicates, unknown refs, cycles, unsupported datatype/construct), artifact digest tamper/missing checks, line-schema seam, adapter prompt/provenance/cache-digest behavior, legacy JSONL and legacy-shaped vocabulary refusal on the artifact path, and transitional-null vs populated schema-digest cache keys. No GPU/model/frozen-gold/F1/gate/profile or project-lifecycle changes are included.
