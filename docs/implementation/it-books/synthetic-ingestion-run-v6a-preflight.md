# Synthetic Ingestion Run v6a Preflight

**Status:** Prepared; execution not authorized<br>
**Tracker:** [#984 — run-v6a mention extraction](https://github.com/synanton/platform/issues/984)<br>
**Parent:** [#936 — Synthetic Ingestion Benchmark v1](https://github.com/synanton/platform/issues/936)<br>
**Reference baseline:** run-v5 canonical evidence, merged in #983 at `265748db`

## Proposed execution baseline

| Item | Proposed identity |
|---|---|
| Platform | `265748dbfb99d390555caa62373cbc9bb7952662` |
| Content Extractor | `c58a097c3a6bb0744b3ea929a5a8a5512375d72e` |
| Fixture source SHA-256 | `db4f2e992df82deb62578b0245eed4e99c04cb6bc16c88674820fbcb73add063` |
| Gold manifest SHA-256 | `f12619bd00056e7e996c776f288c2c814840dae31549936e9cbb61b41f04411b` |
| Ontology | `it-books` / `47fe38f8-9f72-481b-826a-6c5b12a6027a` / `3a4a5edf876792ac92fa63494bd7181e4d8eb3826fb70e6fe4112d796be3831c` |
| Chunk strategy | `semantic-benchmark` |
| Compose project / tenant | `synanton-local-real-demo` / `synthetic-ingestion` |

Do not start the run until the owner explicitly authorizes this baseline and configuration.

## Activation matrix

| Capability | V6-A state | Runtime configuration |
|---|---|---|
| Canonical extraction / chunking | Baseline only | `EXTRACTION_CLIENT_ENABLED=true`, `CHUNK_STRATEGY=semantic-benchmark` |
| Mention extraction and typing | ENABLED | `EXTRACTION_CONSUMER_ENABLED=true` |
| Canonical resolution | DISABLED / `NOT_RUN` | `RESOLUTION_CONSUMER_ENABLED=false` |
| Relation extraction | NOT EVALUATED | Provider may emit relation candidates; graph remains disabled |
| Ontology validation | DISABLED / `NOT_RUN` | No graph/ontology acceptance stage |
| Evidence binding | DISABLED / `NOT_RUN` | Not enabled for V6-A |
| Graph construction | DISABLED / `NOT_RUN` | `EXTRACTION_GRAPH_ENABLED=false`; no graph writes |

**Important provider behavior:** the reference extraction engine currently returns mention and
relation candidates from the same extraction call. V6-A evaluates mentions/types only. Relation
candidates may be persisted as raw extraction output but must be recorded as `NOT_EVALUATED` and
must not be promoted or graphed. Strict relation suppression would require a separate, approved
implementation change and is not part of V6-A.

## Proposed reference provider

Use the deterministic `regex` provider as the stable reference configuration:

- `EXTRACTION_PROVIDER=regex`
- `EXTRACTION_CONSUMER_TENANT=synthetic-ingestion`
- No GPU model is loaded for the authoritative V6-A baseline.

If the owner requires an LLM reference instead, authorization must name the exact model ID,
prompt version/digest, and schema version/digest before execution. GPU-5/GPU-7 model comparisons
remain a separate parallel research track and are not part of V6-A.

Under `regex`, model/prompt/schema fields are `NOT_APPLICABLE`; the run still records the provider,
engine version, configuration snapshot, and any provenance fields returned by the extraction
result. If an LLM is used, those fields are mandatory and non-blank.

## Preflight verification (before any run)

- [ ] Platform and Content Extractor commits match the authorized values.
- [ ] Fixture source, gold manifest, and ontology checksums match the frozen values.
- [ ] `sha256sum -c evaluation/it-books/synthetic-ingestion-v1/SHA256SUMS` passes.
- [ ] Gold validator passes with the frozen manifest.
- [ ] Run-v5 artifacts and hashes remain unchanged.
- [ ] Images are built from the authorized commits and digests are recorded before startup.
- [ ] Resolved Compose configuration shows `EXTRACTION_PROVIDER=regex`,
      `EXTRACTION_CONSUMER_ENABLED=true`, `RESOLUTION_CONSUMER_ENABLED=false`,
      `EXTRACTION_GRAPH_ENABLED=false`, and `CHUNK_STRATEGY=semantic-benchmark`.
- [ ] Production extraction remains SCEP-only; no local Tika/PDFBox/Markdown/
      `DocumentStructureService` fallback.
- [ ] Provider identity is persisted before extraction starts.
- [ ] The run records model/prompt/schema provenance fields, or explicit `NOT_APPLICABLE` for
      deterministic regex.
- [ ] No GPU model, graph write, ontology promotion, or production endpoint is enabled.

## V6-A acceptance checks

- [ ] Run-v5 canonical evidence remains the baseline; no offset, identity, preamble, or table-policy regression.
- [ ] 14/14 section paths remain present with canonical offsets.
- [ ] Mention extraction has explicit `PASS`/`PARTIAL`/`FAIL`/`NOT_RUN`/`CONDITIONAL` status with denominators.
- [ ] Exact and overlap matches are reported separately from unjudged cases.
- [ ] Typing outcomes are reported separately from mention extraction.
- [ ] Every accepted mention has a canonical source range and source identity.
- [ ] Negative mention assertions are evaluated at mention level.
- [ ] Canonical resolution is explicitly `NOT_RUN`.
- [ ] Relation/ontology/evidence/graph stages are `NOT_RUN` or `NOT_EVALUATED`; relation candidates are not promoted.
- [ ] Execution provenance includes provider/engine identity, configuration, and model/prompt/schema state.
- [ ] Immutable run-v6a artifacts include manifest, raw captures, comparisons, image digests, and `SHA256SUMS`.
- [ ] No gold, scoring, ontology, fixture, or production behavior changes.

## Proposed authorization wording

> Authorize run-v6a on Platform `265748db` and Content Extractor `c58a097` using the unchanged IT Books fixture, gold, and ontology. Enable mention extraction and typing only; keep canonical resolution, ontology validation, evidence binding, and graph construction disabled, and mark relation extraction not evaluated. This authorization does not permit changes to gold, scoring, or production behavior.

## Stop conditions

Stop before execution if any of the following is true:

- baseline commits or frozen input identities do not match;
- the resolved configuration enables resolution, graph writes, or ontology promotion;
- a model/prompt/schema identity is required but missing;
- relation candidates could be promoted or written to a graph;
- the run requires gold, scoring, ontology, or production changes.

## Boundaries

- No production code, persistence schema, ontology, fixture, gold, baseline, scoring, or denominator changes.
- No graph projection, GPU model load, or authorization expansion.
- Do not revive production source-span integration (#954).
- `schema_digest` (#32) remains independent and non-blocking.
