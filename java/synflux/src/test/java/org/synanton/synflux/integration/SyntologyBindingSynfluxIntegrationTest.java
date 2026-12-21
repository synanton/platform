package org.synanton.synflux.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.synanton.common.jwt.ServiceTokenMinter;
import org.synanton.common.jwt.SubjectAssertion;
import org.synanton.common.tenant.TenantContext;
import org.synanton.contentcache.FileSystemContentStore;
import org.synanton.extraction.engine.ExtractionContext;
import org.synanton.extraction.engine.ExtractionEngineAdapter;
import org.synanton.extraction.engine.ExtractionIntegrity;
import org.synanton.extraction.engine.ExtractionResult;
import org.synanton.extraction.engine.LlmProvenance;
import org.synanton.extraction.engine.LlmUsage;
import org.synanton.extraction.engine.PreEntity;
import org.synanton.extraction.engine.TextSegment;
import org.synanton.extraction.engine.regex.RegexExtractorAdapter;
import org.synanton.ingestioncache.client.IngestionCacheClient;
import org.synanton.ingestioncache.domain.ChunkRow;
import org.synanton.ingestioncache.domain.ExtractionRequestRow;
import org.synanton.ingestioncache.domain.ExtractionResultRow;
import org.synanton.ingestioncache.domain.SourceIdentityRow;
import org.synanton.ingestioncache.domain.SourceOutboxRow;
import org.synanton.ingestioncache.domain.SourceRow;
import org.synanton.ingestioncache.domain.SourceVersionRow;
import org.synanton.ingestioncache.quarantine.QuarantineGeneration;
import org.synanton.ingestioncache.quarantine.QuarantineStore;
import org.synanton.synflux.SynfluxCassandraTestSupport;
import org.synanton.synflux.config.ExtractionConsumerProperties;
import org.synanton.synflux.config.SynfluxProperties;
import org.synanton.synflux.experiment.EvaluationReport;
import org.synanton.synflux.experiment.CanonicalCatalogPin;
import org.synanton.synflux.experiment.CanonicalResolutionInput;
import org.synanton.synflux.experiment.CanonicalResolutionOutcome;
import org.synanton.synflux.experiment.CanonicalResolutionReport;
import org.synanton.synflux.experiment.CanonicalResolutionStage;
import org.synanton.synflux.experiment.ExperimentJson;
import org.synanton.synflux.experiment.MentionExtractionReport;
import org.synanton.synflux.experiment.MentionExtractionRequest;
import org.synanton.synflux.experiment.MentionExtractionStage;
import org.synanton.synflux.experiment.ExperimentDefinition;
import org.synanton.synflux.experiment.ExperimentDefinitionLoader;
import org.synanton.synflux.experiment.ExperimentOutcome;
import org.synanton.synflux.experiment.ExperimentRunManifest;
import org.synanton.synflux.experiment.ExperimentRunRecorder;
import org.synanton.synflux.experiment.OntologyBindingStage;
import org.synanton.synflux.experiment.StageArtifactRecorder;
import org.synanton.synflux.resolution.CanonicalCatalog;
import org.synanton.synflux.resolution.CanonicalConcept;
import org.synanton.synflux.extraction.ExtractionConsumer;
import org.synanton.synflux.extraction.graph.GraphWriter;
import org.synanton.synflux.extraction.ontology.HttpSyntologyOntologyReleaseResolver;
import org.synanton.synflux.extraction.ontology.OntologyRelease;
import org.synanton.synflux.pipeline.StageContext;
import org.synanton.testsupport.syntology.SyntologyEmbeddedTestApplication;
import org.synanton.syntology.domain.model.OntologyVersion;
import org.synanton.syntology.domain.model.ontology.OntologyBindingRevision;
import org.synanton.syntology.domain.model.project.ProjectArtifact;
import org.synanton.syntology.domain.model.project.ProjectManifest;
import org.synanton.syntology.domain.model.project.ProjectRelease;
import org.synanton.syntology.domain.port.out.MetadataRepository;
import org.synanton.syntology.domain.service.OntologyBindingService;
import org.synanton.syntology.domain.service.ProjectManifestValidator;
import org.synanton.syntology.domain.service.ProjectReleaseService;
import org.synanton.syntology.domain.service.ProjectService;
import org.synanton.syntology.domain.service.ProjectValidationService;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ResourceLock("shared-test-databases")
class SyntologyBindingSynfluxIntegrationTest {

    private static final String JWT_SECRET = "dev-secret-at-least-32-bytes-long!!";
    private static final String ACTOR = "actor:integration-owner";
    private static final String CONNECTOR = "upload";
    private static final String SOURCE = "binding-integration-source";
    private static final String RESOURCE = "docs/binding-integration.txt";
    private static final String ONTOLOGY_ID = "it-books";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final byte[] ARTIFACT_CONTENT = "{\"terms\":[]}".getBytes(StandardCharsets.UTF_8);

    private static ConfigurableApplicationContext syntology;
    private static String baseUrl;
    private static Path tempDir;

