package org.synanton.synflux.lifecycle;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.synanton.contentcache.FileSystemContentStore;
import org.synanton.extraction.client.ExtractionPlaneClient;
import org.synanton.extraction.engine.regex.RegexExtractorAdapter;
import org.synanton.extraction.v1.DocumentPayload;
import org.synanton.extraction.v1.ExtractionResult;
import org.synanton.extraction.v1.ExtractionStatus;
import org.synanton.extraction.v1.PriorityClass;
import org.synanton.extraction.v1.StructuredPayload;
import org.synanton.ingestioncache.client.IngestionCacheClient;
import org.synanton.ingestioncache.domain.ChunkRow;
import org.synanton.ingestioncache.domain.IngestionRunRow;
import org.synanton.ingestioncache.domain.KnowledgeProcessingRunRow;
import org.synanton.ingestioncache.domain.OperationRow;
import org.synanton.ingestioncache.domain.ExtractionResultRow;
import org.synanton.ingestioncache.domain.SourceOutboxRow;
import org.synanton.ingestioncache.domain.SourceRow;
import org.synanton.ingestioncache.quarantine.QuarantineStore;
import org.synanton.ingestioncache.domain.SourceVersionRow;
import org.synanton.ingestioncache.domain.WorkflowStateRow;
import org.synanton.synflux.SynfluxCassandraTestSupport;
import org.synanton.synflux.config.ExtractionConsumerProperties;
import org.synanton.synflux.config.SynfluxProperties;
import org.synanton.synflux.document.CanonicalEvaluationFixtures;
import org.synanton.synflux.domain.AcquiredDocument;
import org.synanton.synflux.domain.ChunkedDocument;
import org.synanton.synflux.domain.ChunkerConfig;
import org.synanton.synflux.domain.ParsedDocument;
import org.synanton.synflux.experiment.ArtifactReference;
import org.synanton.synflux.experiment.ChunkArtifactCodec;
import org.synanton.synflux.experiment.CanonicalCatalogPin;
import org.synanton.synflux.experiment.CanonicalResolutionInput;
import org.synanton.synflux.experiment.CanonicalResolutionOutcome;
import org.synanton.synflux.experiment.CanonicalResolutionReport;
import org.synanton.synflux.experiment.CanonicalResolutionStage;
import org.synanton.synflux.experiment.MentionExtractionObservation;
import org.synanton.synflux.experiment.MentionExtractionReport;
import org.synanton.synflux.experiment.MentionExtractionRequest;
import org.synanton.synflux.experiment.MentionExtractionStage;
import org.synanton.synflux.experiment.TypedMentionCandidate;
import org.synanton.synflux.experiment.EvaluationReport;
import org.synanton.synflux.experiment.ExperimentDefinition;
import org.synanton.synflux.experiment.ExperimentDefinitionLoader;
import org.synanton.synflux.experiment.ExperimentEvidenceWriter;
import org.synanton.synflux.experiment.ExperimentJson;
import org.synanton.synflux.experiment.ExperimentOutcome;
import org.synanton.synflux.experiment.ExperimentRunManifest;
import org.synanton.synflux.experiment.ExperimentRunRecorder;
import org.synanton.synflux.experiment.ObservedPipelineStage;
import org.synanton.synflux.experiment.OntologyBindingStage;
import org.synanton.synflux.extraction.ExtractionConsumer;
import org.synanton.synflux.extraction.graph.GraphWriter;
import org.synanton.synflux.extraction.ontology.OntologyRelease;
import org.synanton.synflux.extraction.ontology.OntologyReleaseResolver;
import org.synanton.synflux.resolution.CanonicalCatalog;
import org.synanton.synflux.resolution.CanonicalConcept;
import org.synanton.synflux.experiment.StageArtifactRecorder;
import org.synanton.synflux.experiment.StageObservation;
import org.synanton.synflux.experiment.SyntheticIngestionEvaluator;
import org.synanton.synflux.chunking.ChunkTextPolicy;
import org.synanton.synflux.pipeline.PipelineStage;
import org.synanton.synflux.pipeline.StageContext;
import org.synanton.synflux.pipeline.stage.AcquireStage;
import org.synanton.synflux.pipeline.stage.ExtractionStage;
import org.synanton.synflux.pipeline.stage.NoOpAnnotationStage;
import org.synanton.synflux.pipeline.stage.NoOpEmbeddingStage;
import org.synanton.synflux.pipeline.stage.NoOpEnrichmentStage;
import org.synanton.synflux.pipeline.stage.PersistStage;
import org.synanton.synflux.pipeline.stage.SemanticChunkStage;
import org.synanton.synflux.pipeline.stage.SentenceChunkStage;
import org.synanton.synflux.events.IngestionEventConfig;
import org.synanton.synflux.lifecycle.FixtureIngestionService;
import org.synanton.synflux.lifecycle.FixtureSourceWorkflow;
import org.synanton.synflux.lifecycle.VerifiedIngestionContext;
import org.synanton.synvault.adapter.FilesystemAdapter;
import org.synanton.synvault.domain.ContentRef;
import org.synanton.synvault.port.ContentPullPort;
import org.synanton.synvault.port.ObjectStorePort;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ResourceLock("shared-test-databases")
class ExperimentFactoryVerticalSliceTest {

    private static final Instant BASE_TIME = Instant.parse("2026-12-20T12:00:00Z");
    private static final Clock CLOCK = Clock.fixed(BASE_TIME, ZoneOffset.UTC);
    private static final String TENANT = "synthetic-ingestion";
    private static final String SOURCE_ID = "synthetic-distributed-systems-primer-v1";
    private static final String RESOURCE_ID = "synthetic/distributed-systems-primer.md";

    @BeforeEach
    void resetSharedStore() {
        SynfluxCassandraTestSupport.reset();
    }

