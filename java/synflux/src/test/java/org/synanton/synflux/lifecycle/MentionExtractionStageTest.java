package org.synanton.synflux.lifecycle;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.synanton.contentcache.FileSystemContentStore;
import org.synanton.extraction.engine.ExtractionContext;
import org.synanton.extraction.engine.ExtractionResult;
import org.synanton.extraction.engine.PreEntity;
import org.synanton.extraction.engine.TextSegment;
import org.synanton.extraction.engine.regex.RegexExtractorAdapter;
import org.synanton.ingestioncache.client.IngestionCacheClient;
import org.synanton.ingestioncache.domain.ExtractionResultRow;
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
import org.synanton.synflux.experiment.MentionExtractionObservation;
import org.synanton.synflux.experiment.MentionExtractionReport;
import org.synanton.synflux.experiment.MentionExtractionRequest;
import org.synanton.synflux.experiment.MentionExtractionStage;
import org.synanton.synflux.experiment.StageArtifactRecorder;
import org.synanton.synflux.experiment.StageObservation;
import org.synanton.synflux.extraction.ontology.OntologyRelease;
import org.synanton.synflux.pipeline.StageContext;
import org.synanton.synflux.resolution.CanonicalCatalog;
import org.synanton.synflux.resolution.CanonicalConcept;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MentionExtractionStageTest {

    private static final Instant BASE_TIME = Instant.parse("2026-12-21T13:00:00Z");
    private static final Clock CLOCK = Clock.fixed(BASE_TIME, ZoneOffset.UTC);
    private static final String TENANT = "synthetic-ingestion";
    private static final String STAGE_ID = "mention-extraction";
    private static final String CANONICAL_STAGE_ID = "canonical-resolution";
    private static final String VARIANT = "reference-semantic-benchmark";
    private static final UUID CONTENT_REF = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID VERSION_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID GENERATION = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @TempDir
    Path tempDir;

    @Test
    void consumesRealRegexExtractionOutputsAndPreservesSourceEvidence() throws Exception {
        Loaded loaded = loadDefinition();
        IngestionCacheClient cache = mock(IngestionCacheClient.class);
        String text = "A **distributed system** is a collection. **Raft** is a consensus algorithm.";
        ExtractionResult real = new RegexExtractorAdapter()
                .extract(new TextSegment("chunk-0", text, 0),
                        new ExtractionContext(TENANT, CONTENT_REF.toString(), Set.of(),
                                VERSION_ID.toString()));
        ExtractionResultRow row = row(0, MAPPER.writeValueAsString(real.preEntities()));
        when(cache.listExtractionResults(TENANT, CONTENT_REF)).thenReturn(List.of(row));
        Fixture fixture = fixture(loaded, "mention-extraction-real", tempDir.resolve("real-store"),
                cache, loaded.loaded().pinsForVariant(VARIANT).get(STAGE_ID));

        MentionExtractionReport report = fixture.stage().apply(request(),
                new StageContext(TENANT, "job-real", null));

        assertThat(report.schemaVersion()).isEqualTo(MentionExtractionReport.SCHEMA_VERSION);
        assertThat(report.tenantId()).isEqualTo(TENANT);
        assertThat(report.contentRefId()).isEqualTo(CONTENT_REF.toString());
        assertThat(report.sourceVersionId()).isEqualTo(VERSION_ID.toString());
        assertThat(report.extractionGeneration()).isEqualTo(GENERATION.toString());
        assertThat(report.chunkCount()).isEqualTo(1);
        assertThat(report.candidateCount()).isEqualTo(real.preEntities().size());
        assertThat(report.diagnostics()).containsExactly(MentionExtractionStage.UPSTREAM_DIAGNOSTIC);
        assertThat(report.chunkProvenance()).singleElement().satisfies(provenance -> {
            assertThat(provenance.chunkOrdinal()).isZero();
            assertThat(provenance.extractedAt()).isEqualTo(BASE_TIME.toString());
            assertThat(provenance.promptVersion()).isEqualTo("unknown");
        });
        assertThat(report.candidates()).hasSize(real.preEntities().size());
        for (int index = 0; index < real.preEntities().size(); index++) {
            PreEntity source = real.preEntities().get(index);
            var candidate = report.candidates().get(index);
            assertThat(candidate.mentionId()).isEqualTo(source.mentionId());
            assertThat(candidate.surfaceForm()).isEqualTo(source.surfaceForm());
            assertThat(candidate.proposedType()).isEqualTo(source.proposedType());
            assertThat(candidate.sourceContentRefId()).isEqualTo(CONTENT_REF.toString());
            assertThat(candidate.sourceVersionId()).isEqualTo(VERSION_ID.toString());
            assertThat(candidate.chunkOrdinal()).isZero();
            assertThat(candidate.charStart()).isEqualTo(source.charStart());
            assertThat(candidate.charEnd()).isEqualTo(source.charEnd());
            assertThat(candidate.context()).isEqualTo(source.context());
            assertThat(candidate.extractionGeneration()).isEqualTo(GENERATION.toString());
            assertThat(candidate.hasCompleteSourceEvidence()).isTrue();
        }

        StageObservation observation = stageObservation(fixture.recorder(), STAGE_ID);
        assertThat(observation.outcome()).isEqualTo(ExperimentOutcome.SUCCEEDED);
        assertThat(observation.diagnostic()).isEqualTo(MentionExtractionStage.UPSTREAM_DIAGNOSTIC);
        assertThat(observation.inputArtifact()).isNotNull();
        assertThat(observation.outputArtifact()).isNotNull();
        assertThat(fixture.artifacts().read(observation.outputArtifact()))
                .isEqualTo(ExperimentJson.bytes(report));
        assertThat(observation.outputArtifact().sha256())
                .isEqualTo("sha256:" + ExperimentJson.sha256(ExperimentJson.bytes(report)));

        ExperimentRunManifest manifest = manifest(fixture.recorder(), List.of("processing-run-real"));
        assertThat(manifest.observed().overallOutcome()).isEqualTo(ExperimentOutcome.PARTIAL);
        MentionExtractionObservation mentionObservation = manifest.observed().mentionExtraction();
        assertThat(mentionObservation).isNotNull();
        assertThat(mentionObservation.stageId()).isEqualTo(STAGE_ID);
        assertThat(mentionObservation.tenantId()).isEqualTo(TENANT);
        assertThat(mentionObservation.contentRefId()).isEqualTo(CONTENT_REF.toString());
        assertThat(mentionObservation.sourceVersionId()).isEqualTo(VERSION_ID.toString());
        assertThat(mentionObservation.extractionGeneration()).isEqualTo(GENERATION.toString());
        assertThat(mentionObservation.chunkCount()).isEqualTo(1);
        assertThat(mentionObservation.candidateCount()).isEqualTo(real.preEntities().size());
        assertThat(mentionObservation.artifact()).isEqualTo(observation.outputArtifact());
        assertThat(mentionObservation.diagnostics()).containsExactly(MentionExtractionStage.UPSTREAM_DIAGNOSTIC);
        assertThat(manifest.observed().processingRunIds()).containsExactly("processing-run-real");
    }

    @Test
    void incompatibleRealTypedCandidateRemainsRejectedWithSourceEvidence() throws Exception {
        Loaded loaded = loadDefinition();
        IngestionCacheClient cache = mock(IngestionCacheClient.class);
        String text = "A **message** is a unit of information.";
        ExtractionResult real = new RegexExtractorAdapter()
                .extract(new TextSegment("chunk-0", text, 0),
                        new ExtractionContext(TENANT, CONTENT_REF.toString(), Set.of(),
                                VERSION_ID.toString()));
        assertThat(real.preEntities()).anySatisfy(entity -> {
            assertThat(entity.surfaceForm()).isEqualTo("message");
            assertThat(entity.proposedType()).isEqualTo("Concept");
        });
        when(cache.listExtractionResults(TENANT, CONTENT_REF)).thenReturn(
                List.of(row(0, MAPPER.writeValueAsString(real.preEntities()))));
        Fixture fixture = fixture(loaded, "mention-extraction-incompatible",
                tempDir.resolve("incompatible-store"), cache,
                loaded.loaded().pinsForVariant(VARIANT).get(STAGE_ID));
        MentionExtractionReport report = fixture.stage().apply(request(),
                new StageContext(TENANT, "job-incompatible", null));

        CanonicalCatalog catalog = new CanonicalCatalog("it-books-canonical-v1", List.of(
                new CanonicalConcept("canon:concept:message-wrong-type", "message", "Algorithm",
                        List.of())));
        OntologyRelease binding = validBinding(loaded);
        CanonicalCatalogPin catalogPin = catalogPin(loaded, catalog);
        ExperimentDefinition.ComponentPin canonicalPin =
                loaded.loaded().pinsForVariant(VARIANT).get(CANONICAL_STAGE_ID);
        CanonicalResolutionStage canonicalStage = new CanonicalResolutionStage(
                CANONICAL_STAGE_ID, canonicalPin, loaded.definition().ontology(),
                fixture.artifacts(), fixture.recorder(), CLOCK);
        CanonicalResolutionReport canonicalReport = canonicalStage.apply(
                new CanonicalResolutionInput(TENANT, binding, catalog, catalogPin,
                        report.candidates(),
                        MentionExtractionStage.UPSTREAM_MENTION_EXTRACTION_STATUS,
                        MentionExtractionStage.UPSTREAM_DIAGNOSTIC),
                new StageContext(TENANT, "job-incompatible-canonical", null));

        assertThat(canonicalReport.results()).anySatisfy(result -> {
            assertThat(result.surfaceForm()).isEqualTo("message");
            assertThat(result.outcome()).isEqualTo(CanonicalResolutionOutcome.REJECTED);
            assertThat(result.resolutionStatus()).isEqualTo("TYPE_MISMATCH");
            assertThat(result.canonicalId()).isEqualTo("canon:concept:message-wrong-type");
            assertThat(result.sourceContentRefId()).isEqualTo(CONTENT_REF.toString());
            assertThat(result.sourceVersionId()).isEqualTo(VERSION_ID.toString());
            assertThat(result.extractionGeneration()).isEqualTo(GENERATION.toString());
        });
        ExperimentRunManifest manifest = manifest(fixture.recorder(), List.of("processing-run-real"));
        CanonicalResolutionObservation observation = manifest.observed().canonicalResolution();
        assertThat(observation).isNotNull();
        assertThat(observation.upstreamMentionExtractionStatus()).isEqualTo("CONSUMED");
        assertThat(observation.outcomes()).anySatisfy(outcome -> {
            assertThat(outcome.surfaceForm()).isEqualTo("message");
            assertThat(outcome.outcome()).isEqualTo(CanonicalResolutionOutcome.REJECTED);
            assertThat(outcome.resolutionStatus()).isEqualTo("TYPE_MISMATCH");
            assertThat(outcome.sourceVersionId()).isEqualTo(VERSION_ID.toString());
            assertThat(outcome.extractionGeneration()).isEqualTo(GENERATION.toString());
        });
    }

    @Test
    void failsClosedOnMissingMalformedMismatchedAndDuplicateUpstreamOutputs() throws Exception {
        Loaded loaded = loadDefinition();
        IngestionCacheClient cache = mock(IngestionCacheClient.class);
        when(cache.listExtractionResults(TENANT, CONTENT_REF)).thenReturn(List.of());
        assertFailure(loaded, cache, 1, "No persisted mention extraction results found for source version");

        when(cache.listExtractionResults(TENANT, CONTENT_REF)).thenReturn(
                List.of(row(0, "{not-json")));
        assertFailure(loaded, cache, 1, "Malformed entities JSON");

        when(cache.listExtractionResults(TENANT, CONTENT_REF)).thenReturn(
                List.of(row(0, """
                        [{"mentionId":"m1","surfaceForm":"X","proposedType":"",
                          "charStart":0,"charEnd":1,"context":"ctx"}]
                        """)));
        assertFailure(loaded, cache, 1, "blank proposedType");

        when(cache.listExtractionResults(TENANT, CONTENT_REF)).thenReturn(
                List.of(row(0, """
                        [{"mentionId":"m1","surfaceForm":"X","proposedType":"Concept",
                          "charStart":5,"charEnd":5,"context":"ctx"}]
                        """)));
        assertFailure(loaded, cache, 1, "invalid offsets");

        when(cache.listExtractionResults(TENANT, CONTENT_REF)).thenReturn(
                List.of(row(0, """
                        [{"mentionId":"dup","surfaceForm":"X","proposedType":"Concept",
                          "charStart":0,"charEnd":1,"context":"ctx"}]
                        """),
                        row(1, """
                        [{"mentionId":"dup","surfaceForm":"Y","proposedType":"Concept",
                          "charStart":0,"charEnd":1,"context":"ctx"}]
                        """)));
        assertFailure(loaded, cache, 2, "Duplicate mentionId");

        when(cache.listExtractionResults(TENANT, CONTENT_REF)).thenReturn(
                List.of(row(0, """
                        [{"mentionId":"m1","surfaceForm":"X","proposedType":"Concept",
                          "charStart":0,"charEnd":1,"context":"ctx"}]
                        """)));
        assertFailure(loaded, cache, 2, "do not cover all expected chunks");

        when(cache.listExtractionResults(TENANT, CONTENT_REF)).thenReturn(
                List.of(new ExtractionResultRow(TENANT, CONTENT_REF, 0, UUID.randomUUID(),
                        "[]", "[]", BASE_TIME, "unknown", null, null, null, null,
                        GENERATION)));
        assertFailure(loaded, cache, 1, "do not match pinned source version or extraction generation");

        when(cache.listExtractionResults(TENANT, CONTENT_REF)).thenReturn(
                List.of(new ExtractionResultRow(TENANT, CONTENT_REF, 0, VERSION_ID,
                        "[]", "[]", BASE_TIME, "unknown", null, null, null, null,
                        UUID.randomUUID())));
        assertFailure(loaded, cache, 1, "do not match pinned source version or extraction generation");
    }

    @Test
    void retryProducesStableExtractionArtifactsAndFailedRetryClearsEvidence() throws Exception {
        Loaded loaded = loadDefinition();
        IngestionCacheClient cache = mock(IngestionCacheClient.class);
        String text = "A **distributed system** is a collection.";
        ExtractionResult real = new RegexExtractorAdapter()
                .extract(new TextSegment("chunk-0", text, 0),
                        new ExtractionContext(TENANT, CONTENT_REF.toString(), Set.of(),
                                VERSION_ID.toString()));
        ExtractionResultRow row = row(0, MAPPER.writeValueAsString(real.preEntities()));
        when(cache.listExtractionResults(TENANT, CONTENT_REF)).thenReturn(List.of(row));
        Path storeRoot = tempDir.resolve("retry-store");
        Fixture first = fixture(loaded, "mention-extraction-retry", storeRoot, cache,
                loaded.loaded().pinsForVariant(VARIANT).get(STAGE_ID));
        Fixture second = fixture(loaded, "mention-extraction-retry", storeRoot, cache,
                loaded.loaded().pinsForVariant(VARIANT).get(STAGE_ID));

        MentionExtractionReport firstReport = first.stage().apply(request(),
                new StageContext(TENANT, "job-retry-1", null));
        MentionExtractionReport secondReport = second.stage().apply(request(),
                new StageContext(TENANT, "job-retry-2", null));

        assertThat(secondReport).isEqualTo(firstReport);
        StageObservation firstObservation = stageObservation(first.recorder(), STAGE_ID);
        StageObservation secondObservation = stageObservation(second.recorder(), STAGE_ID);
        assertThat(secondObservation.inputArtifact()).isEqualTo(firstObservation.inputArtifact());
        assertThat(secondObservation.outputArtifact()).isEqualTo(firstObservation.outputArtifact());
        assertThat(second.artifacts().read(secondObservation.outputArtifact()))
                .isEqualTo(first.artifacts().read(firstObservation.outputArtifact()));

        ExperimentRunManifest firstManifest = manifest(first.recorder(), List.of("processing-run-original"));
        ExperimentRunManifest secondManifest = manifest(second.recorder(), List.of("processing-run-original"));
        assertThat(secondManifest.observed().mentionExtraction().artifact())
                .isEqualTo(firstManifest.observed().mentionExtraction().artifact());
        assertThat(secondManifest.observed().processingRunIds())
                .containsExactly("processing-run-original");

        when(cache.listExtractionResults(TENANT, CONTENT_REF)).thenReturn(List.of());
        assertThatThrownBy(() -> second.stage().apply(request(),
                new StageContext(TENANT, "job-retry-failed", null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("No persisted mention extraction results");
        ExperimentRunManifest failedManifest = manifest(second.recorder(), List.of("processing-run-original"));
        assertThat(failedManifest.observed().overallOutcome()).isEqualTo(ExperimentOutcome.FAILED);
        assertThat(failedManifest.observed().mentionExtraction()).isNull();
        assertThat(failedManifest.observed().canonicalResolution()).isNull();
        assertThat(failedManifest.observed().stages())
                .filteredOn(stage -> STAGE_ID.equals(stage.stageId()))
                .extracting(StageObservation::outcome)
                .containsExactly(ExperimentOutcome.SUCCEEDED, ExperimentOutcome.FAILED);
    }

    private void assertFailure(Loaded loaded, IngestionCacheClient cache, int expectedChunkCount,
                               String messageFragment) throws Exception {
        Path store = Files.createTempDirectory(tempDir, "failure-");
        Fixture fixture = fixture(loaded, "mention-extraction-failure", store, cache,
                loaded.loaded().pinsForVariant(VARIANT).get(STAGE_ID));
        assertThatThrownBy(() -> fixture.stage().apply(request(expectedChunkCount),
                new StageContext(TENANT, "job-failure", null)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(messageFragment);
        ExperimentRunManifest manifest = manifest(fixture.recorder(), List.of());
        assertThat(manifest.observed().overallOutcome()).isEqualTo(ExperimentOutcome.FAILED);
        assertThat(manifest.observed().mentionExtraction()).isNull();
        assertThat(manifest.observed().canonicalResolution()).isNull();
        StageObservation failed = manifest.observed().stages().stream()
                .filter(stage -> STAGE_ID.equals(stage.stageId())).findFirst().orElseThrow();
        assertThat(failed.outcome()).isEqualTo(ExperimentOutcome.FAILED);
        assertThat(failed.diagnostic()).contains(messageFragment);
        assertThat(failed.inputArtifact()).isNotNull();
        assertThat(failed.outputArtifact()).isNull();
    }

    private static ExtractionResultRow row(int chunkOrdinal, String entitiesJson) {
        return new ExtractionResultRow(TENANT, CONTENT_REF, chunkOrdinal, VERSION_ID,
                entitiesJson, "[]", BASE_TIME, "unknown", null, null, null, null, GENERATION);
    }

    private static MentionExtractionRequest request() {
        return request(1);
    }

    private static MentionExtractionRequest request(int expectedChunkCount) {
        return new MentionExtractionRequest(TENANT, CONTENT_REF, VERSION_ID, GENERATION,
                expectedChunkCount);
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

    private Fixture fixture(
            Loaded loaded,
            String runId,
            Path contentStoreRoot,
            IngestionCacheClient cache,
            ExperimentDefinition.ComponentPin pin
    ) {
        FileSystemContentStore contentStore = new FileSystemContentStore(contentStoreRoot);
        StageArtifactRecorder artifacts = new StageArtifactRecorder(contentStore, TENANT, "experiment:test");
        ExperimentRunRecorder recorder = new ExperimentRunRecorder(
                loaded.loaded(), VARIANT, runId, "test:authorization:mention-extraction", CLOCK);
        MentionExtractionStage stage = new MentionExtractionStage(
                STAGE_ID, pin, cache, artifacts, recorder, CLOCK);
        return new Fixture(stage, artifacts, recorder);
    }

    private static OntologyRelease validBinding(Loaded loaded) {
        ExperimentDefinition.Ontology ontology = loaded.definition().ontology();
        return new OntologyRelease(
                ontology.releaseId(), ontology.releaseDigest(),
                "project-release-synthetic", "sha256:" + "e".repeat(64),
                ontology.ontologyId(), "WORKSPACE_DEFAULT",
                "binding-1", 1L, "WORKSPACE_DEFAULT", TENANT,
                "ontology-binding-resolution-v1");
    }

    private static CanonicalCatalogPin catalogPin(Loaded loaded, CanonicalCatalog catalog) {
        ExperimentDefinition.Ontology ontology = loaded.definition().ontology();
        return new CanonicalCatalogPin(
                ontology.ontologyId(), ontology.releaseId(), ontology.releaseDigest(),
                catalog.version(), catalog.digest());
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
            MentionExtractionStage stage,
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