    @BeforeAll
    static void startEmbeddedSyntology() throws Exception {
        tempDir = Files.createTempDirectory("syntology-synflux-it");
        Path migrations = repoRoot().resolve("java/syntology/src/test/resources/db/migration-h2");
        syntology = new SpringApplicationBuilder(SyntologyEmbeddedTestApplication.class)
                .web(WebApplicationType.SERVLET)
                .run("--server.port=0",
                        "--spring.datasource.url=jdbc:h2:mem:syntology-synflux-it;"
                                + "DB_CLOSE_DELAY=-1;MODE=PostgreSQL;NON_KEYWORDS=VERSION",
                        "--spring.datasource.driver-class-name=org.h2.Driver",
                        "--spring.datasource.username=sa",
                        "--spring.datasource.password=",
                        "--spring.flyway.enabled=true",
                        "--spring.flyway.locations=filesystem:" + migrations,
                        "--spring.flyway.out-of-order=true",
                        "--syntology.storage.jena.path=" + tempDir.resolve("jena"),
                        "--syntology.cache.entity-ttl-seconds=600",
                        "--syntology.ontology-dir=" + tempDir.resolve("ontologies"),
                        "--syntology.schema.git-root=" + repoRoot(),
                        "--syntology.auth.enabled=true",
                        "--syntology.auth.jwt-secret=" + JWT_SECRET,
                        "--syntology.tenant.default-id=demo",
                        "--syntology.ontology.validation.scheduler-enabled=false",
                        "--spring.main.banner-mode=off",
                        "--logging.level.root=WARN");
        baseUrl = "http://127.0.0.1:"
                + syntology.getEnvironment().getProperty("local.server.port");
    }

    @AfterAll
    static void stopEmbeddedSyntology() {
        TenantContext.clear();
        if (syntology != null) {
            syntology.close();
        }
    }

    @BeforeEach
    void resetState() {
        TenantContext.clear();
        SynfluxCassandraTestSupport.reset();
    }

