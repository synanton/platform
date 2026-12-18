package org.synanton.syntology.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.synanton.common.jwt.SubjectAssertion;
import org.synanton.common.tenant.TenantContext;
import org.synanton.syntology.app.SyntologyApplication;
import org.synanton.syntology.domain.model.project.ProjectArtifact;
import org.synanton.syntology.domain.model.project.ProjectManifest;
import org.synanton.syntology.domain.model.project.ProjectRelease;
import org.synanton.syntology.domain.model.project.ProjectRevision;
import org.synanton.syntology.domain.model.project.ProjectValidationRun;
import org.synanton.syntology.domain.port.out.ProjectRepository;
import org.synanton.syntology.domain.service.ProjectConflictException;
import org.synanton.syntology.domain.service.ProjectManifestValidator;
import org.synanton.syntology.domain.service.ProjectReleaseService;
import org.synanton.syntology.domain.service.ProjectService;
import org.synanton.syntology.domain.service.ProjectValidationService;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(
        classes = SyntologyApplication.class,
        properties = "spring.datasource.driver-class-name=org.postgresql.Driver")
@ActiveProfiles("test")
@Testcontainers
@Timeout(600)
class ProjectPostgresLifecycleIntegrationTest {
    static {
        System.setProperty("api.version", "1.40");
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String TENANT = "tenant-postgres";
    private static final String ACTOR = "actor:owner";
    private static final String RUN_ID = UUID.randomUUID().toString();
    private static final byte[] CONTENT = "{\"terms\":[]}".getBytes(StandardCharsets.UTF_8);

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withLabels(Map.of("ogce.dev", "true", "ogce.run", RUN_ID));

    @Autowired
    private ProjectService projectService;
    @Autowired
    private ProjectManifestValidator manifestValidator;
    @Autowired
    private ProjectRepository projectRepository;
    @Autowired
    private ProjectValidationService validationService;
    @Autowired
    private ProjectReleaseService releaseService;

    @DynamicPropertySource
    static void postgresProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.url", POSTGRES::getJdbcUrl);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
        registry.add("spring.flyway.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.locations", () -> "classpath:db/syntology-migration");
    }

    @AfterEach
    void clearContext() {
        TenantContext.clear();
    }