    @Test
    void referenceVariantExecutesObservesEvaluatesPersistsAndRecordsManifest(@TempDir Path tempDir)
            throws Exception {
        ExperimentDefinitionLoader.LoadedExperiment loaded = loadDefinition();
        Path fixtureRoot = prepareFixture(tempDir, loaded.sourceBytes());
        FileSystemContentStore contentStore = new FileSystemContentStore(tempDir.resolve("content-cache"));
        StageArtifactRecorder artifacts = new StageArtifactRecorder(contentStore, TENANT, "experiment:test");
        ExperimentRunRecorder recorder = new ExperimentRunRecorder(
                loaded, "reference-semantic-benchmark", "factory-slice-reference-1",
                "test:authorization:factory-slice", CLOCK);
        OntologyRelease binding = runBindingStage(loaded, "reference-semantic-benchmark", artifacts,
                recorder, pinnedResolver(loaded));
        IngestionCacheClient cache = new IngestionCacheClient(SynfluxCassandraTestSupport.session());
        FixtureIngestionService lifecycle = new FixtureIngestionService(
                cache, CLOCK, new IngestionEventConfig().ingestionEventTypes());
        OperationService operations = new OperationService(cache, CLOCK);
        ContentPullPort pullPort = new ContentPullPort(List.of(new FilesystemAdapter()));
        Map<String, ExperimentDefinition.ComponentPin> pins =
                loaded.pinsForVariant("reference-semantic-benchmark");

        AtomicInteger acquireCount = new AtomicInteger();
        RecordingAcquireStage acquire = new RecordingAcquireStage(
                pullPort, contentStore, "acquire", pins.get("acquire"), artifacts, recorder, CLOCK, acquireCount);
        RecordingExtractionStage extraction = new RecordingExtractionStage(
                extractionClient(), mock(ObjectStorePort.class), "hot", "extract", pins.get("extract"),
                artifacts, recorder, CLOCK);
        PipelineStage<ParsedDocument, ChunkedDocument> chunk = observedChunk(
                "chunk", pins.get("chunk"), new SemanticChunkStage(
                        ChunkerConfig.benchmarkV1(), ChunkTextPolicy.BENCHMARK_V1),
                artifacts, recorder);
        RecordingPersistStage persist = new RecordingPersistStage(
                cache, "persist", pins.get("persist"), artifacts, recorder, CLOCK);
        FixtureSourceWorkflow workflow = workflow(
                fixtureRoot, cache, lifecycle, operations, pullPort, acquire, extraction, chunk, persist,
                "semantic-benchmark");

        FixtureSourceWorkflow.Submission submission = workflow.ingest(
                principal(), SOURCE_ID, RESOURCE_ID, "request-reference", "idem-reference");
        IngestionRunRow run = cache.readIngestionRun(TENANT, submission.run().runId()).orElseThrow();
        OperationRow operation = cache.readOperation(TENANT, submission.operation().operationId()).orElseThrow();
        WorkflowStateRow state = cache.listWorkflowStates(TENANT).getFirst();
        SourceVersionRow sourceVersion = cache.listSourceVersions(
                TENANT, "filesystem", SOURCE_ID, RESOURCE_ID).getFirst();
        List<ChunkRow> chunks = cache.readChunks(TENANT, sourceVersion.contentRefId());
        KnowledgeProcessingRunRow processingRun = cache.readKnowledgeProcessingRun(
                TENANT, chunks.getFirst().processingRunId()).orElseThrow();

        assertThat(run.status()).isEqualTo("COMPLETED");
        assertThat(operation.status()).isEqualTo("SUCCEEDED");
        assertThat(state.state()).isEqualTo("COMPLETED");
        assertThat(sourceVersion.contentCacheReference()).isNotBlank();
        assertThat(acquireCount).hasValue(1);
        assertThat(processingRun.status()).isEqualTo("COMPLETED");
        assertThat(processingRun.producer()).isEqualTo("synflux-knowledge");
        assertThat(processingRun.inputSourceVersionIds()).containsExactly(sourceVersion.versionId());
        assertThat(processingRun.configurationJson()).contains("semantic-benchmark");

        StageObservation chunkObservation = observation(recorder, "chunk");
        assertThat(chunkObservation.outcome()).isEqualTo(ExperimentOutcome.SUCCEEDED);
        byte[] chunkBytes = artifacts.read(chunkObservation.outputArtifact());
        EvaluationReport evaluation = new SyntheticIngestionEvaluator(loaded.definition())
                .evaluate(loaded.goldBytes(), chunkBytes);
        MentionAndCanonicalResult mentionAndCanonical = runMentionAndCanonicalResolution(
                loaded, "reference-semantic-benchmark", cache, sourceVersion, binding,
                artifacts, recorder);
        CanonicalResolutionReport canonicalReport = mentionAndCanonical.canonicalReport();
        MentionExtractionReport mentionReport = mentionAndCanonical.mentionReport();
        ExperimentRunManifest manifest = recorder.build(
                CLOCK.instant().toString(), operation.operationId().toString(), state.workflowId().toString(),
                run.runId().toString(), evaluation,
                List.of(processingRun.processingRunId().toString()), List.of());

        assertThat(manifest.schemaVersion()).isEqualTo(ExperimentRunManifest.SCHEMA_VERSION);
        assertThat(manifest.requested().experimentId()).isEqualTo("synthetic-ingestion-v1");
        assertThat(manifest.requested().definitionSha256()).isEqualTo(loaded.definitionSha256());
        assertThat(manifest.requested().variantId()).isEqualTo("reference-semantic-benchmark");
        assertThat(manifest.requested().components()).hasSize(7);
        assertThat(manifest.observed().overallOutcome()).isEqualTo(ExperimentOutcome.PARTIAL);
        assertThat(manifest.observed().processingRunIds())
                .containsExactly(processingRun.processingRunId().toString());
        assertThat(manifest.observed().operationId()).isEqualTo(operation.operationId().toString());
        assertThat(manifest.observed().workflowId()).isEqualTo(state.workflowId().toString());
        assertThat(manifest.observed().ingestionRunId()).isEqualTo(run.runId().toString());
        assertThat(manifest.observed().stages())
                .filteredOn(stage -> stage.outcome() == ExperimentOutcome.SUCCEEDED)
                .extracting(StageObservation::stageId)
                .containsExactly("binding-resolve", "acquire", "extract", "chunk", "persist",
                        "mention-extraction");
        assertThat(manifest.observed().stages())
                .filteredOn(stage -> "canonical-resolution".equals(stage.stageId()))
                .singleElement()
                .satisfies(stage -> {
                    assertThat(stage.outcome()).isEqualTo(ExperimentOutcome.PARTIAL);
                    assertThat(stage.diagnostic()).contains("UPSTREAM_EXTRACTION_CONSUMER");
                });
        assertThat(manifest.observed().ontologyBinding()).isNotNull();
        assertThat(manifest.observed().ontologyBinding().bindingSource())
                .isEqualTo("WORKSPACE_DEFAULT");
        assertThat(manifest.observed().ontologyBinding().bindingId()).isEqualTo("binding-synthetic");
        assertThat(manifest.observed().ontologyBinding().bindingRevision()).isEqualTo(1L);
        assertThat(manifest.observed().ontologyBinding().ontologyReleaseId())
                .isEqualTo(loaded.definition().ontology().releaseId());
        assertThat(manifest.observed().ontologyBinding().ontologyReleaseDigest())
                .isEqualTo(loaded.definition().ontology().releaseDigest());
        assertThat(manifest.observed().ontologyBinding().artifact()).isNotNull();
        assertThat(new String(artifacts.read(
                manifest.observed().ontologyBinding().artifact()), java.nio.charset.StandardCharsets.UTF_8))
                .contains("binding-synthetic");
        assertThat(manifest.observed().mentionExtraction()).isNotNull();
        MentionExtractionObservation mentionObservation = manifest.observed().mentionExtraction();
        assertThat(mentionObservation.tenantId()).isEqualTo(TENANT);
        assertThat(mentionObservation.contentRefId()).isEqualTo(sourceVersion.contentRefId().toString());
        assertThat(mentionObservation.sourceVersionId()).isEqualTo(sourceVersion.versionId().toString());
        assertThat(mentionObservation.extractionGeneration()).isNotBlank();
        assertThat(mentionObservation.chunkCount()).isGreaterThan(0);
        assertThat(mentionObservation.candidateCount()).isGreaterThan(0);
        assertThat(mentionObservation.artifact()).isNotNull();
        assertThat(artifacts.read(mentionObservation.artifact()))
                .isEqualTo(ExperimentJson.bytes(mentionReport));
        assertThat(manifest.observed().canonicalResolution()).isNotNull();
        assertThat(manifest.observed().canonicalResolution().bindingId()).isEqualTo("binding-synthetic");
        assertThat(manifest.observed().canonicalResolution().bindingRevision()).isEqualTo(1L);
        assertThat(manifest.observed().canonicalResolution().upstreamMentionExtractionStatus())
                .isEqualTo("CONSUMED");
        assertThat(manifest.observed().canonicalResolution().outcomeCounts())
                .containsKeys("RESOLVED", "UNRESOLVED", "AMBIGUOUS", "REJECTED");
        assertThat(manifest.observed().canonicalResolution().outcomes())
                .anySatisfy(outcome -> {
                    assertThat(outcome.surfaceForm()).isEqualTo("distributed system");
                    assertThat(outcome.outcome()).isEqualTo(CanonicalResolutionOutcome.RESOLVED);
                })
                .anySatisfy(outcome -> {
                    assertThat(outcome.surfaceForm()).isEqualTo("Raft");
                    assertThat(outcome.outcome()).isEqualTo(CanonicalResolutionOutcome.RESOLVED);
                })
                .anySatisfy(outcome -> {
                    assertThat(outcome.surfaceForm()).isEqualTo("message");
                    assertThat(outcome.outcome()).isEqualTo(CanonicalResolutionOutcome.REJECTED);
                })
                .anySatisfy(outcome -> {
                    assertThat(outcome.surfaceForm()).isEqualTo("Consensus");
                    assertThat(outcome.outcome()).isEqualTo(CanonicalResolutionOutcome.AMBIGUOUS);
                })
                .anySatisfy(outcome -> {
                    assertThat(outcome.outcome()).isEqualTo(CanonicalResolutionOutcome.UNRESOLVED);
                    assertThat(outcome.surfaceForm()).isNotBlank();
                })
                .allSatisfy(outcome -> {
                    assertThat(outcome.sourceContentRefId())
                            .isEqualTo(sourceVersion.contentRefId().toString());
                    assertThat(outcome.sourceVersionId())
                            .isEqualTo(sourceVersion.versionId().toString());
                    assertThat(outcome.extractionGeneration())
                            .isEqualTo(mentionObservation.extractionGeneration());
                    assertThat(outcome.chunkOrdinal()).isNotNull().isGreaterThanOrEqualTo(0);
                    assertThat(outcome.charStart()).isNotNull().isGreaterThanOrEqualTo(0);
                    assertThat(outcome.charEnd()).isNotNull().isGreaterThan(outcome.charStart());
                    assertThat(outcome.context()).isNotBlank();
                });
        StageObservation canonicalObservation = manifest.observed().stages().stream()
                .filter(stage -> "canonical-resolution".equals(stage.stageId()))
                .findFirst().orElseThrow();
        assertThat(manifest.observed().canonicalResolution().artifact())
                .isEqualTo(canonicalObservation.outputArtifact());
        assertThat(artifacts.read(manifest.observed().canonicalResolution().artifact()))
                .isEqualTo(ExperimentJson.bytes(canonicalReport));
        assertThat(manifest.observed().stages())
                .filteredOn(stage -> stage.outcome() == ExperimentOutcome.SKIPPED)
                .allSatisfy(stage -> assertThat(stage.diagnostic()).startsWith("NOT_RUN:"));
        assertThat(evaluation.metrics().get("gold_chunk_count")).isEqualTo(14);
        assertThat(evaluation.metrics().get("matched_section_path_count")).isEqualTo(14);
        assertThat(evaluation.stages().get("structural-chunking").status()).isEqualTo("PASS");

        for (StageObservation observation : manifest.observed().stages()) {
            if (observation.outputArtifact() != null) {
                byte[] bytes = artifacts.read(observation.outputArtifact());
                assertThat("sha256:" + ExperimentJson.sha256(bytes))
                        .isEqualTo(observation.outputArtifact().sha256());
            }
        }
        Path evidence = tempDir.resolve("evidence-reference");
        ExperimentEvidenceWriter.write(evidence, manifest);
        assertThat(evidence.resolve("run-manifest.json")).exists();
        assertThat(evidence.resolve("evaluation-report.json")).exists();
        assertThatThrownBy(() -> ExperimentEvidenceWriter.write(evidence, manifest))
                .isInstanceOf(java.nio.file.FileAlreadyExistsException.class);
    }