    @Test
    void workspaceBindingFlowsThroughRealResolverIntoConsumerProvenanceAndFactoryManifest() throws Exception {
        String tenant = "it-workspace-binding-" + UUID.randomUUID();
        ExperimentDefinitionLoader.LoadedExperiment loaded = loadDefinition();
        ExperimentDefinition.Ontology pin = loaded.definition().ontology();
        Target first = createRelease(tenant, ONTOLOGY_ID, pin.releaseId(), pin.releaseDigest());
        Target second = createRelease(tenant, ONTOLOGY_ID,
                "release-it-books-second-" + UUID.randomUUID().toString().substring(0, 8),
                "b".repeat(64));
        actor(tenant, ACTOR);
        OntologyBindingRevision created = bindingService().createWorkspaceDefault(
                first.projectReleaseId(), first.projectReleaseDigest(), first.ontologyId(),
                first.ontologyReleaseId(), first.ontologyReleaseDigest(), null, "initial binding");
        assertThat(created.revision()).isEqualTo(1);

        HttpSyntologyOntologyReleaseResolver resolver = resolver(tenant);
        Path workDir = tempDir.resolve("factory-" + UUID.randomUUID());
        Files.createDirectories(workDir);
        FileSystemContentStore contentStore = new FileSystemContentStore(workDir.resolve("content-cache"));
        StageArtifactRecorder artifacts = new StageArtifactRecorder(contentStore, tenant, "experiment:test");
        ExperimentRunRecorder recorder = new ExperimentRunRecorder(
                loaded, "reference-semantic-benchmark", "binding-factory-run",
                "test:authorization:binding-integration", Clock.fixed(
                        Instant.parse("2026-12-21T10:00:00Z"), ZoneOffset.UTC));
        ExperimentDefinition.ComponentPin bindingPin =
                loaded.pinsForVariant("reference-semantic-benchmark").get("binding-resolve");
        OntologyRelease resolved = new OntologyBindingStage(
                "binding-resolve", bindingPin, resolver, artifacts, recorder,
                Clock.fixed(Instant.parse("2026-12-21T10:00:00Z"), ZoneOffset.UTC))
                .apply(pin, new StageContext(tenant, "binding-resolve", synfluxProperties()));

        assertThat(resolved.bindingSource()).isEqualTo("WORKSPACE_DEFAULT");
        assertThat(resolved.bindingId()).isEqualTo(created.bindingId());
        assertThat(resolved.bindingRevision()).isEqualTo(1L);
        assertThat(resolved.bindingScopeType()).isEqualTo("WORKSPACE_DEFAULT");
        assertThat(resolved.bindingScopeKey()).isEqualTo(tenant);
        assertThat(resolved.projectReleaseId()).isEqualTo(first.projectReleaseId());
        assertThat(resolved.projectReleaseDigest()).isEqualTo(first.projectReleaseDigest());
        assertThat(resolved.ontologyId()).isEqualTo(ONTOLOGY_ID);
        assertThat(resolved.releaseId()).isEqualTo(pin.releaseId());
        assertThat(resolved.releaseDigest()).isEqualTo(pin.releaseDigest());

        Fixture fixture = seed(tenant, "Halcyon-7 requires a helium leak check.");
        QuarantineStore quarantine = new QuarantineStore(SynfluxCassandraTestSupport.session());
        ExtractionEngineAdapter adapter = new RegexExtractorAdapter();
        new ExtractionConsumer(cache(), adapter,
                new ExtractionConsumerProperties(true, tenant, 1, 5, 30, 5000L),
                mock(GraphWriter.class), Clock.systemUTC(), quarantine, null, resolver).poll();

        QuarantineGeneration generation = quarantine.generations(tenant, fixture.versionId()).getFirst();
        assertThat(generation.ontologyReleaseId()).isEqualTo(pin.releaseId());
        assertThat(generation.ontologyReleaseDigest()).isEqualTo(pin.releaseDigest());
        assertThat(generation.projectReleaseId()).isEqualTo(first.projectReleaseId());
        assertThat(generation.projectReleaseDigest()).isEqualTo(first.projectReleaseDigest());
        assertThat(generation.ontologyId()).isEqualTo(ONTOLOGY_ID);
        assertThat(generation.ontologyBindingSource()).isEqualTo("WORKSPACE_DEFAULT");
        assertThat(generation.ontologyBindingId()).isEqualTo(created.bindingId());
        assertThat(generation.ontologyBindingRevision()).isEqualTo(1L);
        assertThat(generation.ontologyBindingScopeType()).isEqualTo("WORKSPACE_DEFAULT");
        assertThat(generation.ontologyBindingScopeKey()).isEqualTo(tenant);
        assertThat(generation.ontologyBindingContractVersion())
                .isEqualTo("ontology-binding-resolution-v1");

        ExtractionRequestRow requestRow = requestRow(tenant, fixture.versionId(), fixture.contentRefId());
        var persisted = cache().readExtractionOntologyRelease(requestRow).orElseThrow();
        assertThat(persisted.releaseId()).isEqualTo(generation.ontologyReleaseId());
        assertThat(persisted.releaseDigest()).isEqualTo(generation.ontologyReleaseDigest());
        assertThat(persisted.projectReleaseId()).isEqualTo(generation.projectReleaseId());
        assertThat(persisted.projectReleaseDigest()).isEqualTo(generation.projectReleaseDigest());
        assertThat(persisted.ontologyId()).isEqualTo(generation.ontologyId());
        assertThat(persisted.bindingSource()).isEqualTo(generation.ontologyBindingSource());
        assertThat(persisted.bindingId()).isEqualTo(generation.ontologyBindingId());
        assertThat(persisted.bindingRevision()).isEqualTo(generation.ontologyBindingRevision());
        assertThat(persisted.bindingScopeType()).isEqualTo(generation.ontologyBindingScopeType());
        assertThat(persisted.bindingScopeKey()).isEqualTo(generation.ontologyBindingScopeKey());
        assertThat(persisted.bindingContractVersion()).isEqualTo(generation.ontologyBindingContractVersion());

        List<ExtractionResultRow> extractionRows = cache().listExtractionResults(
                tenant, fixture.contentRefId());
        assertThat(extractionRows).isNotEmpty();
        UUID extractionGeneration = extractionRows.stream()
                .filter(row -> fixture.versionId().equals(row.sourceVersionId()))
                .map(ExtractionResultRow::extractionGeneration)
                .filter(Objects::nonNull)
                .findFirst()
                .orElseThrow();
        ExperimentDefinition.ComponentPin mentionPin =
                loaded.pinsForVariant("reference-semantic-benchmark").get("mention-extraction");
        MentionExtractionStage mentionStage = new MentionExtractionStage(
                "mention-extraction", mentionPin, cache(), artifacts, recorder,
                Clock.fixed(Instant.parse("2026-12-21T10:00:00Z"), ZoneOffset.UTC));
        MentionExtractionReport mentionReport = mentionStage.apply(
                new MentionExtractionRequest(tenant, fixture.contentRefId(), fixture.versionId(),
                        extractionGeneration,
                        cache().readChunks(tenant, fixture.contentRefId()).size()),
                new StageContext(tenant, "mention-extraction", synfluxProperties()));
        assertThat(mentionReport.candidateCount()).isGreaterThan(0);

        CanonicalCatalog catalog = new CanonicalCatalog("it-books-canonical-v1", List.of(
                new CanonicalConcept("canon:concept:halcyon-7", "Halcyon-7", "Concept",
                        List.of())));
        ExperimentDefinition.ComponentPin canonicalPin =
                loaded.pinsForVariant("reference-semantic-benchmark").get("canonical-resolution");
        CanonicalResolutionStage canonicalStage = new CanonicalResolutionStage(
                "canonical-resolution", canonicalPin, pin, artifacts, recorder,
                Clock.fixed(Instant.parse("2026-12-21T10:00:00Z"), ZoneOffset.UTC));
        CanonicalResolutionInput canonicalInput = new CanonicalResolutionInput(
                tenant, resolved, catalog,
                new CanonicalCatalogPin(pin.ontologyId(), pin.releaseId(), pin.releaseDigest(),
                        catalog.version(), catalog.digest()),
                mentionReport.candidates(),
                MentionExtractionStage.UPSTREAM_MENTION_EXTRACTION_STATUS,
                MentionExtractionStage.UPSTREAM_DIAGNOSTIC);
        CanonicalResolutionReport canonicalReport = canonicalStage.apply(canonicalInput,
                new StageContext(tenant, "canonical-resolution", synfluxProperties()));

        ExperimentRunManifest manifest = recorder.build(
                "2026-12-21T10:00:01Z", "", "", "",
                new EvaluationReport("probe", "probe", "probe", "PASS", Map.of(), Map.of(), ""),
                List.of(), List.of());
        assertThat(manifest.observed().ontologyBinding()).isNotNull();
        assertThat(manifest.observed().ontologyBinding().bindingSource()).isEqualTo("WORKSPACE_DEFAULT");
        assertThat(manifest.observed().ontologyBinding().bindingId()).isEqualTo(created.bindingId());
        assertThat(manifest.observed().ontologyBinding().bindingRevision()).isEqualTo(1L);
        assertThat(manifest.observed().ontologyBinding().projectReleaseId())
                .isEqualTo(generation.projectReleaseId());
        assertThat(manifest.observed().ontologyBinding().ontologyReleaseId())
                .isEqualTo(generation.ontologyReleaseId());
        assertThat(manifest.observed().ontologyBinding().ontologyReleaseDigest())
                .isEqualTo(generation.ontologyReleaseDigest());
        assertThat(manifest.observed().stages()).anySatisfy(stage -> {
            assertThat(stage.stageId()).isEqualTo("binding-resolve");
            assertThat(stage.outcome()).isEqualTo(ExperimentOutcome.SUCCEEDED);
            assertThat(stage.outputArtifact()).isNotNull();
        });
        assertThat(new String(artifacts.read(manifest.observed().ontologyBinding().artifact()),
                StandardCharsets.UTF_8)).contains(created.bindingId());
        assertThat(manifest.observed().mentionExtraction()).isNotNull();
        assertThat(manifest.observed().mentionExtraction().contentRefId())
                .isEqualTo(fixture.contentRefId().toString());
        assertThat(manifest.observed().mentionExtraction().sourceVersionId())
                .isEqualTo(fixture.versionId().toString());
        assertThat(manifest.observed().mentionExtraction().extractionGeneration())
                .isEqualTo(extractionGeneration.toString());
        assertThat(manifest.observed().mentionExtraction().candidateCount())
                .isEqualTo(mentionReport.candidateCount());
        assertThat(artifacts.read(manifest.observed().mentionExtraction().artifact()))
                .isEqualTo(ExperimentJson.bytes(mentionReport));
        assertThat(manifest.observed().canonicalResolution()).isNotNull();
        assertThat(manifest.observed().canonicalResolution().bindingSource())
                .isEqualTo("WORKSPACE_DEFAULT");
        assertThat(manifest.observed().canonicalResolution().bindingId()).isEqualTo(created.bindingId());
        assertThat(manifest.observed().canonicalResolution().bindingRevision()).isEqualTo(1L);
        assertThat(manifest.observed().canonicalResolution().projectReleaseId())
                .isEqualTo(first.projectReleaseId());
        assertThat(manifest.observed().canonicalResolution().ontologyReleaseId()).isEqualTo(pin.releaseId());
        assertThat(manifest.observed().canonicalResolution().ontologyReleaseDigest())
                .isEqualTo(pin.releaseDigest());
        assertThat(manifest.observed().canonicalResolution().upstreamMentionExtractionStatus())
                .isEqualTo("CONSUMED");
        assertThat(manifest.observed().canonicalResolution().outcomes())
                .anySatisfy(outcome -> {
                    assertThat(outcome.surfaceForm()).isEqualTo("Halcyon-7");
                    assertThat(outcome.proposedType()).isEqualTo("Concept");
                    assertThat(outcome.outcome()).isEqualTo(CanonicalResolutionOutcome.RESOLVED);
                    assertThat(outcome.sourceVersionId()).isEqualTo(fixture.versionId().toString());
                    assertThat(outcome.extractionGeneration())
                            .isEqualTo(extractionGeneration.toString());
                })
                .allSatisfy(outcome -> {
                    assertThat(outcome.sourceContentRefId())
                            .isEqualTo(fixture.contentRefId().toString());
                    assertThat(outcome.sourceVersionId())
                            .isEqualTo(fixture.versionId().toString());
                    assertThat(outcome.extractionGeneration())
                            .isEqualTo(extractionGeneration.toString());
                    assertThat(outcome.charStart()).isNotNull().isGreaterThanOrEqualTo(0);
                    assertThat(outcome.charEnd()).isNotNull().isGreaterThan(outcome.charStart());
                    assertThat(outcome.context()).isNotBlank();
                });
        assertThat(artifacts.read(manifest.observed().canonicalResolution().artifact()))
                .isEqualTo(ExperimentJson.bytes(canonicalReport));
        assertThat(manifest.observed().stages()).anySatisfy(stage -> {
            assertThat(stage.stageId()).isEqualTo("canonical-resolution");
            assertThat(stage.diagnostic()).contains("UPSTREAM_EXTRACTION_CONSUMER");
        });

        actor(tenant, ACTOR);
        bindingService().updateBinding(created.bindingId(), 1, second.projectReleaseId(),
                second.projectReleaseDigest(), second.ontologyId(), second.ontologyReleaseId(),
                second.ontologyReleaseDigest(), null, "future default changed");
        QuarantineGeneration historical = quarantine.generations(tenant, fixture.versionId()).getFirst();
        assertThat(historical.ontologyBindingRevision()).isEqualTo(1L);
        assertThat(historical.projectReleaseId()).isEqualTo(first.projectReleaseId());
        assertThat(historical.ontologyReleaseId()).isEqualTo(pin.releaseId());

        HttpSyntologyOntologyReleaseResolver explicit = new HttpSyntologyOntologyReleaseResolver(
                baseUrl, ONTOLOGY_ID, second.projectReleaseId(), new ObjectMapper(),
                new ServiceTokenMinter(JWT_SECRET));
        OntologyRelease explicitRelease = explicit.resolve(tenant).orElseThrow();
        assertThat(explicitRelease.bindingSource()).isEqualTo("EXPLICIT_PROJECT_RELEASE");
        assertThat(explicitRelease.projectReleaseId()).isEqualTo(second.projectReleaseId());
        assertThat(explicitRelease.bindingId()).isNull();
        assertThat(explicitRelease.bindingRevision()).isNull();
    }

