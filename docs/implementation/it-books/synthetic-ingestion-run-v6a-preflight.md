# Synthetic Ingestion Run v6a Preflight

**Status:** Executed; V6-A3 ontology selection PASS, mention extraction/typing FAIL; follow-up #992<br>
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

**Important provider behavior — owner decision confirmed:** the extraction engine may return mention and relation candidates from the same extraction call. V6-A evaluates mentions/types only. Every relation candidate is `NOT_EVALUATED`: it is excluded from V6-A scoring and acceptance and must not be promoted, resolved, persisted as an accepted relation, or written to a graph. Raw extraction capture may retain the unjudged candidate solely as run evidence. Strict suppression at the provider boundary would require a separate, approved implementation change and is not part of V6-A.

## Confirmed reference provider

**Owner decision: approved — deterministic `regex` is the authoritative V6-A reference configuration.**

- `EXTRACTION_PROVIDER=regex`
- `EXTRACTION_CONSUMER_TENANT=synthetic-ingestion`
- No GPU model is loaded for the authoritative V6-A baseline.

An LLM reference is not part of this V6-A authorization. Any later LLM comparison is a separate immutable experiment and must name the exact model ID, prompt version/digest, and schema version/digest. GPU-5/GPU-7 model comparisons remain a separate parallel research track.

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
      `EXTRACTION_GRAPH_ENABLED=false`, `EXTRACTION_ONTOLOGY_ID=it-books`, and
      `CHUNK_STRATEGY=semantic-benchmark`.
- [ ] Production extraction remains SCEP-only; no local Tika/PDFBox/Markdown/
      `DocumentStructureService` fallback.
- [ ] Provider identity is persisted before extraction starts.
- [ ] The intended ontology is explicitly selected for extraction (`it-books`), not the global default `supply-chain`.
- [ ] `GET /v1/tenants/synthetic-ingestion/active-ontology-version?ontologyId=it-books` returns exactly one active release, and its digest matches the pinned `3a4a5edf...` value.
- [ ] The extraction resolver selects that intended ontology and records the resolved release; do not fabricate release identity in Cassandra.
- [ ] The run records model/prompt/schema provenance fields, or explicit `NOT_APPLICABLE` for
      deterministic regex.
- [ ] No GPU model, graph write, ontology promotion, or production endpoint is enabled.

## Run-v6a result

Run-v6a executed on the authorized baseline and FAILED before mention extraction.

- Operation `50f62621-a65b-4f35-8f64-d8556d50ff01`; ingestion run `f2a910fc-3b64-3dae-94f0-33e51e942d9a`.
- Canonical/chunk baseline PASS: 14/14 paths, populated offsets, preamble, conditional table ranges.
- Extraction consumer failed: `No active ontology release for tenant synthetic-ingestion`.
- `extraction_status=EXTRACTION_FAILED`; `extraction_results` rows `0`.
- Mention extraction FAIL; mention typing, canonical resolution, ontology validation, evidence binding, and graph remain NOT_RUN. Relation candidates NOT_EVALUATED.
- Follow-up: #987. No mentions were produced, so V6-A is not passed.
- Artifacts: `evaluation/it-books/synthetic-ingestion-v1/results/run-v6a/`.

## Run-v6a2 result

Run-v6a2 activated the pinned IT Books schema for tenant `synthetic-ingestion`, then retried V6-A. It also FAILED before mention extraction.

- Operation `c3958c1f-7d93-45e5-83a8-ab6bb109d3a2`; ingestion run `1fdb0b91-8a5f-3780-b63f-6eab60833211`.
- Canonical/chunk baseline PASS: 14/14 paths, populated offsets, preamble, conditional table ranges.
- IT Books schema activated with digest `3a4a5edf...`, matching the pinned release digest.
- Active IT Books release ID `bf3deca4-5d87-45ba-b1a3-3c575d09fc4f` (new activation UUID; pinned `47fe...`).
- The extraction resolver requests the default `supply-chain` ontology and receives 404; it does not select `it-books`.
- `extraction_status=EXTRACTION_FAILED`; `extraction_results` rows `0`; zero mentions/types.
- Follow-up: #989 (ontology selection); #987 (environment prerequisite). V6-A is not passed.
- Artifacts: `evaluation/it-books/synthetic-ingestion-v1/results/run-v6a2/`.