    @Test
    void substituteChunkImplementationKeepsExperimentContractAndDownstreamContract(@TempDir Path tempDir)
            throws Exception {
        ExperimentDefinitionLoader.LoadedExperiment loaded = loadDefinition();
        ExperimentRunManifest reference = runVariant(
                tempDir.resolve("reference"), loaded, "reference-semantic-benchmark");
        ExperimentRunManifest substitute = runVariant(
                tempDir.resolve("substitute"), loaded, "substitute-sentence-chunk");

        assertThat(reference.requested().definitionSha256())
                .isEqualTo(substitute.requested().definitionSha256());
        assertThat(reference.requested().components())
                .filteredOn(pin -> !"chunk".equals(pin.stageId()))
                .containsExactlyElementsOf(substitute.requested().components().stream()
                        .filter(pin -> !"chunk".equals(pin.stageId())).toList());
        ExperimentDefinition.ComponentPin referenceChunk = pin(reference, "chunk");
        ExperimentDefinition.ComponentPin substituteChunk = pin(substitute, "chunk");
        assertThat(referenceChunk.contractVersion()).isEqualTo(substituteChunk.contractVersion());
        assertThat(referenceChunk.componentId()).isNotEqualTo(substituteChunk.componentId());
        assertThat(referenceChunk.implementation()).endsWith("SemanticChunkStage");
        assertThat(substituteChunk.implementation()).endsWith("SentenceChunkStage");

        StageObservation referenceObservation = observation(reference, "chunk");
        StageObservation substituteObservation = observation(substitute, "chunk");
        assertThat(referenceObservation.contractVersion()).isEqualTo(substituteObservation.contractVersion());
        assertThat(referenceObservation.outcome()).isEqualTo(ExperimentOutcome.SUCCEEDED);
        assertThat(substituteObservation.outcome()).isEqualTo(ExperimentOutcome.SUCCEEDED);
        assertThat(referenceObservation.outputArtifact().sha256())
                .isNotEqualTo(substituteObservation.outputArtifact().sha256());
        assertThat(reference.observed().evaluation().metrics().keySet())
                .containsAll(substitute.observed().evaluation().metrics().keySet());
        assertThat(reference.observed().mentionExtraction()).isNotNull();
        assertThat(substitute.observed().mentionExtraction()).isNotNull();
        assertThat(reference.observed().canonicalResolution()).isNotNull();
        assertThat(substitute.observed().canonicalResolution()).isNotNull();
        assertThat(substitute.observed().processingRunIds()).hasSize(1);
        assertThat(substitute.observed().stages())
                .filteredOn(stage -> "persist".equals(stage.stageId()))
                .singleElement()
                .satisfies(stage -> assertThat(stage.processingRunId()).isNotBlank());
    }