    @Test
    void retryAfterPartialExecutionReusesPersistedBindingAfterWorkspaceDefaultChanges() throws Exception {
        String tenant = "it-retry-binding-" + UUID.randomUUID();
        ExperimentDefinition.Ontology pin = loadDefinition().definition().ontology();
        Target first = createRelease(tenant, ONTOLOGY_ID, pin.releaseId(), pin.releaseDigest());
        Target second = createRelease(tenant, ONTOLOGY_ID,
                "release-it-books-second-" + UUID.randomUUID().toString().substring(0, 8),
                "b".repeat(64));
        actor(tenant, ACTOR);
        OntologyBindingRevision created = bindingService().createWorkspaceDefault(
                first.projectReleaseId(), first.projectReleaseDigest(), first.ontologyId(),
                first.ontologyReleaseId(), first.ontologyReleaseDigest(), null, "initial");
        HttpSyntologyOntologyReleaseResolver resolver = resolver(tenant);
        Fixture fixture = seed(tenant, "Halcyon-7 requires a helium leak check.");
        QuarantineStore quarantine = new QuarantineStore(SynfluxCassandraTestSupport.session());
        AtomicInteger calls = new AtomicInteger();
        ExtractionEngineAdapter adapter = new ExtractionEngineAdapter() {
            @Override
            public ExtractionResult extract(TextSegment segment, ExtractionContext context) {
                if (calls.getAndIncrement() == 0) {
                    throw new IllegalStateException("simulated partial extraction failure");
                }
                return successfulResult();
            }
        };
        MutableClock clock = new MutableClock(Instant.parse("2026-12-21T11:00:00Z"));
        ExtractionConsumer consumer = new ExtractionConsumer(cache(),
                adapter,
                new ExtractionConsumerProperties(true, tenant, 1, 5, 30, 5000L),
                mock(GraphWriter.class), clock, quarantine, null, resolver);

        consumer.poll();

        assertThat(cache().readExtractionStatus(tenant, CONNECTOR, SOURCE, RESOURCE,
                fixture.versionId())).contains("EXTRACTION_FAILED");
        assertThat(quarantine.generations(tenant, fixture.versionId())).isEmpty();
        ExtractionRequestRow afterFailure = requestRow(tenant, fixture.versionId(), fixture.contentRefId());
        var pinnedAfterFailure = cache().readExtractionOntologyRelease(afterFailure).orElseThrow();
        assertThat(pinnedAfterFailure.bindingRevision()).isEqualTo(1L);
        assertThat(pinnedAfterFailure.projectReleaseId()).isEqualTo(first.projectReleaseId());

        actor(tenant, ACTOR);
        bindingService().updateBinding(created.bindingId(), 1, second.projectReleaseId(),
                second.projectReleaseDigest(), second.ontologyId(), second.ontologyReleaseId(),
                second.ontologyReleaseDigest(), null, "workspace default moved");
        clock.advance(java.time.Duration.ofSeconds(60));
        consumer.poll();

        QuarantineGeneration generation = quarantine.generations(tenant, fixture.versionId()).getFirst();
        assertThat(generation.ontologyBindingSource()).isEqualTo("WORKSPACE_DEFAULT");
        assertThat(generation.ontologyBindingId()).isEqualTo(created.bindingId());
        assertThat(generation.ontologyBindingRevision()).isEqualTo(1L);
        assertThat(generation.projectReleaseId()).isEqualTo(first.projectReleaseId());
        assertThat(generation.projectReleaseDigest()).isEqualTo(first.projectReleaseDigest());
        assertThat(generation.ontologyReleaseId()).isEqualTo(pin.releaseId());
        assertThat(generation.ontologyReleaseDigest()).isEqualTo(pin.releaseDigest());
        assertThat(generation.ontologyBindingContractVersion())
                .isEqualTo("ontology-binding-resolution-v1");
        assertThat(calls).hasValue(2);
    }

