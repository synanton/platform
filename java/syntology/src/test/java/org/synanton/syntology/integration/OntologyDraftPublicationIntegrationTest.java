package org.synanton.syntology.integration;

import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.synanton.common.jwt.SubjectAssertion;
import org.synanton.common.tenant.TenantContext;
import org.synanton.syntology.app.SyntologyApplication;
import org.synanton.syntology.app.SyntologyProperties;
import org.synanton.syntology.domain.model.OntologyVersion;
import org.synanton.syntology.domain.model.ontology.OntologyDraftClass;
import org.synanton.syntology.domain.model.ontology.OntologyDraftConstraint;
import org.synanton.syntology.domain.model.ontology.OntologyDraftContent;
import org.synanton.syntology.domain.model.ontology.OntologyDraftProperty;
import org.synanton.syntology.domain.model.ontology.OntologyDraftValidationRun;
import org.synanton.syntology.domain.port.out.MetadataRepository;
import org.synanton.syntology.domain.port.out.OntologyAdapter;
import org.synanton.syntology.domain.service.OntologyDigest;
import org.synanton.syntology.domain.service.OntologyDraftService;
import org.synanton.syntology.domain.service.OntologyDraftValidationService;
import org.synanton.syntology.domain.service.OntologyDraftValidationWorker;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = SyntologyApplication.class, properties = {
        "syntology.auth.enabled=true"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OntologyDraftPublicationIntegrationTest {
    private static final String JWT_SECRET = "dev-secret-at-least-32-bytes-long!!";
    private static final String ACTOR = "actor:publisher";

    @Autowired
    private OntologyDraftService draftService;
    @Autowired
    private OntologyDraftValidationService validationService;
    @Autowired
    private OntologyDraftValidationWorker worker;
    @Autowired
    private org.synanton.syntology.domain.service.OntologyDraftPublicationService publicationService;
    @Autowired
    private SyntologyProperties properties;
    @Autowired
    private MetadataRepository metadataRepository;
    @Autowired
    private OntologyAdapter ontologyAdapter;
    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void clearPublications() {
        jdbcTemplate.update("DELETE FROM syntology.ontology_draft_publications");
        jdbcTemplate.update("DELETE FROM syntology.ontology_draft_validation_runs");
    }

    @AfterEach
    void clearContext() {
        TenantContext.clear();
    }

    @Test
    void publishesValidatedSnapshotIdempotentlyAndExportsCanonicalSnapshot() throws Exception {
        String tenant = uniqueTenant();
        String ontologyId = "ontology:publish-" + UUID.randomUUID();
        String version = "v-" + UUID.randomUUID().toString().substring(0, 8);
        actor(tenant, ACTOR);
        draftService.createOntologyDraft(ontologyId, validContent("Publishable", "Thing"));
        OntologyDraftValidationRun run = validationService.submit(ontologyId, 1);
        assertThat(worker.processNext()).isTrue();
        actor(tenant, ACTOR);
        OntologyDraftValidationRun succeeded = validationService.getRun(
                ontologyId, run.validationRunId());
        assertThat(succeeded.resultDigest()).isNotBlank();
        String token = token(tenant, ACTOR);
        String publishBody = """
                {"draftRevision":1,"validationRunId":"%s","version":"%s"}
                """.formatted(run.validationRunId(), version);

        MvcResult published = mockMvc.perform(post(
                                "/api/v1/ontologies/{ontologyId}/draft/publications", ontologyId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(publishBody))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location",
                        org.hamcrest.Matchers.containsString("/api/v1/ontologies/" + ontologyId
                                + "/releases/")))
                .andExpect(jsonPath("$.releaseId").isNotEmpty())
                .andExpect(jsonPath("$.ontologyId").value(ontologyId))
                .andExpect(jsonPath("$.version").value(version))
                .andExpect(jsonPath("$.status").value("PUBLISHED"))
                .andExpect(jsonPath("$.releaseDigest")
                        .value(org.hamcrest.Matchers.matchesPattern("^[0-9a-f]{64}$")))
                .andExpect(jsonPath("$.contentDigest").value(succeeded.contentDigest()))
                .andExpect(jsonPath("$.draftRevision").value(1))
                .andExpect(jsonPath("$.validationRunId").value(run.validationRunId()))
                .andExpect(jsonPath("$.validationResultDigest").value(succeeded.resultDigest()))
                .andExpect(jsonPath("$.publishedBy").value(ACTOR))
                .andExpect(jsonPath("$.exportFormats[0]").value("json"))
                .andReturn();
        String releaseId = JsonPath.read(
                published.getResponse().getContentAsString(), "$.releaseId");
        String releaseDigest = JsonPath.read(
                published.getResponse().getContentAsString(), "$.releaseDigest");

        mockMvc.perform(post("/api/v1/ontologies/{ontologyId}/draft/publications", ontologyId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(publishBody))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.releaseId").value(releaseId))
                .andExpect(jsonPath("$.releaseDigest").value(releaseDigest));

        OntologyVersion stored = metadataRepository.findByReleaseId(tenant, releaseId)
                .orElseThrow();
        assertThat(stored.status()).isEqualTo("PUBLISHED");
        assertThat(stored.releaseDigest()).isEqualTo(releaseDigest);
        assertThat(stored.ontologyId()).isEqualTo(ontologyId);
        assertThat(releaseDigest).isNotEqualTo(succeeded.contentDigest().substring(7));
        assertThat(metadataRepository.findActive(tenant, ontologyId)).isEmpty();
        assertThat(ontologyAdapter.loadOntology(tenant, version).nodes()).isNotEmpty();

        mockMvc.perform(get("/api/v1/ontologies/{ontologyId}/releases", ontologyId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].releaseId").value(releaseId))
                .andExpect(jsonPath("$[0].status").value("PUBLISHED"))
                .andExpect(jsonPath("$[0].validationRunId").value(run.validationRunId()));
        mockMvc.perform(get("/api/v1/ontologies/{ontologyId}/releases/{releaseId}",
                                ontologyId, releaseId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.releaseId").value(releaseId))
                .andExpect(jsonPath("$.releaseDigest").value(releaseDigest));

        MvcResult export = mockMvc.perform(get(
                                "/api/v1/ontologies/{ontologyId}/releases/{releaseId}/export",
                                ontologyId, releaseId)
                        .param("format", "json")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string("Content-Disposition",
                        org.hamcrest.Matchers.containsString("attachment; filename=\"")))
                .andExpect(header().string("X-Synanton-Release-Id", releaseId))
                .andExpect(header().string("X-Synanton-Release-Digest", releaseDigest))
                .andExpect(header().string("X-Synanton-Content-Digest", succeeded.contentDigest()))
                .andReturn();
        byte[] exported = export.getResponse().getContentAsByteArray();
        assertThat("sha256:" + OntologyDigest.sha256(exported)).isEqualTo(succeeded.contentDigest());
        assertThat(OntologyDigest.releaseDigest(
                "ontology-draft-json-v1", Map.of("snapshot", exported))).isEqualTo(releaseDigest);
        String exportedJson = new String(exported, StandardCharsets.UTF_8);
        assertThat(exportedJson)
                .contains("\"ontologyId\":\"" + ontologyId + "\"")
                .contains("\"draftRevision\":1")
                .contains("\"name\":\"Publishable\"")
                .contains("\"uri\":\"urn:publication:Thing\"");
        mockMvc.perform(get("/api/v1/ontologies/{ontologyId}/releases/{releaseId}/export",
                                ontologyId, releaseId)
                        .param("format", "turtle")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_EXPORT_FORMAT"));
    }

    @Test
    void rejectsUnvalidatedStaleAndVersionConflictingPublicationsWithoutPartialState()
            throws Exception {
        String tenant = uniqueTenant();
        String ontologyId = "ontology:publication-guard-" + UUID.randomUUID();
        String version = "v-" + UUID.randomUUID().toString().substring(0, 8);
        actor(tenant, ACTOR);
        draftService.createOntologyDraft(ontologyId, validContent("Guarded", "Thing"));
        OntologyDraftValidationRun run = validationService.submit(ontologyId, 1);
        String token = token(tenant, ACTOR);

        mockMvc.perform(post("/api/v1/ontologies/{ontologyId}/draft/publications", ontologyId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"draftRevision":1,"validationRunId":"%s","version":"%s"}
                                """.formatted(run.validationRunId(), version)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ONTOLOGY_DRAFT_VALIDATION_REQUIRED"));

        assertThat(worker.processNext()).isTrue();
        actor(tenant, ACTOR);
        draftService.updateDraft(ontologyId, 1, validContent("Guarded Revision Two", "ThingTwo"));
        mockMvc.perform(post("/api/v1/ontologies/{ontologyId}/draft/publications", ontologyId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"draftRevision":1,"validationRunId":"%s","version":"%s"}
                                """.formatted(run.validationRunId(), version)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RESOURCE_CONFLICT"));
        assertThat(metadataRepository.findByVersion(tenant, version)).isEmpty();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM syntology.ontology_draft_publications WHERE tenant_id = ?",
                Integer.class, tenant)).isZero();

        actor(tenant, ACTOR);
        draftService.updateDraft(ontologyId, 2, validContent("Other Snapshot", "OtherThing"));
        OntologyDraftValidationRun run2 = validationService.submit(ontologyId, 3);
        assertThat(worker.processNext()).isTrue();
        actor(tenant, ACTOR);
        String otherOntology = "ontology:pub-conflict-" + UUID.randomUUID();
        draftService.createOntologyDraft(otherOntology, validContent("Other Ontology", "OtherThing"));
        OntologyDraftValidationRun otherRun = validationService.submit(otherOntology, 1);
        assertThat(worker.processNext()).isTrue();
        mockMvc.perform(post("/api/v1/ontologies/{ontologyId}/draft/publications", otherOntology)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"draftRevision":1,"validationRunId":"%s","version":"%s"}
                                """.formatted(otherRun.validationRunId(), version)))
                .andExpect(status().isCreated());
        OntologyVersion first = metadataRepository.findByVersion(tenant, version).orElseThrow();
        mockMvc.perform(post("/api/v1/ontologies/{ontologyId}/draft/publications", ontologyId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"draftRevision":3,"validationRunId":"%s","version":"%s"}
                                """.formatted(run2.validationRunId(), version)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ONTOLOGY_RELEASE_VERSION_CONFLICT"));
        assertThat(metadataRepository.findByVersion(tenant, version)).contains(first);
    }

    @Test
    void enforcesTenantOwnerAndExportAuthorization() throws Exception {
        String tenant = uniqueTenant();
        String otherTenant = uniqueTenant();
        String ontologyId = "ontology:publication-auth-" + UUID.randomUUID();
        String version = "v-" + UUID.randomUUID().toString().substring(0, 8);
        actor(tenant, ACTOR);
        draftService.createOntologyDraft(ontologyId, validContent("Private Publication", "Thing"));
        OntologyDraftValidationRun run = validationService.submit(ontologyId, 1);
        assertThat(worker.processNext()).isTrue();
        String publishBody = """
                {"draftRevision":1,"validationRunId":"%s","version":"%s"}
                """.formatted(run.validationRunId(), version);
        MvcResult published = mockMvc.perform(post(
                                "/api/v1/ontologies/{ontologyId}/draft/publications", ontologyId)
                        .header("Authorization", "Bearer " + token(tenant, ACTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(publishBody))
                .andExpect(status().isCreated())
                .andReturn();
        String releaseId = JsonPath.read(
                published.getResponse().getContentAsString(), "$.releaseId");

        mockMvc.perform(post("/api/v1/ontologies/{ontologyId}/draft/publications", ontologyId)
                        .header("Authorization", "Bearer " + token(tenant, "actor:other"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(publishBody))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/ontologies/{ontologyId}/draft/publications", ontologyId)
                        .header("Authorization", "Bearer " + token(otherTenant, ACTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(publishBody))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/ontologies/{ontologyId}/draft/publications", ontologyId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(publishBody))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/v1/ontologies/{ontologyId}/releases/{releaseId}",
                                ontologyId, releaseId)
                        .header("Authorization", "Bearer " + token(otherTenant, ACTOR)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/ontologies/{ontologyId}/releases", ontologyId)
                        .header("Authorization", "Bearer " + token(otherTenant, ACTOR)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/ontologies/{ontologyId}/releases/{releaseId}/export",
                                ontologyId, releaseId)
                        .header("Authorization", "Bearer " + token(otherTenant, ACTOR)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/ontologies/{ontologyId}/releases/{releaseId}/export",
                                ontologyId, releaseId)
                        .header("Authorization", "Bearer " + token(tenant, "actor:other")))
                .andExpect(status().isOk());
    }

    @Test
    void publishingDoesNotChangeExistingActiveReleaseOrReleaseIdentity() throws Exception {
        String tenant = uniqueTenant();
        String ontologyId = "ontology:publication-legacy-" + UUID.randomUUID();
        String version = "v-" + UUID.randomUUID().toString().substring(0, 8);
        UUID legacyId = UUID.randomUUID();
        String legacyReleaseId = legacyId.toString();
        String legacyDigest = "a".repeat(64);
        OntologyVersion legacy = new OntologyVersion(
                legacyId, tenant, "legacy-" + version, "Legacy", "Legacy release",
                "/graph/" + tenant + "/legacy-" + version, "ACTIVE", Instant.now(),
                legacyReleaseId, legacyDigest, ontologyId);
        metadataRepository.insert(legacy);
        actor(tenant, ACTOR);
        draftService.createDraftForExisting(ontologyId, validContent("New Release", "Thing"));
        OntologyDraftValidationRun run = validationService.submit(ontologyId, 1);
        assertThat(worker.processNext()).isTrue();
        mockMvc.perform(post("/api/v1/ontologies/{ontologyId}/draft/publications", ontologyId)
                        .header("Authorization", "Bearer " + token(tenant, ACTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"draftRevision":1,"validationRunId":"%s","version":"%s"}
                                """.formatted(run.validationRunId(), version)))
                .andExpect(status().isCreated());
        OntologyVersion active = metadataRepository.findActive(tenant, ontologyId).orElseThrow();
        assertThat(active.releaseId()).isEqualTo(legacyReleaseId);
        assertThat(active.releaseDigest()).isEqualTo(legacyDigest);
        assertThat(active.version()).isEqualTo(legacy.version());
        OntologyVersion legacyStored = metadataRepository.findByReleaseId(
                tenant, legacyReleaseId).orElseThrow();
        assertThat(legacyStored.version()).isEqualTo(legacy.version());
        assertThat(legacyStored.status()).isEqualTo("ACTIVE");
        assertThat(legacyStored.releaseDigest()).isEqualTo(legacyDigest);
        assertThat(metadataRepository.findByVersion(tenant, version).orElseThrow().status())
                .isEqualTo("PUBLISHED");
    }

    @Test
    void artifactWriteFailureRollsBackMetadataAndCleansAttemptedDirectory() throws Exception {
        String tenant = uniqueTenant();
        String ontologyId = "ontology:pub-write-fail-" + UUID.randomUUID();
        String version = "v-" + UUID.randomUUID().toString().substring(0, 8);
        actor(tenant, ACTOR);
        draftService.createOntologyDraft(ontologyId, validContent("Write Failure", "Thing"));
        OntologyDraftValidationRun run = validationService.submit(ontologyId, 1);
        assertThat(worker.processNext()).isTrue();
        Path blocked = Path.of(properties.storage().jena().path()).resolve(tenant).resolve(version);
        Files.createDirectories(blocked.getParent());
        Files.writeString(blocked, "blocking file", StandardCharsets.UTF_8);
        mockMvc.perform(post("/api/v1/ontologies/{ontologyId}/draft/publications", ontologyId)
                        .header("Authorization", "Bearer " + token(tenant, ACTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"draftRevision":1,"validationRunId":"%s","version":"%s"}
                                """.formatted(run.validationRunId(), version)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("ONTOLOGY_RELEASE_ARTIFACTS_UNAVAILABLE"));
        assertThat(metadataRepository.findByVersion(tenant, version)).isEmpty();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM syntology.ontology_draft_publications WHERE tenant_id = ?",
                Integer.class, tenant)).isZero();
        assertThat(Files.exists(blocked)).isFalse();
    }

    @Test
    void concurrentPublicationReplaysOneImmutableReleaseAndArtifacts() throws Exception {
        String tenant = uniqueTenant();
        String ontologyId = "ontology:pub-concurrent-" + UUID.randomUUID();
        String version = "v-" + UUID.randomUUID().toString().substring(0, 8);
        actor(tenant, ACTOR);
        draftService.createOntologyDraft(ontologyId, validContent("Concurrent Publication", "Thing"));
        OntologyDraftValidationRun run = validationService.submit(ontologyId, 1);
        assertThat(worker.processNext()).isTrue();
        java.util.concurrent.ExecutorService executor =
                java.util.concurrent.Executors.newFixedThreadPool(2);
        java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
        try {
            List<java.util.concurrent.Future<String>> attempts = List.of(
                    executor.submit(() -> publishConcurrently(
                            tenant, ontologyId, run.validationRunId(), version, start)),
                    executor.submit(() -> publishConcurrently(
                            tenant, ontologyId, run.validationRunId(), version, start)));
            start.countDown();
            String idA = attempts.get(0).get();
            String idB = attempts.get(1).get();
            assertThat(idA).isEqualTo(idB);
        } finally {
            executor.shutdownNow();
        }
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM syntology.ontology_draft_publications "
                        + "WHERE tenant_id = ? AND version = ?",
                Integer.class, tenant, version)).isEqualTo(1);
        assertThat(metadataRepository.findAll(tenant).stream()
                .filter(value -> version.equals(value.version())).count()).isEqualTo(1);
        assertThat(ontologyAdapter.versionExists(tenant, version)).isTrue();
    }

    @Test
    void orphanedArtifactsFromInterruptedPublicationAreReplacedOnRetry() throws Exception {
        String tenant = uniqueTenant();
        String ontologyId = "ontology:pub-orphan-" + UUID.randomUUID();
        String version = "v-" + UUID.randomUUID().toString().substring(0, 8);
        actor(tenant, ACTOR);
        draftService.createOntologyDraft(ontologyId, validContent("Orphan Recovery", "Thing"));
        OntologyDraftValidationRun run = validationService.submit(ontologyId, 1);
        assertThat(worker.processNext()).isTrue();
        ontologyAdapter.persistTurtle(tenant, version,
                "@prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .\n"
                        .getBytes(StandardCharsets.UTF_8));
        ontologyAdapter.persistShapes(tenant, version, "stale orphan".getBytes(StandardCharsets.UTF_8));
        ontologyAdapter.persistSchemaIr(tenant, version, "stale orphan".getBytes(StandardCharsets.UTF_8));
        assertThat(metadataRepository.findByVersion(tenant, version)).isEmpty();

        mockMvc.perform(post("/api/v1/ontologies/{ontologyId}/draft/publications", ontologyId)
                        .header("Authorization", "Bearer " + token(tenant, ACTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"draftRevision":1,"validationRunId":"%s","version":"%s"}
                                """.formatted(run.validationRunId(), version)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PUBLISHED"));
        assertThat(metadataRepository.findByVersion(tenant, version)).isPresent();
        assertThat(new String(ontologyAdapter.loadShapes(tenant, version).orElseThrow(),
                StandardCharsets.UTF_8)).contains("NodeShape");
    }

    @Test
    void exportRejectsTamperedStoredSnapshotEvidence() throws Exception {
        String tenant = uniqueTenant();
        String ontologyId = "ontology:pub-export-guard-" + UUID.randomUUID();
        String version = "v-" + UUID.randomUUID().toString().substring(0, 8);
        actor(tenant, ACTOR);
        draftService.createOntologyDraft(ontologyId, validContent("Export Guard", "Thing"));
        OntologyDraftValidationRun run = validationService.submit(ontologyId, 1);
        assertThat(worker.processNext()).isTrue();
        MvcResult published = mockMvc.perform(post(
                                "/api/v1/ontologies/{ontologyId}/draft/publications", ontologyId)
                        .header("Authorization", "Bearer " + token(tenant, ACTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"draftRevision":1,"validationRunId":"%s","version":"%s"}
                                """.formatted(run.validationRunId(), version)))
                .andExpect(status().isCreated())
                .andReturn();
        String releaseId = JsonPath.read(
                published.getResponse().getContentAsString(), "$.releaseId");
        String releaseDigest = JsonPath.read(
                published.getResponse().getContentAsString(), "$.releaseDigest");
        jdbcTemplate.update(
                "UPDATE syntology.ontology_draft_publications SET snapshot_json = ? "
                        + "WHERE tenant_id = ? AND release_id = ?",
                "{\"ontologyId\":\"tampered\"}", tenant, releaseId);
        mockMvc.perform(get("/api/v1/ontologies/{ontologyId}/releases/{releaseId}/export",
                                ontologyId, releaseId)
                        .header("Authorization", "Bearer " + token(tenant, ACTOR)))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("ONTOLOGY_RELEASE_EVIDENCE_INVALID"))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString(releaseDigest))));
    }

    @Test
    void sameSnapshotDifferentVersionFailsWithoutChangingExistingRelease() throws Exception {
        String tenant = uniqueTenant();
        String ontologyId = "ontology:pub-identity-" + UUID.randomUUID();
        String version = "v-" + UUID.randomUUID().toString().substring(0, 8);
        String otherVersion = "v-" + UUID.randomUUID().toString().substring(0, 8);
        actor(tenant, ACTOR);
        draftService.createOntologyDraft(ontologyId, validContent("Identity Guard", "Thing"));
        OntologyDraftValidationRun run = validationService.submit(ontologyId, 1);
        assertThat(worker.processNext()).isTrue();
        String token = token(tenant, ACTOR);
        MvcResult first = mockMvc.perform(post(
                                "/api/v1/ontologies/{ontologyId}/draft/publications", ontologyId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"draftRevision":1,"validationRunId":"%s","version":"%s"}
                                """.formatted(run.validationRunId(), version)))
                .andExpect(status().isCreated())
                .andReturn();
        String releaseId = JsonPath.read(first.getResponse().getContentAsString(), "$.releaseId");
        mockMvc.perform(post("/api/v1/ontologies/{ontologyId}/draft/publications", ontologyId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"draftRevision":1,"validationRunId":"%s","version":"%s"}
                                """.formatted(run.validationRunId(), otherVersion)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ONTOLOGY_RELEASE_IDENTITY_CONFLICT"));
        assertThat(metadataRepository.findByReleaseId(tenant, releaseId)).isPresent();
        assertThat(metadataRepository.findByVersion(tenant, otherVersion)).isEmpty();
    }

    private String publishConcurrently(
            String tenant, String ontologyId, String validationRunId, String version,
            java.util.concurrent.CountDownLatch start) {
        actor(tenant, ACTOR);
        try {
            start.await();
            return publicationService.publishDraft(
                    ontologyId, 1L, validationRunId, version, null, null).releaseId();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        } finally {
            TenantContext.clear();
        }
    }

    private static OntologyDraftContent validContent(String name, String className) {
        return new OntologyDraftContent(
                name, "description", List.of("urn:publication:namespace:"),
                List.of(new OntologyDraftClass("urn:publication:Thing", className,
                                List.of("Alias"), List.of(), Map.of("note", "value")),
                        new OntologyDraftClass("urn:publication:Time", "Time",
                                List.of(), List.of(), Map.of())),
                List.of(new OntologyDraftProperty(
                        "urn:publication:testedEvery", "tested every", List.of(),
                        "urn:publication:Thing", "urn:publication:Time", Map.of(),
                        List.of(
                                new OntologyDraftConstraint("datatype", "string"),
                                new OntologyDraftConstraint("minCount", "0"),
                                new OntologyDraftConstraint("maxCount", "1"),
                                new OntologyDraftConstraint("allowedValue", "every fifth cycle")))));
    }

    private static void actor(String tenantId, String actorId) {
        TenantContext.clear();
        TenantContext.set(new SubjectAssertion(actorId, 1, List.of(), tenantId,
                Instant.parse("2030-01-01T00:00:00Z")));
    }

    private static String token(String tenantId, String actorId) {
        try {
            JWTClaimsSet claims = new JWTClaimsSet.Builder()
                    .subject(actorId)
                    .claim("tenant_id", tenantId)
                    .claim("uid", 1)
                    .expirationTime(java.util.Date.from(Instant.parse("2030-01-01T00:00:00Z")))
                    .build();
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
            jwt.sign(new MACSigner(JWT_SECRET.getBytes(StandardCharsets.UTF_8)));
            return jwt.serialize();
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }
    }

    private static String uniqueTenant() {
        return "ontology-publication-" + UUID.randomUUID();
    }
}