    @Test
    void interruptedRunRecoversWithoutReacquiringAndPreservesManifestLinks(@TempDir Path tempDir)
            throws Exception {
        ExperimentDefinitionLoader.LoadedExperiment loaded = loadDefinition();
        Path fixtureRoot = prepareFixture(tempDir, loaded.sourceBytes());
        FileSystemContentStore contentStore = new FileSystemContentStore(tempDir.resolve("content-cache"));
        StageArtifactRecorder artifacts = new StageArtifactRecorder(contentStore, TENANT, "experiment:test");
        ExperimentRunRecorder recorder = new ExperimentRunRecorder(
                loaded, "reference-semantic-benchmark", "factory-slice-recovery-1",
                "test:authorization:factory-recovery", CLOCK);
        OntologyRelease binding = runBindingStage(loaded, "reference-semantic-benchmark", artifacts,
                recorder, pinnedResolver(loaded));
        IngestionCacheClient cache = new IngestionCacheClient(SynfluxCassandraTestSupport.session());
        FixtureIngestionService lifecycle = new FixtureIngestionService(
                cache, CLOCK, new IngestionEventConfig().ingestionEventTypes());
        OperationService operations = new OperationService(cache, CLOCK);
        ContentPullPort pullPort = new ContentPullPort(List.of(new FilesystemAdapter()));
        Map<String, ExperimentDefinition.ComponentPin> pins =
                loaded.pinsForVariant("reference-semantic-benchmark");
        AtomicInteger acquireCount = new AtomicInteger();

        FixtureSourceWorkflow beforeCrash = workflow(
                fixtureRoot, cache, lifecycle, operations, pullPort,
                new RecordingAcquireStage(pullPort, contentStore, "acquire", pins.get("acquire"),
                        artifacts, recorder, CLOCK, acquireCount),
                new RecordingExtractionStage(extractionClient(), mock(ObjectStorePort.class), "hot",
                        "extract", pins.get("extract"), artifacts, recorder, CLOCK),
                observedChunk("chunk", pins.get("chunk"), new SemanticChunkStage(
                        ChunkerConfig.benchmarkV1(), ChunkTextPolicy.BENCHMARK_V1), artifacts, recorder),
                new RecordingPersistStage(cache, "persist", pins.get("persist"), artifacts, recorder, CLOCK),
                "semantic-benchmark");
        beforeCrash.setWorkflowStepObserver(stepId -> {
            if ("ACQUIRE".equals(stepId)) {
                throw new AssertionError("simulated crash after durable acquire checkpoint");
            }
        });
        assertThatThrownBy(() -> beforeCrash.submit(
                principal(), SOURCE_ID, RESOURCE_ID, "request-recover", "idem-recover"))
                .isInstanceOf(AssertionError.class);
        WorkflowStateRow interrupted = cache.listWorkflowStates(TENANT).getFirst();
        assertThat(interrupted.state()).isEqualTo("RUNNING");
        assertThat(cache.readWorkflowStep(TENANT, interrupted.workflowId(), "ACQUIRE").orElseThrow()
                .status()).isEqualTo("COMPLETED");
        assertThat(cache.listSourceVersions(TENANT, "filesystem", SOURCE_ID, RESOURCE_ID)).isEmpty();
        assertThat(acquireCount).hasValue(1);

        FixtureSourceWorkflow afterRestart = workflow(
                fixtureRoot, cache, lifecycle, operations, pullPort,
                new RecordingAcquireStage(pullPort, contentStore, "acquire", pins.get("acquire"),
                        artifacts, recorder, CLOCK, acquireCount),
                new RecordingExtractionStage(extractionClient(), mock(ObjectStorePort.class), "hot",
                        "extract", pins.get("extract"), artifacts, recorder, CLOCK),
                observedChunk("chunk", pins.get("chunk"), new SemanticChunkStage(
                        ChunkerConfig.benchmarkV1(), ChunkTextPolicy.BENCHMARK_V1), artifacts, recorder),
                new RecordingPersistStage(cache, "persist", pins.get("persist"), artifacts, recorder, CLOCK),
                "semantic-benchmark");
        afterRestart.recoverPending();

        SourceVersionRow sourceVersion = cache.listSourceVersions(
                TENANT, "filesystem", SOURCE_ID, RESOURCE_ID).getFirst();
        IngestionRunRow run = cache.readIngestionRun(TENANT, interrupted.runId()).orElseThrow();
        OperationRow operation = cache.readOperation(TENANT, interrupted.operationId()).orElseThrow();
        WorkflowStateRow recovered = cache.readWorkflowState(TENANT, interrupted.workflowId()).orElseThrow();
        List<ChunkRow> chunks = cache.readChunks(TENANT, sourceVersion.contentRefId());
        KnowledgeProcessingRunRow processingRun = cache.readKnowledgeProcessingRun(
                TENANT, chunks.getFirst().processingRunId()).orElseThrow();
        assertThat(run.status()).isEqualTo("COMPLETED");
        assertThat(operation.status()).isEqualTo("SUCCEEDED");
        assertThat(recovered.state()).isEqualTo("COMPLETED");
        assertThat(acquireCount).hasValue(1);
        assertThat(processingRun.status()).isEqualTo("COMPLETED");
        assertThat(recorderObservationCount(recorder, "binding-resolve")).isEqualTo(1);
        assertThat(recorderObservationCount(recorder, "acquire")).isEqualTo(1);
        assertThat(recorderObservationCount(recorder, "extract")).isEqualTo(1);
        assertThat(recorderObservationCount(recorder, "chunk")).isEqualTo(1);
        assertThat(recorderObservationCount(recorder, "persist")).isEqualTo(1);

        StageObservation chunkObservation = observation(recorder, "chunk");
        byte[] chunkBytes = artifacts.read(chunkObservation.outputArtifact());
        EvaluationReport evaluation = new SyntheticIngestionEvaluator(loaded.definition())
                .evaluate(loaded.goldBytes(), chunkBytes);
        runMentionAndCanonicalResolution(loaded, "reference-semantic-benchmark", cache,
                sourceVersion, binding, artifacts, recorder);
        ExperimentRunManifest manifest = recorder.build(
                CLOCK.instant().toString(), operation.operationId().toString(), recovered.workflowId().toString(),
                run.runId().toString(), evaluation,
                List.of(processingRun.processingRunId().toString()),
                List.of("interrupted after durable ACQUIRE checkpoint; recovered via WorkflowRecoveryScheduler path"));
        assertThat(manifest.observed().workflowId()).isEqualTo(interrupted.workflowId().toString());
        assertThat(manifest.observed().operationId()).isEqualTo(interrupted.operationId().toString());
        assertThat(manifest.observed().deviations()).hasSize(1);
        assertThat(manifest.observed().stages()).filteredOn(stage -> "acquire".equals(stage.stageId()))
                .hasSize(1);
        assertThat(manifest.observed().evaluation().stages().get("structural-chunking").status())
                .isEqualTo("PASS");
        assertThat(manifest.observed().processingRunIds())
                .containsExactly(processingRun.processingRunId().toString());
        assertThat(manifest.observed().mentionExtraction()).isNotNull();
        assertThat(manifest.observed().canonicalResolution()).isNotNull();
        assertThat(manifest.observed().canonicalResolution().bindingId()).isEqualTo("binding-synthetic");
        assertThat(manifest.observed().stages())
                .filteredOn(stage -> "mention-extraction".equals(stage.stageId())
                        || "canonical-resolution".equals(stage.stageId()))
                .hasSize(2);
    }