    @Test
    void revokedBindingFailsClosedThroughSynfluxConsumerWithoutLegacyFallback() throws Exception {
        String tenant = "it-revoked-binding-" + UUID.randomUUID();
        ExperimentDefinition.Ontology pin = loadDefinition().definition().ontology();
        Target target = createRelease(tenant, ONTOLOGY_ID, pin.releaseId(), pin.releaseDigest());
        insertLegacyActive(tenant, "legacy-ontology", "legacy-release-1");
        actor(tenant, ACTOR);
        OntologyBindingRevision created = bindingService().createWorkspaceDefault(
                target.projectReleaseId(), target.projectReleaseDigest(), target.ontologyId(),
                target.ontologyReleaseId(), target.ontologyReleaseDigest(), null, "initial");
        bindingService().revokeBinding(created.bindingId(), 1, "retire");
        ExperimentDefinitionLoader.LoadedExperiment loaded = loadDefinition();
        Path revokedWorkDir = tempDir.resolve("revoked-factory-" + UUID.randomUUID());
        Files.createDirectories(revokedWorkDir);
        FileSystemContentStore revokedStore =
                new FileSystemContentStore(revokedWorkDir.resolve("content-cache"));
        StageArtifactRecorder revokedArtifacts =
                new StageArtifactRecorder(revokedStore, tenant, "experiment:test");
        Clock revokedClock = Clock.fixed(Instant.parse("2026-12-21T10:00:00Z"), ZoneOffset.UTC);
        ExperimentRunRecorder revokedRecorder = new ExperimentRunRecorder(
                loaded, "reference-semantic-benchmark", "revoked-binding-run",
                "test:authorization:revoked-binding", revokedClock);
        OntologyBindingStage revokedBindingStage = new OntologyBindingStage(
                "binding-resolve",
                loaded.pinsForVariant("reference-semantic-benchmark").get("binding-resolve"),
                resolver(tenant), revokedArtifacts, revokedRecorder, revokedClock);
        assertThatThrownBy(() -> revokedBindingStage.apply(pin,
                new StageContext(tenant, "binding-resolve", synfluxProperties())))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("BINDING_REVOKED");
        ExperimentRunManifest revokedManifest = revokedRecorder.build(
                "2026-12-21T10:00:01Z", "", "", "",
                new EvaluationReport("probe", "probe", "probe", "PASS", Map.of(), Map.of(), ""),
                List.of(), List.of());
        assertThat(revokedManifest.observed().overallOutcome()).isEqualTo(ExperimentOutcome.FAILED);
        assertThat(revokedManifest.observed().ontologyBinding()).isNull();
        assertThat(revokedManifest.observed().canonicalResolution()).isNull();

        Fixture fixture = seed(tenant, "Halcyon-7 requires a helium leak check.");
        QuarantineStore quarantine = new QuarantineStore(SynfluxCassandraTestSupport.session());
        ExtractionEngineAdapter adapter = mock(ExtractionEngineAdapter.class);

        new ExtractionConsumer(cache(), adapter,
                new ExtractionConsumerProperties(true, tenant, 1, 5, 30, 5000L),
                mock(GraphWriter.class), Clock.systemUTC(), quarantine, null, resolver(tenant)).poll();

        assertThat(cache().readExtractionStatus(tenant, CONNECTOR, SOURCE, RESOURCE,
                fixture.versionId())).contains("EXTRACTION_FAILED");
        assertThat(quarantine.generations(tenant, fixture.versionId())).isEmpty();
        org.mockito.Mockito.verifyNoInteractions(adapter);
        ExtractionRequestRow requestRow = requestRow(tenant, fixture.versionId(), fixture.contentRefId());
        assertThat(cache().readExtractionOntologyRelease(requestRow)).isEmpty();
        List<ExtractionRequestRow> retryable = cache().listPendingExtractionRequests(
                tenant, 10, Instant.now().plusSeconds(120));
        assertThat(retryable).singleElement().satisfies(row -> {
            assertThat(row.status()).isEqualTo("EXTRACTION_FAILED");
            assertThat(row.lastError()).contains("ONTOLOGY_RELEASE_RESOLUTION_FAILED")
                    .contains("BINDING_REVOKED");
        });
    }

