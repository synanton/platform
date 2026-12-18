# Demo Phase 5 relation fixture, validation, promotion, and graph evidence (#1092)

Status: implementation evidence for [#1092](https://github.com/synanton/platform/issues/1092), parent checkpoint [#888](https://github.com/synanton/platform/issues/888). #888 remains open pending a separately deployed journey rerun.

Baseline `main`: `807320211958fa5b3a2a43edc172a83ced0e0b47`.

## Pinned fixture and ontology release

| Item | Pinned value |
|---|---|
| Fixture ID | `phase5-relations-v1` |
| Fixture file | `evaluation/corpus/phase5-relations-v1.txt` |
| Fixture SHA-256 | `a1f4863805f6eb2eff5a5ec0453485e367fdcf6953f61476957dd60e538c2f6c` |
| Fixture manifest | `evaluation/phase5-relations-v1.json` |
| Ontology ID | `supply-chain` |
| Ontology version | `1.0.0` |
| Fixture release ID | `release-phase5-supply-chain-v1` |
| Pinned TTL | `java/syntology/src/main/resources/sample-ontology.ttl` |
| Pinned TTL SHA-256 | `14475ccbfbdea2d810dcc738c8b20dd78a5f068c7fa0d7c377d6e9f6a4aab23a` |
| Ontology release digest | `e3b325b454f77d6d7ec863f56fdb0e1a37e56209b3987efa440af013367e2af5` |

The fixture manifest pins the immutable fixture/release contract above. On a deployed environment, the runtime `releaseId` is the instance row identifier returned by `GET /v1/tenants/<tenant>/active-ontology-version?ontologyId=supply-chain`; its `ontologyId`, version, and `releaseDigest` must equal the row above before recording the operational rerun. A fresh seeded `supply-chain` `1.0.0` release has this digest; no ontology validator or release migration is changed by this work.

## Prior five rejected candidates — diagnosis

The failing deployed source references from #888 were `demo-phase5-rel-1795546088` / version `026069b6-216c-54b1-919d-97f31b20f883`. Their source bytes and per-candidate JSON were not committed to the repository. The only committed relation bearing fixture with exactly five candidates is `e650-live-dense-v2` in `evaluation/llm-predictions.json`; replaying those five against the pinned `supply-chain` ontology gives:

| # | Subject (proposed type) | Predicate | Object (proposed type) | Outcome under pinned ontology | Root cause |
|---:|---|---|---|---|---|
| 1 | `Zephyr-9 platform` (`MaintenanceSystem`) | `has_component` | `auxiliary coolant manifold` (`Component`) | `unknown_predicate` | fixture intent uses a predicate absent from the pinned ontology |
| 2 | `technicians` (`Concept`) | `performs_on` | `manifold pressure drift` (`Measurement`) | `unknown_predicate` | fixture intent uses an unsupported verb and roles |
| 3 | `technicians` (`Concept`) | `verifies` | `titanium retaining fasteners` (`Component`) | `unknown_predicate` | fixture intent uses an unsupported verb |
| 4 | `technicians` (`Concept`) | `replaces` | `titanium retaining fasteners` (`Component`) | `unknown_predicate` | fixture intent uses an unsupported verb |
| 5 | `Zephyr-9 platform` (`MaintenanceSystem`) | `tested_every` | `fifth audit cycle` (`Time`) | `domain_mismatch` | `tested_every` requires domain `Component`; subject is `MaintenanceSystem`; range `Time` is valid |

The earlier aggregate record also named `range_mismatch`. The frozen five-candidate prediction does not deterministically produce that code; live deployed model output was not persisted, so the exact fifth-result type cannot be reconstructed from repository state. This discrepancy is retained explicitly rather than inventing a candidate. The new negative-control matrix below keeps `range_mismatch` covered. `SyntologyIntegrationTest#priorFiveE650PredictionCandidatesReplayAgainstPinnedOntology` reproduces all five per-candidate outcomes against the pinned ontology.

**Classification:** fixture intent and extraction candidates were matched to the wrong lexical/type contract, not a validator defect. The pinned ontology already supplies compatible predicates (`requires`, `tested_every`, `replaced_every`, `records`) when endpoints have the declared types. No validation weakening or ontology constraint broadening is justified.

## Replacement fixture contract

The committed fixture is deterministic, versioned, and has four intended valid relations plus three explicit negative controls:

| Candidate | Subject type | Predicate | Object type | Expected result |
|---|---|---|---|---|
| `p1` | `MaintenanceSystem` | `requires` | `Component` | valid |
| `p2` | `Component` | `tested_every` | `Time` | valid |
| `p3` | `Component` | `replaced_every` | `Time` | valid |
| `p4` | `Concept` | `records` | `Measurement` | valid |
| `n1` | `MaintenanceSystem` | `has_component` | `Component` | `unknown_predicate` |
| `n2` | `Measurement` | `tested_every` | `Time` | `domain_mismatch` |
| `n3` | `Component` | `tested_every` | `Measurement` | `range_mismatch` |

All mention character spans are checked against the fixture text and all candidate evidence spans are retained in the manifest.

## Evidence and promotion result

`SyntologyIntegrationTest#phase5RelationFixtureMatchesPinnedOntologyAndValidationContract` verifies:

- fixture and TTL checksums and the ontology release digest;
- the seeded `demo` `supply-chain` `1.0.0` row has the pinned digest and a non-blank immutable `releaseId`;
- every mention span matches the fixture bytes;
- every positive triple returns `conformant=true` with no violations from `POST /api/v1/ontology/validate-relation`;
- each negative candidate returns `conformant=false` with its expected code.

`IngestionActivationIntegrationTest#phase5FixtureRelationPromotionAndDocumentGraphEvidence` uses disposable tenant `tenant-1092-phase5` and drives the fixture through extraction, graph commit, explicit generation promotion, resolution, canonical relation promotion, and document-graph read:

- all seven candidates are staged in extraction evidence; only four valid candidates become `VALID` promotion rows;
- the generation carries ontology release ID `release-phase5-supply-chain-v1` and the pinned digest; explicit promotion makes the generation current and replay is idempotent;
- `GET`-equivalent document graph read returns the nine mention nodes and exactly four edges (`requires`, `tested_every`, `replaced_every`, `records`); `has_component` and the two malformed `tested_every` controls are absent;
- each returned edge has non-blank endpoint mention IDs in nodes, `promotion_state=CURRENT`, a canonical relation ID, evidence chunk `{content_ref}:0`, the manifest evidence offsets, the promoted extraction generation, and source generation provenance;
- the other tenant sees zero nodes/edges/evidence; repeating extraction, promotion producer, and canonical promotion leaves four edges/evidence rows with no duplicates.

A graph-read defect was also fixed: the Neo4j document-graph edge query had selected non-existent relationship endpoint properties, returning null `subject_mention_id`/`object_mention_id`; it now projects the matched endpoint mention IDs.

## Reproduction commands

```bash
./gradlew :java:syntology:test -PskipUi \
  --tests 'org.synanton.syntology.SyntologyIntegrationTest.phase5RelationFixtureMatchesPinnedOntologyAndValidationContract'

./gradlew :java:relix:test \
  --tests 'org.synanton.relix.integration.IngestionActivationIntegrationTest.phase5FixtureRelationPromotionAndDocumentGraphEvidence'
```

Both pass on the baseline above. Full relevant module/CI regression results are recorded in the pull request. Deployed #888 verification must still rerun submit → process → promote → graph with recorded image digests and the active release ID/digest pair; this report does not declare #888 complete.