    @Test
    void outcomeTaxonomyPreservesFailedStageEvidenceAndDeferredSkips(@TempDir Path tempDir) throws Exception {
        ExperimentDefinitionLoader.LoadedExperiment loaded = loadDefinition();
        FileSystemContentStore contentStore = new FileSystemContentStore(tempDir.resolve("content-cache"));
        StageArtifactRecorder artifacts = new StageArtifactRecorder(contentStore, TENANT, "experiment:test");
        ExperimentRunRecorder recorder = new ExperimentRunRecorder(
                loaded, "reference-semantic-benchmark", "factory-slice-outcome-1",
                "test:authorization:factory-slice", CLOCK);
        ObservedPipelineStage<String, String> observed = new ObservedPipelineStage<>(
                "failing-stage", "test-failure-component", "1", "StringStage/v1",
                new PipelineStage<>() {
                    @Override
                    public String name() {
                        return "failing-stage";
                    }

                    @Override
                    public String apply(String input, StageContext context) {
                        throw new IllegalStateException("synthetic stage failure");
                    }
                },
                artifacts, recorder, CLOCK,
                "text/plain", ExperimentJson::utf8,
                "text/plain", ExperimentJson::utf8,
                ignored -> ExperimentOutcome.SUCCEEDED);
        StageContext context = new StageContext(TENANT, "job-outcome", testProperties("semantic-benchmark"));
        assertThatThrownBy(() -> observed.apply("input", context))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("synthetic stage failure");
        ExperimentRunManifest manifest = recorder.build(
                CLOCK.instant().toString(), "", "", "", new EvaluationReport(
                        "probe", "probe", "probe", "PASS", Map.of(), Map.of(), ""),
                List.of(), List.of());
        assertThat(ExperimentOutcome.values())
                .extracting(Enum::name)
                .containsExactly("SUCCEEDED", "PARTIAL", "ABSTAINED", "REJECTED", "SKIPPED", "FAILED", "CANCELLED");
        StageObservation failed = manifest.observed().stages().stream()
                .filter(stage -> "failing-stage".equals(stage.stageId()))
                .findFirst()
                .orElseThrow();
        assertThat(failed.outcome()).isEqualTo(ExperimentOutcome.FAILED);
        assertThat(failed.inputArtifact()).isNotNull();
        assertThat(failed.outputArtifact()).isNull();
        assertThat(failed.diagnostic()).contains("synthetic stage failure");
        assertThat(artifacts.read(failed.inputArtifact())).isEqualTo(ExperimentJson.utf8("input"));
        assertThat(manifest.observed().overallOutcome()).isEqualTo(ExperimentOutcome.FAILED);
        assertThat(manifest.observed().stages())
                .filteredOn(stage -> stage.outcome() == ExperimentOutcome.SKIPPED)
                .isNotEmpty();
    }

    @Test
    void definitionPinsFailClosedOnTamperedHash(@TempDir Path tempDir) throws Exception {
        ExperimentDefinitionLoader.LoadedExperiment loaded = loadDefinition();
        String original = Files.readString(
                repoRoot().resolve("evaluation/experiment-factory/synthetic-ingestion-v1/experiment-v1.json"));
        String tampered = original.replace(loaded.definition().fixture().sourceSha256(), "0".repeat(64));
        Path tamperedPath = tempDir.resolve("tampered-experiment.json");
        Files.writeString(tamperedPath, tampered);
        assertThatThrownBy(() -> ExperimentDefinitionLoader.load(repoRoot(), tamperedPath))
                .isInstanceOf(ExperimentDefinitionLoader.ExperimentDefinitionException.class)
                .hasMessageContaining("source_sha256");
    }