    @Test
    void foreignTenantExplicitSelectionIsRedactedAndDoesNotFallBackToLegacy() throws Exception {
        String ownerTenant = "it-owner-binding-" + UUID.randomUUID();
        String callerTenant = "it-caller-binding-" + UUID.randomUUID();
        ExperimentDefinition.Ontology pin = loadDefinition().definition().ontology();
        Target foreign = createRelease(ownerTenant, ONTOLOGY_ID, pin.releaseId(), pin.releaseDigest());
        insertLegacyActive(callerTenant, "legacy-ontology", "legacy-release-1");
        HttpSyntologyOntologyReleaseResolver resolver = new HttpSyntologyOntologyReleaseResolver(
                baseUrl, ONTOLOGY_ID, foreign.projectReleaseId(), new ObjectMapper(),
                new ServiceTokenMinter(JWT_SECRET));

        assertThatThrownBy(() -> resolver.resolve(callerTenant))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("BINDING_PROJECT_RELEASE_NOT_FOUND")
                .hasMessageNotContaining(foreign.projectReleaseId())
                .hasMessageNotContaining(foreign.projectReleaseDigest())
                .hasMessageNotContaining(foreign.ontologyReleaseId())
                .hasMessageNotContaining(foreign.ontologyReleaseDigest());
    }

