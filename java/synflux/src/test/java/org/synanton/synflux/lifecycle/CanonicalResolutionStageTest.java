package org.synanton.synflux.lifecycle;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.synanton.contentcache.ContentMetadata;
import org.synanton.contentcache.ContentStore;
import org.synanton.contentcache.ContentStoreException;
import org.synanton.contentcache.FileSystemContentStore;
import org.synanton.synflux.experiment.ArtifactReference;
import org.synanton.synflux.experiment.CanonicalCatalogPin;
import org.synanton.synflux.experiment.CanonicalResolutionInput;
import org.synanton.synflux.experiment.CanonicalResolutionObservation;
import org.synanton.synflux.experiment.CanonicalResolutionOutcome;
import org.synanton.synflux.experiment.CanonicalResolutionReport;
import org.synanton.synflux.experiment.CanonicalResolutionStage;
import org.synanton.synflux.experiment.EvaluationReport;
import org.synanton.synflux.experiment.ExperimentDefinition;
import org.synanton.synflux.experiment.ExperimentDefinitionLoader;
import org.synanton.synflux.experiment.ExperimentJson;
import org.synanton.synflux.experiment.ExperimentOutcome;
import org.synanton.synflux.experiment.ExperimentRunManifest;
import org.synanton.synflux.experiment.ExperimentRunRecorder;
import org.synanton.synflux.experiment.StageArtifactRecorder;
import org.synanton.synflux.experiment.StageObservation;
import org.synanton.synflux.experiment.TypedMentionCandidate;
import org.synanton.synflux.extraction.ontology.OntologyRelease;
import org.synanton.synflux.pipeline.StageContext;
import org.synanton.synflux.resolution.CanonicalCatalog;
import org.synanton.synflux.resolution.CanonicalConcept;
import org.synanton.synflux.resolution.DeterministicEntityResolver;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CanonicalResolutionStageTest {

    private static final Instant BASE_TIME = Instant.parse("2026-12-21T12:00:00Z");
    private static final Clock CLOCK = Clock.fixed(BASE_TIME, ZoneOffset.UTC);
    private static final String TENANT = "synthetic-ingestion";
    private static final String STAGE_ID = "canonical-resolution";
    private static final String VARIANT = "reference-semantic-benchmark";
    private static final String PROJECT_RELEASE_ID = "project-release-synthetic";
    private static final String PROJECT_RELEASE_DIGEST = "sha256:" + "e".repeat(64);
    private static final String BINDING_CONTRACT_VERSION = "ontology-binding-resolution-v1";

    @TempDir
    Path tempDir;

    @Test
    void resolvesExactAliasAndRecordsExplicitUnresolvedAmbiguousAndRejectedOutcomes() throws Exception {
        Loaded loaded = loadDefinition();
        CanonicalCatalog catalog = catalog();
        Fixture fixture = fixture(loaded, "canonical-resolution-run-1", tempDir.resolve("content-cache"));
        OntologyRelease binding = validBinding(loaded, TENANT);
        List<TypedMentionCandidate> candidates = List.of(
                new TypedMentionCandidate("m-label",
                        "Think Python: How to Think Like a Computer Scientist", "Book"),
                new TypedMentionCandidate("m-alias", "Allen Downey", "Author"),
                new TypedMentionCandidate("m-unresolved", "Data Structures", "DataStructure"),
                new TypedMentionCandidate("m-ambiguous", "Model", "Algorithm"),
                new TypedMentionCandidate("m-rejected", "Allen Downey", "Concept"));
        CanonicalResolutionInput input = input(loaded, TENANT, binding, catalog, candidates);

        CanonicalResolutionReport report = fixture.stage().apply(input,
                new StageContext(TENANT, "job-1", null));

        assertThat(report.schemaVersion()).isEqualTo(CanonicalResolutionReport.SCHEMA_VERSION);
        assertThat(report.tenantId()).isEqualTo(TENANT);
        assertThat(report.bindingSource()).isEqualTo("WORKSPACE_DEFAULT");
        assertThat(report.bindingId()).isEqualTo("binding-1");
        assertThat(report.bindingRevision()).isEqualTo(1L);
        assertThat(report.bindingScopeType()).isEqualTo("WORKSPACE_DEFAULT");
        assertThat(report.bindingScopeKey()).isEqualTo(TENANT);
        assertThat(report.projectReleaseId()).isEqualTo(PROJECT_RELEASE_ID);
        assertThat(report.projectReleaseDigest()).isEqualTo(PROJECT_RELEASE_DIGEST);
        assertThat(report.ontologyId()).isEqualTo(loaded.definition().ontology().ontologyId());
        assertThat(report.ontologyReleaseId()).isEqualTo(loaded.definition().ontology().releaseId());
        assertThat(report.ontologyReleaseDigest()).isEqualTo(loaded.definition().ontology().releaseDigest());
        assertThat(report.bindingContractVersion()).isEqualTo(BINDING_CONTRACT_VERSION);
        assertThat(report.catalogVersion()).isEqualTo(catalog.version());
        assertThat(report.catalogDigest()).isEqualTo(catalog.digest());
        assertThat(report.strategyVersion()).isEqualTo(DeterministicEntityResolver.STRATEGY_VERSION);
        assertThat(report.upstreamMentionExtractionStatus())
                .isEqualTo(CanonicalResolutionStage.UPSTREAM_MENTION_EXTRACTION_STATUS);
        assertThat(report.outcomeCounts()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "RESOLVED", 2, "UNRESOLVED", 1, "AMBIGUOUS", 1, "REJECTED", 1));
        assertThat(report.diagnostics()).containsExactly(CanonicalResolutionStage.SYNTHETIC_INPUT_DIAGNOSTIC);
        assertThat(report.results()).extracting(CanonicalResolutionReport.CandidateResolution::mentionId)
                .containsExactly("m-label", "m-alias", "m-unresolved", "m-ambiguous", "m-rejected");

        CanonicalResolutionReport.CandidateResolution label = report.results().get(0);
        assertThat(label.outcome()).isEqualTo(CanonicalResolutionOutcome.RESOLVED);
        assertThat(label.resolutionStatus()).isEqualTo("RESOLVED");
        assertThat(label.canonicalId()).isEqualTo("canon:book:think-python");
        assertThat(label.matchMethod()).isEqualTo("EXACT_LABEL");
        assertThat(label.catalogDigest()).isEqualTo(catalog.digest());
        assertThat(label.strategyVersion()).isEqualTo(DeterministicEntityResolver.STRATEGY_VERSION);

        CanonicalResolutionReport.CandidateResolution alias = report.results().get(1);
        assertThat(alias.outcome()).isEqualTo(CanonicalResolutionOutcome.RESOLVED);
        assertThat(alias.canonicalId()).isEqualTo("canon:author:allen-b-downey");
        assertThat(alias.matchMethod()).isEqualTo("ALIAS");

        CanonicalResolutionReport.CandidateResolution unresolved = report.results().get(2);
        assertThat(unresolved.outcome()).isEqualTo(CanonicalResolutionOutcome.UNRESOLVED);
        assertThat(unresolved.canonicalId()).isNull();
        assertThat(unresolved.reason()).isEqualTo("NO_EXACT_LABEL_OR_ALIAS");

        CanonicalResolutionReport.CandidateResolution ambiguous = report.results().get(3);
        assertThat(ambiguous.outcome()).isEqualTo(CanonicalResolutionOutcome.AMBIGUOUS);
        assertThat(ambiguous.resolutionStatus()).isEqualTo("AMBIGUOUS");
        assertThat(ambiguous.canonicalId()).isNull();
        assertThat(ambiguous.reason()).isEqualTo("MULTIPLE_ALIAS_TARGETS");

        CanonicalResolutionReport.CandidateResolution rejected = report.results().get(4);
        assertThat(rejected.outcome()).isEqualTo(CanonicalResolutionOutcome.REJECTED);
        assertThat(rejected.resolutionStatus()).isEqualTo("TYPE_MISMATCH");
        assertThat(rejected.canonicalId()).isEqualTo("canon:author:allen-b-downey");
        assertThat(rejected.reason()).contains("PROPOSED_TYPE_Concept").contains("EXPECTED_Author");

        StageObservation stageObservation = stageObservation(fixture.recorder(), STAGE_ID);
        assertThat(stageObservation.outcome()).isEqualTo(ExperimentOutcome.PARTIAL);
        assertThat(stageObservation.diagnostic()).contains("SYNTHETIC_CANDIDATE_INPUT")
                .contains("mention extraction/typing remains NOT_RUN");
        assertThat(stageObservation.inputArtifact()).isNotNull();
        assertThat(stageObservation.outputArtifact()).isNotNull();
        assertThat(fixture.artifacts().read(stageObservation.outputArtifact()))
                .isEqualTo(ExperimentJson.bytes(report));
        assertThat(stageObservation.outputArtifact().sha256())
                .isEqualTo("sha256:" + ExperimentJson.sha256(ExperimentJson.bytes(report)));
        assertThat(stageObservation.inputArtifact().sha256())
                .isEqualTo("sha256:" + ExperimentJson.sha256(ExperimentJson.bytes(input)));

        ExperimentRunManifest manifest = manifest(fixture.recorder(), List.of("processing-run-1"));
        assertThat(manifest.observed().overallOutcome()).isEqualTo(ExperimentOutcome.PARTIAL);
        assertThat(manifest.observed().processingRunIds()).containsExactly("processing-run-1");
        CanonicalResolutionObservation observation = manifest.observed().canonicalResolution();
        assertThat(observation).isNotNull();
        assertThat(observation.stageId()).isEqualTo(STAGE_ID);
        assertThat(observation.bindingSource()).isEqualTo("WORKSPACE_DEFAULT");
        assertThat(observation.bindingId()).isEqualTo("binding-1");
        assertThat(observation.bindingRevision()).isEqualTo(1L);
        assertThat(observation.projectReleaseId()).isEqualTo(PROJECT_RELEASE_ID);
        assertThat(observation.ontologyReleaseId()).isEqualTo(loaded.definition().ontology().releaseId());
        assertThat(observation.ontologyReleaseDigest())
                .isEqualTo(loaded.definition().ontology().releaseDigest());
        assertThat(observation.catalogDigest()).isEqualTo(catalog.digest());
        assertThat(observation.outcomeCounts()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "RESOLVED", 2, "UNRESOLVED", 1, "AMBIGUOUS", 1, "REJECTED", 1));
        assertThat(observation.outcomes())
                .extracting(CanonicalResolutionObservation.CandidateOutcome::mentionId,
                        CanonicalResolutionObservation.CandidateOutcome::outcome)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("m-label", CanonicalResolutionOutcome.RESOLVED),
                        org.assertj.core.groups.Tuple.tuple("m-alias", CanonicalResolutionOutcome.RESOLVED),
                        org.assertj.core.groups.Tuple.tuple("m-unresolved", CanonicalResolutionOutcome.UNRESOLVED),
                        org.assertj.core.groups.Tuple.tuple("m-ambiguous", CanonicalResolutionOutcome.AMBIGUOUS),
                        org.assertj.core.groups.Tuple.tuple("m-rejected", CanonicalResolutionOutcome.REJECTED));
        assertThat(observation.artifact()).isEqualTo(stageObservation.outputArtifact());
        assertThat(manifest.requested().components())
                .extracting(ExperimentDefinition.ComponentPin::stageId)
                .contains("mention-extraction");
        assertThat(manifest.observed().stages())
                .filteredOn(stage -> "ontology-validation".equals(stage.stageId())
                        || "evidence-binding".equals(stage.stageId()))
                .hasSize(2)
                .allSatisfy(stage -> {
                    assertThat(stage.outcome()).isEqualTo(ExperimentOutcome.SKIPPED);
                    assertThat(stage.diagnostic()).startsWith("NOT_RUN:");
                });
    }

    @Test
    void exactCanonicalMatchOnlyProducesSucceededStage() throws Exception {
        Loaded loaded = loadDefinition();
        CanonicalCatalog catalog = catalog();
        Fixture fixture = fixture(loaded, "canonical-resolution-run-exact", tempDir.resolve("exact-store"));
        CanonicalResolutionInput input = input(loaded, TENANT, validBinding(loaded, TENANT), catalog,
                List.of(new TypedMentionCandidate("m1",
                        "Think Python: How to Think Like a Computer Scientist", "Book")));

        CanonicalResolutionReport report = fixture.stage().apply(input,
                new StageContext(TENANT, "job-exact", null));

        assertThat(report.outcomeCounts()).containsEntry("RESOLVED", 1)
                .containsEntry("UNRESOLVED", 0)
                .containsEntry("AMBIGUOUS", 0)
                .containsEntry("REJECTED", 0);
        assertThat(stageObservation(fixture.recorder(), STAGE_ID).outcome())
                .isEqualTo(ExperimentOutcome.SUCCEEDED);
        ExperimentRunManifest manifest = manifest(fixture.recorder(), List.of());
        assertThat(manifest.observed().overallOutcome()).isEqualTo(ExperimentOutcome.PARTIAL);
        assertThat(manifest.observed().canonicalResolution().outcomes()).singleElement()
                .satisfies(outcome -> {
                    assertThat(outcome.mentionId()).isEqualTo("m1");
                    assertThat(outcome.outcome()).isEqualTo(CanonicalResolutionOutcome.RESOLVED);
                    assertThat(outcome.canonicalId()).isEqualTo("canon:book:think-python");
                });
    }

    @Test
    void failsClosedOnTenantOntologyDigestCatalogBindingAndCandidateViolations() throws Exception {
        Loaded loaded = loadDefinition();
        CanonicalCatalog catalog = catalog();
        OntologyRelease valid = validBinding(loaded, TENANT);

        assertFailure(loaded, catalog, input(loaded, "other-tenant", valid, catalog,
                List.of(candidate("m1"))), TENANT, "tenant");
        assertFailure(loaded, catalog, input(loaded, TENANT,
                        new OntologyRelease("release:other", valid.releaseDigest(),
                                valid.projectReleaseId(), valid.projectReleaseDigest(),
                                valid.ontologyId(), valid.bindingSource(), valid.bindingId(),
                                valid.bindingRevision(), valid.bindingScopeType(),
                                valid.bindingScopeKey(), valid.bindingContractVersion()),
                        catalog, List.of(candidate("m1"))),
                TENANT, "pinned ontology release");
        assertFailure(loaded, catalog, input(loaded, TENANT,
                        new OntologyRelease(valid.releaseId(), "f".repeat(64),
                                valid.projectReleaseId(), valid.projectReleaseDigest(),
                                valid.ontologyId(), valid.bindingSource(), valid.bindingId(),
                                valid.bindingRevision(), valid.bindingScopeType(),
                                valid.bindingScopeKey(), valid.bindingContractVersion()),
                        catalog, List.of(candidate("m1"))),
                TENANT, "digest");
        assertFailure(loaded, catalog, input(loaded, TENANT,
                        new OntologyRelease(valid.releaseId(), valid.releaseDigest(),
                                valid.projectReleaseId(), valid.projectReleaseDigest(),
                                valid.ontologyId(), "REVOKED", valid.bindingId(),
                                valid.bindingRevision(), valid.bindingScopeType(),
                                valid.bindingScopeKey(), valid.bindingContractVersion()),
                        catalog, List.of(candidate("m1"))),
                TENANT, "invalid or revoked");
        assertFailure(loaded, catalog, input(loaded, TENANT,
                        new OntologyRelease(valid.releaseId(), valid.releaseDigest(),
                                valid.projectReleaseId(), valid.projectReleaseDigest(),
                                valid.ontologyId(), valid.bindingSource(), null,
                                valid.bindingRevision(), valid.bindingScopeType(),
                                valid.bindingScopeKey(), valid.bindingContractVersion()),
                        catalog, List.of(candidate("m1"))),
                TENANT, "binding identity");
        assertFailure(loaded, catalog, input(loaded, TENANT,
                        new OntologyRelease(valid.releaseId(), valid.releaseDigest(),
                                valid.projectReleaseId(), valid.projectReleaseDigest(),
                                valid.ontologyId(), valid.bindingSource(), valid.bindingId(),
                                valid.bindingRevision(), valid.bindingScopeType(),
                                "other-tenant", valid.bindingContractVersion()),
                        catalog, List.of(candidate("m1"))),
                TENANT, "tenant scope");
        assertFailure(loaded, catalog, input(loaded, TENANT,
                        new OntologyRelease(valid.releaseId(), valid.releaseDigest(),
                                valid.projectReleaseId(), valid.projectReleaseDigest(),
                                valid.ontologyId(), valid.bindingSource(), valid.bindingId(),
                                valid.bindingRevision(), valid.bindingScopeType(),
                                valid.bindingScopeKey(), "ontology-binding-resolution-v2"),
                        catalog, List.of(candidate("m1"))),
                TENANT, "contract version");
        assertFailure(loaded, catalog, new CanonicalResolutionInput(TENANT, valid, catalog,
                        new CanonicalCatalogPin(valid.ontologyId(), valid.releaseId(),
                                valid.releaseDigest(), catalog.version(), "0".repeat(64)),
                        List.of(candidate("m1"))),
                TENANT, "catalog");
        assertFailure(loaded, catalog, new CanonicalResolutionInput(TENANT, valid, catalog,
                        new CanonicalCatalogPin(valid.ontologyId(), valid.releaseId(),
                                valid.releaseDigest(), "other-catalog-v1", catalog.digest()),
                        List.of(candidate("m1"))),
                TENANT, "catalog");
        assertFailure(loaded, catalog, input(loaded, TENANT, valid, catalog,
                        List.of(new TypedMentionCandidate("", "Think Python", "Book"))),
                TENANT, "blank mentionId");
        assertFailure(loaded, catalog, input(loaded, TENANT, valid, catalog,
                        List.of(new TypedMentionCandidate("m1", "   ", "Book"))),
                TENANT, "blank surfaceForm");
        assertFailure(loaded, catalog, input(loaded, TENANT, valid, catalog,
                        List.of(new TypedMentionCandidate("m1", "Think Python", null))),
                TENANT, "blank proposedType");
        assertFailure(loaded, catalog, input(loaded, TENANT, valid, catalog,
                        List.of(new TypedMentionCandidate("m1", "Think Python", "   "))),
                TENANT, "blank proposedType");
        assertFailure(loaded, catalog, input(loaded, TENANT, valid, catalog,
                        List.of(candidate("m1"), candidate("m1"))),
                TENANT, "duplicate mentionId");
        assertFailure(loaded, catalog, new CanonicalResolutionInput(TENANT, valid, catalog,
                        catalogPin(loaded, catalog), null),
                TENANT, "Candidate input is missing");
        assertFailure(loaded, catalog, new CanonicalResolutionInput(TENANT, valid, catalog,
                        catalogPin(loaded, catalog), Arrays.asList((TypedMentionCandidate) null)),
                TENANT, "null candidate");
    }

    @Test
    void retryProducesStableResolutionArtifactsAndPreservesManifestProvenance() throws Exception {
        Loaded loaded = loadDefinition();
        CanonicalCatalog catalog = catalog();
        Path storeRoot = tempDir.resolve("retry-store");
        Fixture first = fixture(loaded, "canonical-resolution-retry", storeRoot);
        Fixture second = fixture(loaded, "canonical-resolution-retry", storeRoot);
        CanonicalResolutionInput input = input(loaded, TENANT, validBinding(loaded, TENANT), catalog,
                List.of(candidate("m1"), new TypedMentionCandidate("m2", "Data Structures", "DataStructure")));

        CanonicalResolutionReport firstReport = first.stage().apply(input,
                new StageContext(TENANT, "job-retry-1", null));
        CanonicalResolutionReport secondReport = second.stage().apply(input,
                new StageContext(TENANT, "job-retry-2", null));

        assertThat(secondReport).isEqualTo(firstReport);
        StageObservation firstObservation = stageObservation(first.recorder(), STAGE_ID);
        StageObservation secondObservation = stageObservation(second.recorder(), STAGE_ID);
        assertThat(secondObservation.outputArtifact()).isEqualTo(firstObservation.outputArtifact());
        assertThat(secondObservation.inputArtifact()).isEqualTo(firstObservation.inputArtifact());
        assertThat(second.artifacts().read(secondObservation.outputArtifact()))
                .isEqualTo(first.artifacts().read(firstObservation.outputArtifact()));
        assertThat(first.recorder().build(BASE_TIME.plusSeconds(1).toString(), "", "", "",
                        probeEvaluation(), List.of("processing-run-original"), List.of())
                .observed().canonicalResolution().artifact())
                .isEqualTo(second.recorder().build(BASE_TIME.plusSeconds(1).toString(), "", "", "",
                        probeEvaluation(), List.of("processing-run-original"), List.of())
                        .observed().canonicalResolution().artifact());
        ExperimentRunManifest manifest = second.recorder().build(
                BASE_TIME.plusSeconds(1).toString(), "operation-1", "workflow-1", "run-1",
                probeEvaluation(), List.of("processing-run-original"), List.of());
        assertThat(manifest.runId()).isEqualTo("canonical-resolution-retry");
        assertThat(manifest.observed().processingRunIds()).containsExactly("processing-run-original");
        assertThat(manifest.observed().canonicalResolution().outcomeCounts())
                .containsEntry("RESOLVED", 1).containsEntry("UNRESOLVED", 1);
        assertThat(second.artifacts().read(manifest.observed().canonicalResolution().artifact()))
                .isEqualTo(ExperimentJson.bytes(secondReport));
    }

    @Test
    void definitionWithoutCanonicalResolutionStageKeepsPreviousManifestCompatibility() throws Exception {
        Path definitionPath = repoRoot().resolve(
                "evaluation/experiment-factory/synthetic-ingestion-v1/experiment-v1.json");
        ObjectNode definition = (ObjectNode) new ObjectMapper().readTree(definitionPath.toFile());
        var stages = ((ObjectNode) definition.get("pipeline")).withArray("stages");
        for (int i = stages.size() - 1; i >= 0; i--) {
            if (STAGE_ID.equals(stages.get(i).asText())) {
                stages.remove(i);
            }
        }
        var components = definition.withArray("components");
        for (int i = components.size() - 1; i >= 0; i--) {
            if (STAGE_ID.equals(components.get(i).path("stage_id").asText())) {
                components.remove(i);
            }
        }
        Path compatPath = tempDir.resolve("experiment-without-canonical-resolution.json");
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(compatPath.toFile(), definition);
        Loaded loaded = new Loaded(ExperimentDefinitionLoader.load(repoRoot(), compatPath));
        ExperimentRunRecorder recorder = new ExperimentRunRecorder(
                loaded.loaded(), VARIANT, "canonical-resolution-compat",
                "test:authorization:canonical-resolution", CLOCK);

        ExperimentRunManifest manifest = manifest(recorder, List.of("processing-run-legacy"));

        assertThat(manifest.requested().components())
                .extracting(ExperimentDefinition.ComponentPin::stageId)
                .doesNotContain(STAGE_ID)
                .contains("binding-resolve", "acquire", "extract", "chunk", "persist");
        assertThat(manifest.observed().mentionExtraction()).isNull();
        assertThat(manifest.observed().canonicalResolution()).isNull();
        assertThat(manifest.observed().processingRunIds()).containsExactly("processing-run-legacy");
        assertThat(manifest.observed().stages())
                .filteredOn(stage -> "ontology-validation".equals(stage.stageId())
                        || "evidence-binding".equals(stage.stageId()))
                .allSatisfy(stage -> assertThat(stage.outcome()).isEqualTo(ExperimentOutcome.SKIPPED));
    }

    @Test
    void inputArtifactStorageFailureRecordsFailedObservationWithoutOutput() throws Exception {
        Loaded loaded = loadDefinition();
        CanonicalCatalog catalog = catalog();
        ContentStore store = mock(ContentStore.class);
        when(store.put(anyString(), any(byte[].class), any(ContentMetadata.class)))
                .thenThrow(new ContentStoreException("simulated put failure"));
        StageArtifactRecorder artifacts = new StageArtifactRecorder(store, TENANT, "experiment:test");
        ExperimentRunRecorder recorder = new ExperimentRunRecorder(
                loaded.loaded(), VARIANT, "canonical-resolution-store-failure",
                "test:authorization:canonical-resolution", CLOCK);
        CanonicalResolutionStage stage = new CanonicalResolutionStage(
                STAGE_ID, loaded.loaded().pinsForVariant(VARIANT).get(STAGE_ID),
                loaded.definition().ontology(), artifacts, recorder, CLOCK);
        CanonicalResolutionInput input = input(loaded, TENANT, validBinding(loaded, TENANT), catalog,
                List.of(candidate("m1")));

        assertThatThrownBy(() -> stage.apply(input, new StageContext(TENANT, "job-store-failure", null)))
                .isInstanceOf(ContentStoreException.class)
                .hasMessageContaining("simulated put failure");

        ExperimentRunManifest manifest = manifest(recorder, List.of());
        assertThat(manifest.observed().overallOutcome()).isEqualTo(ExperimentOutcome.FAILED);
        assertThat(manifest.observed().canonicalResolution()).isNull();
        StageObservation failed = manifest.observed().stages().stream()
                .filter(observation -> STAGE_ID.equals(observation.stageId()))
                .findFirst().orElseThrow();
        assertThat(failed.outcome()).isEqualTo(ExperimentOutcome.FAILED);
        assertThat(failed.inputArtifact()).isNull();
        assertThat(failed.outputArtifact()).isNull();
        assertThat(failed.diagnostic()).contains("simulated put failure");
    }

    @Test
    void failedRetryClearsPreviousSuccessfulCanonicalResolutionManifestEvidence() throws Exception {
        Loaded loaded = loadDefinition();
        CanonicalCatalog catalog = catalog();
        Fixture fixture = fixture(loaded, "canonical-resolution-retry-failure",
                tempDir.resolve("retry-failure-store"));
        CanonicalResolutionInput validInput = input(loaded, TENANT, validBinding(loaded, TENANT),
                catalog, List.of(candidate("m1")));

        fixture.stage().apply(validInput, new StageContext(TENANT, "job-success", null));
        assertThat(manifest(fixture.recorder(), List.of("processing-run-original"))
                .observed().canonicalResolution()).isNotNull();

        CanonicalResolutionInput invalidInput = input(loaded, TENANT, validBinding(loaded, TENANT),
                catalog, List.of(new TypedMentionCandidate("m1", "Think Python", null)));
        assertThatThrownBy(() -> fixture.stage().apply(invalidInput,
                new StageContext(TENANT, "job-failed-retry", null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("blank proposedType");

        ExperimentRunManifest manifest = manifest(fixture.recorder(), List.of("processing-run-original"));
        assertThat(manifest.observed().overallOutcome()).isEqualTo(ExperimentOutcome.FAILED);
        assertThat(manifest.observed().canonicalResolution()).isNull();
        assertThat(manifest.observed().processingRunIds()).containsExactly("processing-run-original");
        assertThat(manifest.observed().stages())
                .filteredOn(observation -> STAGE_ID.equals(observation.stageId()))
                .extracting(StageObservation::outcome)
                .containsExactly(ExperimentOutcome.SUCCEEDED, ExperimentOutcome.FAILED);
    }

    private void assertFailure(
            Loaded loaded,
            CanonicalCatalog catalog,
            CanonicalResolutionInput input,
            String contextTenant,
            String messageFragment
    ) throws Exception {
        Path store = Files.createTempDirectory(tempDir, "failure-");
        Fixture fixture = fixture(loaded, "canonical-resolution-failure", store);
        assertThatThrownBy(() -> fixture.stage().apply(input,
                new StageContext(contextTenant, "job-failure", null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(messageFragment);
        ExperimentRunManifest manifest = manifest(fixture.recorder(), List.of());
        assertThat(manifest.observed().overallOutcome()).isEqualTo(ExperimentOutcome.FAILED);
        assertThat(manifest.observed().canonicalResolution()).isNull();
        StageObservation failed = manifest.observed().stages().stream()
                .filter(stage -> STAGE_ID.equals(stage.stageId())).findFirst().orElseThrow();
        assertThat(failed.outcome()).isEqualTo(ExperimentOutcome.FAILED);
        assertThat(failed.diagnostic()).contains(messageFragment);
        assertThat(failed.inputArtifact()).isNotNull();
        assertThat(failed.outputArtifact()).isNull();
    }

    private static TypedMentionCandidate candidate(String mentionId) {
        return new TypedMentionCandidate(mentionId, "Think Python", "Book");
    }

    private static EvaluationReport probeEvaluation() {
        return new EvaluationReport("probe", "probe", "probe", "PASS", Map.of(), Map.of(), "");
    }

    private static ExperimentRunManifest manifest(ExperimentRunRecorder recorder, List<String> processingRunIds) {
        return recorder.build(BASE_TIME.plusSeconds(1).toString(), "operation-1", "workflow-1",
                "ingestion-run-1", probeEvaluation(), processingRunIds, List.of());
    }

    private static StageObservation stageObservation(ExperimentRunRecorder recorder, String stageId) {
        ExperimentRunManifest manifest = manifest(recorder, List.of());
        return manifest.observed().stages().stream()
                .filter(stage -> stageId.equals(stage.stageId()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing observation for " + stageId));
    }

    private Fixture fixture(Loaded loaded, String runId, Path contentStoreRoot) {
        FileSystemContentStore contentStore = new FileSystemContentStore(contentStoreRoot);
        StageArtifactRecorder artifacts = new StageArtifactRecorder(contentStore, TENANT, "experiment:test");
        ExperimentRunRecorder recorder = new ExperimentRunRecorder(
                loaded.loaded(), VARIANT, runId, "test:authorization:canonical-resolution", CLOCK);
        ExperimentDefinition.ComponentPin pin =
                loaded.loaded().pinsForVariant(VARIANT).get(STAGE_ID);
        CanonicalResolutionStage stage = new CanonicalResolutionStage(
                STAGE_ID, pin, loaded.definition().ontology(), artifacts, recorder, CLOCK);
        return new Fixture(stage, artifacts, recorder);
    }

    private static CanonicalResolutionInput input(
            Loaded loaded,
            String tenantId,
            OntologyRelease binding,
            CanonicalCatalog catalog,
            List<TypedMentionCandidate> candidates
    ) {
        return new CanonicalResolutionInput(
                tenantId, binding, catalog, catalogPin(loaded, catalog), candidates);
    }

    private static CanonicalCatalogPin catalogPin(Loaded loaded, CanonicalCatalog catalog) {
        ExperimentDefinition.Ontology ontology = loaded.definition().ontology();
        return new CanonicalCatalogPin(
                ontology.ontologyId(), ontology.releaseId(), ontology.releaseDigest(),
                catalog.version(), catalog.digest());
    }

    private static OntologyRelease validBinding(Loaded loaded, String tenantId) {
        ExperimentDefinition.Ontology ontology = loaded.definition().ontology();
        return new OntologyRelease(
                ontology.releaseId(), ontology.releaseDigest(),
                PROJECT_RELEASE_ID, PROJECT_RELEASE_DIGEST,
                ontology.ontologyId(), "WORKSPACE_DEFAULT",
                "binding-1", 1L, "WORKSPACE_DEFAULT", tenantId,
                BINDING_CONTRACT_VERSION);
    }

    private static CanonicalCatalog catalog() {
        return new CanonicalCatalog("it-books-canonical-v1", List.of(
                new CanonicalConcept("canon:book:think-python",
                        "Think Python: How to Think Like a Computer Scientist",
                        "Book", List.of("Think Python")),
                new CanonicalConcept("canon:author:allen-b-downey",
                        "Allen B. Downey", "Author", List.of("Allen Downey")),
                new CanonicalConcept("canon:concept:model-a", "Model A", "Algorithm", List.of("Model")),
                new CanonicalConcept("canon:concept:model-b", "Model B", "Concept", List.of("Model"))));
    }

    private static Loaded loadDefinition() {
        Path root = repoRoot();
        return new Loaded(ExperimentDefinitionLoader.load(root,
                root.resolve("evaluation/experiment-factory/synthetic-ingestion-v1/experiment-v1.json")));
    }

    private static Path repoRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.exists(current.resolve("settings.gradle.kts"))
                    && Files.exists(current.resolve(
                    "evaluation/experiment-factory/synthetic-ingestion-v1/experiment-v1.json"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("repository root not found");
    }

    private record Fixture(
            CanonicalResolutionStage stage,
            StageArtifactRecorder artifacts,
            ExperimentRunRecorder recorder
    ) {
    }

    private record Loaded(ExperimentDefinitionLoader.LoadedExperiment loaded) {
        ExperimentDefinition definition() {
            return loaded.definition();
        }
    }
}