    private ExperimentRunManifest runVariant(Path workDir, ExperimentDefinitionLoader.LoadedExperiment loaded,
                                             String variantId) throws Exception {
        SynfluxCassandraTestSupport.reset();
        Files.createDirectories(workDir);
        Path fixtureRoot = prepareFixture(workDir, loaded.sourceBytes());
        FileSystemContentStore contentStore = new FileSystemContentStore(workDir.resolve("content-cache"));
        StageArtifactRecorder artifacts = new StageArtifactRecorder(contentStore, TENANT, "experiment:test");
        ExperimentRunRecorder recorder = new ExperimentRunRecorder(
                loaded, variantId, "factory-slice-" + variantId, "test:authorization:factory-slice", CLOCK);
        OntologyRelease binding = runBindingStage(loaded, variantId, artifacts, recorder,
                pinnedResolver(loaded));
        IngestionCacheClient cache = new IngestionCacheClient(SynfluxCassandraTestSupport.session());
        FixtureIngestionService lifecycle = new FixtureIngestionService(
                cache, CLOCK, new IngestionEventConfig().ingestionEventTypes());
        OperationService operations = new OperationService(cache, CLOCK);
        ContentPullPort pullPort = new ContentPullPort(List.of(new FilesystemAdapter()));
        Map<String, ExperimentDefinition.ComponentPin> pins = loaded.pinsForVariant(variantId);
        PipelineStage<ParsedDocument, ChunkedDocument> rawChunk = variantId.equals("substitute-sentence-chunk")
                ? new SentenceChunkStage(400, 1)
                : new SemanticChunkStage(ChunkerConfig.benchmarkV1(), ChunkTextPolicy.BENCHMARK_V1);
        FixtureSourceWorkflow workflow = workflow(
                fixtureRoot, cache, lifecycle, operations, pullPort,
                new RecordingAcquireStage(pullPort, contentStore, "acquire", pins.get("acquire"),
                        artifacts, recorder, CLOCK, new AtomicInteger()),
                new RecordingExtractionStage(extractionClient(), mock(ObjectStorePort.class), "hot",
                        "extract", pins.get("extract"), artifacts, recorder, CLOCK),
                observedChunk("chunk", pins.get("chunk"), rawChunk, artifacts, recorder),
                new RecordingPersistStage(cache, "persist", pins.get("persist"), artifacts, recorder, CLOCK),
                variantId.equals("substitute-sentence-chunk") ? "sentence" : "semantic-benchmark");
        FixtureSourceWorkflow.Submission submission = workflow.ingest(
                principal(), SOURCE_ID, RESOURCE_ID, "request-" + variantId, "idem-" + variantId);
        IngestionRunRow run = cache.readIngestionRun(TENANT, submission.run().runId()).orElseThrow();
        OperationRow operation = cache.readOperation(TENANT, submission.operation().operationId()).orElseThrow();
        WorkflowStateRow state = cache.listWorkflowStates(TENANT).getFirst();
        SourceVersionRow sourceVersion = cache.listSourceVersions(
                TENANT, "filesystem", SOURCE_ID, RESOURCE_ID).getFirst();
        List<ChunkRow> chunks = cache.readChunks(TENANT, sourceVersion.contentRefId());
        KnowledgeProcessingRunRow processingRun = cache.readKnowledgeProcessingRun(
                TENANT, chunks.getFirst().processingRunId()).orElseThrow();
        StageObservation chunkObservation = observation(recorder, "chunk");
        byte[] chunkBytes = artifacts.read(chunkObservation.outputArtifact());
        EvaluationReport evaluation = new SyntheticIngestionEvaluator(loaded.definition())
                .evaluate(loaded.goldBytes(), chunkBytes);
        runMentionAndCanonicalResolution(loaded, variantId, cache, sourceVersion, binding,
                artifacts, recorder);
        ExperimentRunManifest manifest = recorder.build(
                CLOCK.instant().toString(), operation.operationId().toString(), state.workflowId().toString(),
                run.runId().toString(), evaluation,
                List.of(processingRun.processingRunId().toString()), List.of());
        Path output = workDir.resolve("evidence");
        ExperimentEvidenceWriter.write(output, manifest);
        return manifest;
    }

    private static OntologyRelease runBindingStage(
            ExperimentDefinitionLoader.LoadedExperiment loaded,
            String variantId,
            StageArtifactRecorder artifacts,
            ExperimentRunRecorder recorder,
            OntologyReleaseResolver resolver) {
        ExperimentDefinition.ComponentPin pin =
                loaded.pinsForVariant(variantId).get("binding-resolve");
        OntologyBindingStage stage = new OntologyBindingStage(
                "binding-resolve", pin, resolver, artifacts, recorder, CLOCK);
        return stage.apply(loaded.definition().ontology(),
                new StageContext(TENANT, "binding-resolve", testProperties("semantic-benchmark")));
    }

    private static MentionAndCanonicalResult runMentionAndCanonicalResolution(
            ExperimentDefinitionLoader.LoadedExperiment loaded,
            String variantId,
            IngestionCacheClient cache,
            SourceVersionRow sourceVersion,
            OntologyRelease binding,
            StageArtifactRecorder artifacts,
            ExperimentRunRecorder recorder) {
        SourceOutboxRow extractionEvent = cache.listExtractionOutbox(
                        TENANT, "filesystem", SOURCE_ID, RESOURCE_ID)
                .stream()
                .filter(row -> sourceVersion.versionId().equals(row.sourceVersionId()))
                .findFirst()
                .orElseThrow();
        cache.markSourceSearchProjected(extractionEvent, CLOCK.instant());
        QuarantineStore quarantine = new QuarantineStore(SynfluxCassandraTestSupport.session());
        new ExtractionConsumer(cache, new RegexExtractorAdapter(),
                new ExtractionConsumerProperties(true, TENANT, 1, 5, 30, 5000L),
                mock(GraphWriter.class), CLOCK, quarantine, null, tenant -> Optional.of(binding))
                .poll();
        List<ExtractionResultRow> extractionRows = cache.listExtractionResults(
                TENANT, sourceVersion.contentRefId());
        assertThat(extractionRows).isNotEmpty();
        java.util.UUID extractionGeneration = extractionRows.stream()
                .filter(row -> sourceVersion.versionId().equals(row.sourceVersionId()))
                .map(ExtractionResultRow::extractionGeneration)
                .filter(Objects::nonNull)
                .findFirst()
                .orElseThrow();

        ExperimentDefinition.ComponentPin mentionPin =
                loaded.pinsForVariant(variantId).get("mention-extraction");
        MentionExtractionStage mentionStage = new MentionExtractionStage(
                "mention-extraction", mentionPin, cache, artifacts, recorder, CLOCK);
        MentionExtractionReport mentionReport = mentionStage.apply(
                new MentionExtractionRequest(TENANT, sourceVersion.contentRefId(),
                        sourceVersion.versionId(), extractionGeneration,
                        cache.readChunks(TENANT, sourceVersion.contentRefId()).size()),
                new StageContext(TENANT, "mention-extraction",
                        testProperties("semantic-benchmark")));

        ExperimentDefinition.ComponentPin canonicalPin =
                loaded.pinsForVariant(variantId).get("canonical-resolution");
        CanonicalResolutionStage canonicalStage = new CanonicalResolutionStage(
                "canonical-resolution", canonicalPin, loaded.definition().ontology(),
                artifacts, recorder, CLOCK);
        CanonicalCatalog catalog = canonicalCatalog();
        ExperimentDefinition.Ontology ontology = loaded.definition().ontology();
        CanonicalCatalogPin catalogPin = new CanonicalCatalogPin(
                ontology.ontologyId(), ontology.releaseId(), ontology.releaseDigest(),
                catalog.version(), catalog.digest());
        CanonicalResolutionInput input = new CanonicalResolutionInput(
                TENANT, binding, catalog, catalogPin, mentionReport.candidates(),
                MentionExtractionStage.UPSTREAM_MENTION_EXTRACTION_STATUS,
                MentionExtractionStage.UPSTREAM_DIAGNOSTIC);
        CanonicalResolutionReport canonicalReport = canonicalStage.apply(input,
                new StageContext(TENANT, "canonical-resolution",
                        testProperties("semantic-benchmark")));
        return new MentionAndCanonicalResult(mentionReport, canonicalReport);
    }