    private HttpSyntologyOntologyReleaseResolver resolver(String tenant) {
        return new HttpSyntologyOntologyReleaseResolver(
                baseUrl, ONTOLOGY_ID, new ObjectMapper(), new ServiceTokenMinter(JWT_SECRET));
    }

    private static IngestionCacheClient cache() {
        return new IngestionCacheClient(SynfluxCassandraTestSupport.session());
    }

    private static ExtractionResult successfulResult() {
        return new ExtractionResult(
                List.of(new PreEntity("m1", "Halcyon-7", "MaintenanceSystem", 0, 9, "Halcyon-7")),
                List.of(), LlmUsage.NONE, List.of(), ExtractionIntegrity.CLEAN,
                new LlmProvenance("extraction-v2", "a".repeat(64), null, null, null));
    }

    private static ExtractionRequestRow requestRow(String tenant, UUID versionId, UUID contentRefId) {
        return new ExtractionRequestRow(
                tenant, CONNECTOR, SOURCE, RESOURCE, UUID.randomUUID(), versionId,
                contentRefId, "{}", Instant.now(), Instant.now(), "PENDING", 0,
                null, null, false);
    }

    private static Fixture seed(String tenant, String text) {
        IngestionCacheClient cache = cache();
        Instant now = Instant.now();
        cache.createSourceIfAbsent(new SourceRow(tenant, SOURCE, CONNECTOR, "upload",
                "upload://" + SOURCE, Set.of(), "ACTIVE", now, null));
        cache.createSourceIdentityIfAbsent(new SourceIdentityRow(tenant, CONNECTOR, SOURCE, RESOURCE));
        UUID contentRef = UUID.randomUUID();
        UUID versionId = UUID.randomUUID();
        SourceVersionRow version = new SourceVersionRow(tenant, CONNECTOR, SOURCE, RESOURCE, versionId,
                "sha", "rev", now, contentRef, UUID.randomUUID(), "");
        SourceOutboxRow sourceEvent = new SourceOutboxRow(tenant, CONNECTOR, SOURCE, RESOURCE,
                UUID.randomUUID(), "SourcePublished", versionId, null, "{}", now, false);
        SourceOutboxRow extractionEvent = new SourceOutboxRow(tenant, CONNECTOR, SOURCE, RESOURCE,
                UUID.randomUUID(), "ExtractionRequested", versionId, null, "{}", now, false);
        assertThat(cache.insertSourceVersionAndOutboxIfAbsent(version, sourceEvent, extractionEvent)).isTrue();
        cache.markSourceSearchProjected(sourceEvent, now);
        cache.insertChunks(List.of(new ChunkRow(tenant, contentRef, 0, text, "sha0")));
        return new Fixture(contentRef, versionId);
    }

    private static OntologyBindingService bindingService() {
        return syntology.getBean(OntologyBindingService.class);
    }

    private static void insertLegacyActive(String tenant, String ontologyId, String releaseId) {
        syntology.getBean(MetadataRepository.class).insert(new OntologyVersion(
                UUID.randomUUID(), tenant, "v-" + UUID.randomUUID().toString().substring(0, 12),
                "Legacy Active", null, "/graph", "ACTIVE", Instant.now(), releaseId,
                "d".repeat(64), ontologyId));
    }