    @Test
    void postgres_differentSnapshotsCompetingForOneHead_persistsExactlyOneRevision() throws Exception {
        String projectId = "project:" + UUID.randomUUID();
        actor();
        projectService.createProject(projectId);
        ProjectArtifact artifact = projectService.createArtifact(
                projectId, "vocabulary:policy-terms", ProjectManifest.ArtifactKind.CONTROLLED_VOCABULARY,
                4, "application/json", "vocabulary-profile-v1", "provenance:vocabulary:4", CONTENT);
        String first = manifestJson(projectId, artifact, "profile-a");
        String second = manifestJson(projectId, artifact, "profile-b");
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<String>> attempts = List.of(
                    executor.submit(() -> createRevision(projectId, first, start)),
                    executor.submit(() -> createRevision(projectId, second, start)));
            start.countDown();
            assertThat(attempts.get(0).get()).isIn("created", "conflict");
            assertThat(attempts.get(1).get()).isIn("created", "conflict");
            assertThat(List.of(attempts.get(0).get(), attempts.get(1).get()))
                    .containsExactlyInAnyOrder("created", "conflict");
            assertThat(projectRepository.findProject(TENANT, projectId).orElseThrow().currentRevision()).isEqualTo(1);
            assertThat(projectRepository.listRevisions(TENANT, projectId))
                    .singleElement()
                    .extracting(ProjectRevision::projectRevision)
                    .isEqualTo(1L);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void postgres_concurrentIdenticalValidationReplay_returnsSameImmutableRun() throws Exception {
        String projectId = "project:" + UUID.randomUUID();
        actor();
        projectService.createProject(projectId);
        ProjectArtifact artifact = projectService.createArtifact(
                projectId, "vocabulary:policy-terms", ProjectManifest.ArtifactKind.CONTROLLED_VOCABULARY,
                4, "application/json", "vocabulary-profile-v1", "provenance:vocabulary:4", CONTENT);
        projectService.createRevision(projectId, 0, manifestJson(projectId, artifact, "profile-a"));
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<ProjectValidationRun>> attempts = List.of(
                    executor.submit(() -> validateConcurrently(projectId, 1, start)),
                    executor.submit(() -> validateConcurrently(projectId, 1, start)));
            start.countDown();
            ProjectValidationRun firstRun = attempts.get(0).get();
            ProjectValidationRun secondRun = attempts.get(1).get();
            assertThat(secondRun).isEqualTo(firstRun);
            assertThat(projectRepository.listValidationRuns(TENANT, projectId, 1))
                    .singleElement()
                    .isEqualTo(firstRun);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void postgres_concurrentDistinctSnapshots_keepSeparateValidationEvidence() throws Exception {
        String projectId = "project:" + UUID.randomUUID();
        actor();
        projectService.createProject(projectId);
        ProjectArtifact artifact = projectService.createArtifact(
                projectId, "vocabulary:policy-terms", ProjectManifest.ArtifactKind.CONTROLLED_VOCABULARY,
                4, "application/json", "vocabulary-profile-v1", "provenance:vocabulary:4", CONTENT);
        projectService.createRevision(projectId, 0, manifestJson(projectId, artifact, "profile-a", 1));
        projectService.createRevision(projectId, 1, manifestJson(projectId, artifact, "profile-b", 2));
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<ProjectValidationRun>> attempts = List.of(
                    executor.submit(() -> validateConcurrently(projectId, 1, start)),
                    executor.submit(() -> validateConcurrently(projectId, 2, start)));
            start.countDown();
            ProjectValidationRun firstRun = attempts.get(0).get();
            ProjectValidationRun secondRun = attempts.get(1).get();
            assertThat(firstRun.validationRunId()).isNotEqualTo(secondRun.validationRunId());
            assertThat(projectRepository.listValidationRuns(TENANT, projectId, 1))
                    .singleElement()
                    .isEqualTo(firstRun);
            assertThat(projectRepository.listValidationRuns(TENANT, projectId, 2))
                    .singleElement()
                    .isEqualTo(secondRun);
            actor();
            assertThat(validationService.evaluateEligibility(projectId, 1).eligible()).isTrue();
            assertThat(validationService.evaluateEligibility(projectId, 2).eligible()).isTrue();
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void postgres_concurrentIdenticalReleaseReplay_returnsSameImmutableRelease() throws Exception {
        String projectId = "project:" + UUID.randomUUID();
        actor();
        projectService.createProject(projectId);
        ProjectArtifact artifact = projectService.createArtifact(
                projectId, "vocabulary:policy-terms", ProjectManifest.ArtifactKind.CONTROLLED_VOCABULARY,
                4, "application/json", "vocabulary-profile-v1", "provenance:vocabulary:4", CONTENT);
        ProjectRevision revision = projectService.createRevision(
                projectId, 0, manifestJson(projectId, artifact, "profile-a"));
        validationService.validate(projectId, 1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<ProjectRelease>> attempts = List.of(
                    executor.submit(() -> releaseConcurrently(projectId, revision.manifestDigest(), start)),
                    executor.submit(() -> releaseConcurrently(projectId, revision.manifestDigest(), start)));
            start.countDown();
            ProjectRelease first = attempts.get(0).get();
            ProjectRelease second = attempts.get(1).get();
            assertThat(second).isEqualTo(first);
            assertThat(releaseService.listReleases(projectId)).containsExactly(first);
        } finally {
            executor.shutdownNow();
        }
    }

    private ProjectRelease releaseConcurrently(
            String projectId, String manifestDigest, CountDownLatch start) throws Exception {
        start.await();
        actor();
        try {
            return releaseService.createRelease(projectId, 1, manifestDigest);
        } finally {
            TenantContext.clear();
        }
    }

    private ProjectValidationRun validateConcurrently(
            String projectId, long revision, CountDownLatch start) throws Exception {
        start.await();
        actor();
        try {
            return validationService.validate(projectId, revision);
        } finally {
            TenantContext.clear();
        }
    }

    private String createRevision(String projectId, String manifest, CountDownLatch start) throws Exception {
        start.await();
        actor();
        try {
            projectService.createRevision(projectId, 0, manifest);
            return "created";
        } catch (ProjectConflictException ex) {
            return "conflict";
        } finally {
            TenantContext.clear();
        }
    }

    private String manifestJson(String projectId, ProjectArtifact artifact, String profile) {
        return manifestJson(projectId, artifact, profile, 1);
    }

    private String manifestJson(String projectId, ProjectArtifact artifact, String profile, long revision) {
        try {
            ObjectNode manifest = (ObjectNode) MAPPER.readTree(fixture());
            manifest.put("project_id", projectId);
            manifest.put("project_revision", revision);
            manifest.put("project_profile", profile);
            ((ObjectNode) manifest.get("provenance")).put("created_by", ACTOR);
            manifest.withArray("artifacts").removeAll();
            ObjectNode artifactNode = manifest.withArray("artifacts").addObject();
            artifactNode.put("artifact_id", artifact.artifactId());
            artifactNode.put("artifact_kind", artifact.artifactKind().wireValue());
            artifactNode.put("artifact_revision", artifact.artifactRevision());
            artifactNode.put("content_digest", artifact.contentDigest());
            artifactNode.put("media_type", artifact.mediaType());
            artifactNode.put("profile_id", artifact.profileId());
            artifactNode.put("provenance_ref", artifact.provenanceRef());
            manifest.withArray("dependencies").removeAll();
            manifest.withArray("validation_refs").removeAll();
            manifest.put("manifest_digest", manifestValidator.generateDigest(
                    TENANT, ACTOR, MAPPER.writeValueAsString(manifest)).computedDigest());
            return MAPPER.writeValueAsString(manifest);
        } catch (java.io.IOException ex) {
            throw new AssertionError(ex);
        }
    }

    private String fixture() {
        try (var input = getClass().getResourceAsStream("/project-manifests/v1/valid-project.json")) {
            if (input == null) {
                throw new IllegalStateException("Missing manifest fixture");
            }
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (java.io.IOException ex) {
            throw new AssertionError(ex);
        }
    }

    private void actor() {
        TenantContext.clear();
        TenantContext.set(new SubjectAssertion(ACTOR, 1, List.of(), TENANT,
                Instant.parse("2030-01-01T00:00:00Z")));
    }
}