    private static CanonicalCatalog canonicalCatalog() {
        return new CanonicalCatalog("it-books-canonical-v1", List.of(
                new CanonicalConcept("canon:concept:distributed-system",
                        "distributed system", "Concept", List.of()),
                new CanonicalConcept("canon:algorithm:raft", "Raft", "Algorithm", List.of()),
                new CanonicalConcept("canon:concept:node", "node", "Concept", List.of()),
                new CanonicalConcept("canon:concept:message-mismatch",
                        "message", "Algorithm", List.of()),
                new CanonicalConcept("canon:concept:consensus-a",
                        "Consensus A", "Concept", List.of("Consensus")),
                new CanonicalConcept("canon:concept:consensus-b",
                        "Consensus B", "Concept", List.of("Consensus"))));
    }

    private static OntologyReleaseResolver pinnedResolver(
            ExperimentDefinitionLoader.LoadedExperiment loaded) {
        ExperimentDefinition.Ontology ontology = loaded.definition().ontology();
        OntologyRelease release = new OntologyRelease(
                ontology.releaseId(), ontology.releaseDigest(),
                "project-release-synthetic", "sha256:" + "e".repeat(64),
                ontology.ontologyId(), "WORKSPACE_DEFAULT",
                "binding-synthetic", 1L, "WORKSPACE_DEFAULT", TENANT,
                "ontology-binding-resolution-v1");
        return tenant -> Optional.of(release);
    }

    private static ExperimentDefinitionLoader.LoadedExperiment loadDefinition() {
        return ExperimentDefinitionLoader.load(
                repoRoot(),
                repoRoot().resolve("evaluation/experiment-factory/synthetic-ingestion-v1/experiment-v1.json"));
    }

    private static Path prepareFixture(Path workDir, byte[] sourceBytes) throws IOException {
        Path fixtureRoot = workDir.resolve("fixture-root");
        Path source = fixtureRoot.resolve(RESOURCE_ID);
        Files.createDirectories(source.getParent());
        Files.write(source, sourceBytes);
        return fixtureRoot;
    }

    private static ExtractionPlaneClient extractionClient() throws IOException {
        ExtractionPlaneClient client = mock(ExtractionPlaneClient.class);
        when(client.isEnabled()).thenReturn(true);
        when(client.defaultPriorityClass()).thenReturn(PriorityClass.PRIORITY_NORMAL);
        DocumentPayload payload = CanonicalEvaluationFixtures.payload("synthetic");
        when(client.extract(any())).thenReturn(ExtractionResult.newBuilder()
                .setStatus(ExtractionStatus.STATUS_COMPLETED)
                .setFlattenedText(payload.getFlattenedText())
                .setPayload(StructuredPayload.newBuilder().setInlineContent(payload.toByteString()))
                .build());
        return client;
    }

    private static PipelineStage<ParsedDocument, ChunkedDocument> observedChunk(
            String stageId,
            ExperimentDefinition.ComponentPin pin,
            PipelineStage<ParsedDocument, ChunkedDocument> delegate,
            StageArtifactRecorder artifacts,
            ExperimentRunRecorder recorder) {
        return new ObservedPipelineStage<>(
                stageId, pin.componentId(), pin.version(), pin.contractVersion(), delegate,
                artifacts, recorder, CLOCK,
                "text/plain", document -> ExperimentJson.utf8(document.text()),
                "application/json", ChunkArtifactCodec::encode,
                ignored -> ExperimentOutcome.SUCCEEDED);
    }

    private static FixtureSourceWorkflow workflow(
            Path fixtureRoot,
            IngestionCacheClient cache,
            FixtureIngestionService lifecycle,
            OperationService operations,
            ContentPullPort pullPort,
            AcquireStage acquire,
            ExtractionStage extraction,
            PipelineStage<ParsedDocument, ChunkedDocument> chunk,
            PersistStage persist,
            String chunkStrategy) {
        if (cache.readSource(TENANT, SOURCE_ID).isEmpty()) {
            cache.createSourceIfAbsent(new SourceRow(
                    TENANT, SOURCE_ID, "filesystem", "file", fixtureRoot.toUri().toString(),
                    Set.of("DISCOVER"), "ACTIVE", BASE_TIME.minusSeconds(1), null));
        }
        return new FixtureSourceWorkflow(
                cache, pullPort, acquire, extraction, chunk,
                new NoOpAnnotationStage(), new NoOpEnrichmentStage(), new NoOpEmbeddingStage(),
                persist, testProperties(chunkStrategy), lifecycle, operations, Runnable::run,
                new FilesystemFixturePolicy(fixtureRoot), CLOCK);
    }

    private static SynfluxProperties testProperties(String chunkStrategy) {
        return new SynfluxProperties(
                new SynfluxProperties.Ingest(1, 1000,
                        new SynfluxProperties.Ingest.Chunk(chunkStrategy, 400, 50)),
                new SynfluxProperties.Pipeline(false, false, false),
                new SynfluxProperties.Enrichment("http://x", "m", 1),
                new SynfluxProperties.Embedding("http://x", "m", 16),
                new SynfluxProperties.Annotation("http://x", "rule-engine", "1.0"),
                new SynfluxProperties.Kafka(1, 1, 1));
    }

    private static VerifiedIngestionContext principal() {
        return new VerifiedIngestionContext(TENANT, "fixture-connector", "CONNECTOR");
    }

    private static StageObservation observation(ExperimentRunRecorder recorder, String stageId) {
        ExperimentRunManifest manifest = recorder.build(
                CLOCK.instant().toString(), "", "", "", new EvaluationReport(
                        "probe", "probe", "probe", "PASS", Map.of(), Map.of(), ""),
                List.of(), List.of());
        return manifest.observed().stages().stream()
                .filter(stage -> stageId.equals(stage.stageId())
                        && stage.outcome() == ExperimentOutcome.SUCCEEDED)
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing succeeded observation for " + stageId));
    }

    private static StageObservation observation(ExperimentRunManifest manifest, String stageId) {
        return manifest.observed().stages().stream()
                .filter(stage -> stageId.equals(stage.stageId())
                        && stage.outcome() == ExperimentOutcome.SUCCEEDED)
                .findFirst()
                .orElseThrow(() -> new AssertionError("missing succeeded observation for " + stageId));
    }