    private static Target createRelease(
            String tenantId, String ontologyId, String ontologyReleaseId, String ontologyReleaseDigestRaw)
            throws Exception {
        actor(tenantId, ACTOR);
        ProjectService projects = syntology.getBean(ProjectService.class);
        ProjectValidationService validations = syntology.getBean(ProjectValidationService.class);
        ProjectReleaseService releases = syntology.getBean(ProjectReleaseService.class);
        ProjectManifestValidator validator = syntology.getBean(ProjectManifestValidator.class);
        MetadataRepository metadata = syntology.getBean(MetadataRepository.class);
        String projectId = "project:binding-it-" + UUID.randomUUID();
        projects.createProject(projectId);
        ProjectArtifact artifact = projects.createArtifact(projectId, "ontology:" + ontologyId,
                ProjectManifest.ArtifactKind.ONTOLOGY_MODULE, 7, "text/turtle", null,
                "provenance:ontology:7", ARTIFACT_CONTENT);
        metadata.insert(new OntologyVersion(
                UUID.randomUUID(), tenantId, "v-" + UUID.randomUUID().toString().substring(0, 12),
                "Binding target", null, "/graph", "DEPRECATED", Instant.EPOCH, ontologyReleaseId,
                ontologyReleaseDigestRaw, ontologyId));
        ObjectNode manifest = (ObjectNode) MAPPER.readTree("""
                {
                  "manifest_version": 1,
                  "project_id": "project:placeholder",
                  "project_revision": 1,
                  "project_profile": "insurance-domain-v1",
                  "artifacts": [
                    {
                      "artifact_id": "placeholder",
                      "artifact_kind": "ontology_module",
                      "artifact_revision": 7,
                      "content_digest": "sha256:placeholder",
                      "media_type": "text/turtle",
                      "provenance_ref": "provenance:ontology:7"
                    }
                  ],
                  "stages": [{"stage_id": "ontology", "applicability": "required"}],
                  "dependencies": [],
                  "ontology_modules": [
                    {
                      "ontology_definition_id": "placeholder",
                      "ontology_release_id": "placeholder",
                      "ontology_release_digest": "sha256:placeholder"
                    }
                  ],
                  "validation_refs": [],
                  "provenance": {"created_by": "placeholder", "change_request": "change:456"},
                  "manifest_digest": "sha256:0000000000000000000000000000000000000000000000000000000000000000"
                }
                """);
        manifest.put("project_id", projectId);
        manifest.put("project_revision", 1);
        ((ObjectNode) manifest.get("provenance")).put("created_by", ACTOR);
        ObjectNode module = (ObjectNode) manifest.withArray("ontology_modules").get(0);
        module.put("ontology_definition_id", ontologyId);
        module.put("ontology_release_id", ontologyReleaseId);
        module.put("ontology_release_digest", "sha256:" + ontologyReleaseDigestRaw);
        ObjectNode artifactNode = (ObjectNode) manifest.withArray("artifacts").get(0);
        artifactNode.put("artifact_id", artifact.artifactId());
        artifactNode.put("content_digest", artifact.contentDigest());
        String manifestJson = MAPPER.writeValueAsString(manifest);
        manifest.put("manifest_digest", validator.generateDigest(
                tenantId, ACTOR, manifestJson).computedDigest());
        manifestJson = MAPPER.writeValueAsString(manifest);
        try {
            projects.createRevision(projectId, 0, manifestJson);
        } catch (org.synanton.syntology.domain.service.ProjectValidationException ex) {
            throw new AssertionError(ex.diagnostics().toString(), ex);
        }
        validations.validate(projectId, 1);
        ProjectRelease release = releases.createRelease(
                projectId, 1, manifest.get("manifest_digest").asText());
        return new Target(release.releaseId(), release.manifestDigest(), ontologyId,
                ontologyReleaseId, "sha256:" + ontologyReleaseDigestRaw);
    }

    private static void actor(String tenantId, String actorId) {
        TenantContext.clear();
        TenantContext.set(new SubjectAssertion(actorId, 1, List.of(), tenantId,
                Instant.parse("2030-01-01T00:00:00Z")));
    }

    private static ExperimentDefinitionLoader.LoadedExperiment loadDefinition() {
        Path root = repoRoot();
        return ExperimentDefinitionLoader.load(root,
                root.resolve("evaluation/experiment-factory/synthetic-ingestion-v1/experiment-v1.json"));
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

    private static SynfluxProperties synfluxProperties() {
        return new SynfluxProperties(
                new SynfluxProperties.Ingest(1, 1000,
                        new SynfluxProperties.Ingest.Chunk("semantic-benchmark", 400, 50)),
                new SynfluxProperties.Pipeline(false, false, false),
                new SynfluxProperties.Enrichment("http://x", "m", 1),
                new SynfluxProperties.Embedding("http://x", "m", 16),
                new SynfluxProperties.Annotation("http://x", "rule-engine", "1.0"),
                new SynfluxProperties.Kafka(1, 1, 1));
    }

    private record Fixture(UUID contentRefId, UUID versionId) {
    }

    private record Target(
            String projectReleaseId,
            String projectReleaseDigest,
            String ontologyId,
            String ontologyReleaseId,
            String ontologyReleaseDigest
    ) {
    }

    private static final class MutableClock extends Clock {
        private Instant current;

        MutableClock(Instant current) {
            this.current = current;
        }

        void advance(java.time.Duration duration) {
            current = current.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