## Run-v6a3 result

Run-v6a3 executed V6-A end to end. Ontology selection passed; mention extraction and typing failed acceptance.

- Operation `1582429b-a059-400b-b41c-1f2ca1a1313a`; ingestion run `3e70ac62-78c8-399e-af64-ade073a87a56`.
- Platform `6308462b`; Content Extractor `c58a097`; `EXTRACTION_ONTOLOGY_ID=it-books`; provider `regex`.
- Canonical/chunk baseline PASS: 14/14, offsets, preamble, conditional table ranges.
- Ontology selection PASS: active release `7f627815-b9f8-43a0-8785-751188e7d944`, digest matches pinned `3a4a5edf...`.
- Mention extraction FAIL: 85 extracted, 1 exact match, 17 overlap matches, 68 false positives against 25 gold mentions.
- Mention typing FAIL: 3/17 matched mentions typed correctly; only `Concept`/`Identifier` emitted.
- Negative mention assertions FAIL: `SPDX-License-Identifier` and `Author` label emitted as mentions.
- Resolution/ontology/evidence/graph `NOT_RUN`; relation candidates `NOT_EVALUATED`; graph writes 0.
- Follow-up: #992. V6-A is not passed; V6-B remains unauthorized.
- Artifacts: `evaluation/it-books/synthetic-ingestion-v1/results/run-v6a3/`.

## V6-A acceptance checks

- [ ] Run-v5 canonical evidence remains the baseline; no offset, identity, preamble, or table-policy regression.
- [ ] 14/14 section paths remain present with canonical offsets.
- [ ] Mention extraction has explicit `PASS`/`PARTIAL`/`FAIL`/`NOT_RUN`/`CONDITIONAL` status with denominators.
- [ ] Exact and overlap matches are reported separately from unjudged cases.
- [ ] Typing outcomes are reported separately from mention extraction.
- [ ] Every accepted mention has a canonical source range and source identity.
- [ ] Negative mention assertions are evaluated at mention level.
- [ ] Canonical resolution is explicitly `NOT_RUN`.
- [ ] Relation candidates are `NOT_EVALUATED` and excluded from V6-A scoring/acceptance; no relation is promoted or persisted as an accepted relation. Canonical resolution, ontology validation, evidence binding, and graph construction remain `NOT_RUN`.
- [ ] Execution provenance includes provider/engine identity, configuration, and model/prompt/schema state.
- [ ] Immutable run-v6a artifacts include manifest, raw captures, comparisons, image digests, and `SHA256SUMS`.
- [ ] No gold, scoring, ontology, fixture, or production behavior changes.

## Proposed authorization wording

> Authorize run-v6a on Platform `265748db` and Content Extractor `c58a097` using the unchanged IT Books fixture, gold, and ontology. Enable mention extraction and typing only; keep canonical resolution, ontology validation, evidence binding, and graph construction disabled, and mark relation extraction not evaluated. This authorization does not permit changes to gold, scoring, or production behavior.

## Stop conditions

Stop before execution if any of the following is true:

- baseline commits or frozen input identities do not match;
- the intended ontology is not explicitly selected, or the resolved active release digest does not match the pinned digest;
- no active ontology release exists for the intended ontology and no approved no-ontology V6-A configuration is in place;
- the resolved configuration enables resolution, graph writes, or ontology promotion;
- a model/prompt/schema identity is required but missing;
- relation candidates could be promoted or written to a graph;
- the run requires gold, scoring, ontology, or production changes.

## Boundaries

- No production code, persistence schema, ontology, fixture, gold, baseline, scoring, or denominator changes.
- No graph projection, GPU model load, or authorization expansion.
- Do not revive production source-span integration (#954).
- `schema_digest` (#32) remains independent and non-blocking.