    private static long recorderObservationCount(ExperimentRunRecorder recorder, String stageId) {
        ExperimentRunManifest manifest = recorder.build(
                CLOCK.instant().toString(), "", "", "", new EvaluationReport(
                        "probe", "probe", "probe", "PASS", Map.of(), Map.of(), ""),
                List.of(), List.of());
        return manifest.observed().stages().stream()
                .filter(stage -> stageId.equals(stage.stageId())
                        && stage.outcome() == ExperimentOutcome.SUCCEEDED)
                .count();
    }

    private static ExperimentDefinition.ComponentPin pin(ExperimentRunManifest manifest, String stageId) {
        return manifest.requested().components().stream()
                .filter(pin -> stageId.equals(pin.stageId()))
                .findFirst()
                .orElseThrow();
    }

    private record MentionAndCanonicalResult(
            MentionExtractionReport mentionReport,
            CanonicalResolutionReport canonicalReport
    ) {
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

    private static class RecordingAcquireStage extends AcquireStage {
        private final String stageId;
        private final ExperimentDefinition.ComponentPin pin;
        private final StageArtifactRecorder artifacts;
        private final ExperimentRunRecorder recorder;
        private final Clock clock;
        private final AtomicInteger applyCount;

        RecordingAcquireStage(ContentPullPort pullPort, org.synanton.contentcache.ContentStore contentStore,
                              String stageId, ExperimentDefinition.ComponentPin pin,
                              StageArtifactRecorder artifacts, ExperimentRunRecorder recorder,
                              Clock clock, AtomicInteger applyCount) {
            super(pullPort, contentStore);
            this.stageId = stageId;
            this.pin = pin;
            this.artifacts = artifacts;
            this.recorder = recorder;
            this.clock = clock;
            this.applyCount = applyCount;
        }

        @Override
        public AcquiredDocument apply(ContentRef ref, StageContext context) {
            Instant started = clock.instant();
            applyCount.incrementAndGet();
            try {
                AcquiredDocument acquired = super.apply(ref, context);
                ArtifactReference input = artifacts.store("text/markdown", acquired.bytes());
                ArtifactReference output = artifacts.store("text/markdown", acquired.bytes());
                recorder.record(new StageObservation(
                        stageId, pin.componentId(), pin.version(), pin.contractVersion(), 1,
                        ExperimentOutcome.SUCCEEDED, input, output, "", "", "", "",
                        started.toString(), clock.instant().toString(), ""));
                return acquired;
            } catch (RuntimeException failure) {
                recorder.record(new StageObservation(
                        stageId, pin.componentId(), pin.version(), pin.contractVersion(), 1,
                        ExperimentOutcome.FAILED, null, null, "", "", "", "",
                        started.toString(), clock.instant().toString(),
                        failure.getClass().getSimpleName() + ": " + failure.getMessage()));
                throw failure;
            }
        }
    }

    private static class RecordingExtractionStage extends ExtractionStage {
        private final String stageId;
        private final ExperimentDefinition.ComponentPin pin;
        private final StageArtifactRecorder artifacts;
        private final ExperimentRunRecorder recorder;
        private final Clock clock;

        RecordingExtractionStage(ExtractionPlaneClient client, ObjectStorePort store, String bucket,
                                 String stageId, ExperimentDefinition.ComponentPin pin,
                                 StageArtifactRecorder artifacts, ExperimentRunRecorder recorder,
                                 Clock clock) {
            super(client, store, bucket);
            this.stageId = stageId;
            this.pin = pin;
            this.artifacts = artifacts;
            this.recorder = recorder;
            this.clock = clock;
        }

        @Override
        public ParsedDocument apply(AcquiredDocument document, StageContext context) {
            Instant started = clock.instant();
            try {
                ArtifactReference input = artifacts.store("application/octet-stream", document.bytes());
                ParsedDocument parsed = super.apply(document, context);
                byte[] outputBytes = parsed.documentPayload() == null
                        ? ExperimentJson.utf8(parsed.text())
                        : parsed.documentPayload().toByteArray();
                ArtifactReference output = artifacts.store(
                        parsed.documentPayload() == null ? "text/plain" : "application/x-protobuf", outputBytes);
                recorder.record(new StageObservation(
                        stageId, pin.componentId(), pin.version(), pin.contractVersion(), 1,
                        ExperimentOutcome.SUCCEEDED, input, output, "", "", "", "",
                        started.toString(), clock.instant().toString(), ""));
                return parsed;
            } catch (RuntimeException failure) {
                recorder.record(new StageObservation(
                        stageId, pin.componentId(), pin.version(), pin.contractVersion(), 1,
                        ExperimentOutcome.FAILED, null, null, "", "", "", "",
                        started.toString(), clock.instant().toString(),
                        failure.getClass().getSimpleName() + ": " + failure.getMessage()));
                throw failure;
            }
        }
    }

    private static class RecordingPersistStage extends PersistStage {
        private final IngestionCacheClient cache;
        private final String stageId;
        private final ExperimentDefinition.ComponentPin pin;
        private final StageArtifactRecorder artifacts;
        private final ExperimentRunRecorder recorder;
        private final Clock clock;

        RecordingPersistStage(IngestionCacheClient cache, String stageId, ExperimentDefinition.ComponentPin pin,
                              StageArtifactRecorder artifacts, ExperimentRunRecorder recorder, Clock clock) {
            super(cache);
            this.cache = cache;
            this.stageId = stageId;
            this.pin = pin;
            this.artifacts = artifacts;
            this.recorder = recorder;
            this.clock = clock;
        }

        @Override
        public ChunkedDocument apply(ChunkedDocument document, StageContext context) {
            Instant started = clock.instant();
            try {
                byte[] inputBytes = ChunkArtifactCodec.encode(document);
                ArtifactReference input = artifacts.store("application/json", inputBytes);
                ChunkedDocument outputDoc = super.apply(document, context);
                byte[] outputBytes = ChunkArtifactCodec.encode(outputDoc);
                ArtifactReference output = artifacts.store("application/json", outputBytes);
                String processingRunId = cache.readChunks(
                                context.tenant(), outputDoc.parsed().acquired().contentRefId()).stream()
                        .map(ChunkRow::processingRunId)
                        .filter(Objects::nonNull)
                        .map(UUID::toString)
                        .findFirst()
                        .orElse("");
                recorder.record(new StageObservation(
                        stageId, pin.componentId(), pin.version(), pin.contractVersion(), 1,
                        ExperimentOutcome.SUCCEEDED, input, output, processingRunId, "", "", "",
                        started.toString(), clock.instant().toString(), ""));
                return outputDoc;
            } catch (RuntimeException failure) {
                recorder.record(new StageObservation(
                        stageId, pin.componentId(), pin.version(), pin.contractVersion(), 1,
                        ExperimentOutcome.FAILED, null, null, "", "", "", "",
                        started.toString(), clock.instant().toString(),
                        failure.getClass().getSimpleName() + ": " + failure.getMessage()));
                throw failure;
            }
        }
    }
}
