package org.synanton.syntology.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.synanton.common.jwt.SubjectAssertion;
import org.synanton.common.tenant.TenantContext;
import org.synanton.syntology.app.SyntologyApplication;
import org.synanton.syntology.domain.model.OntologyVersion;
import org.synanton.syntology.domain.model.project.ProjectArtifact;
import org.synanton.syntology.domain.model.project.ProjectEligibility;
import org.synanton.syntology.domain.model.project.ProjectManifest;
import org.synanton.syntology.domain.model.project.ProjectManifestValidationResult;
import org.synanton.syntology.domain.model.project.ProjectRelease;
import org.synanton.syntology.domain.model.project.ProjectReleaseModule;
import org.synanton.syntology.domain.model.project.ProjectRevision;
import org.synanton.syntology.domain.model.project.ProjectValidationRun;
import org.synanton.syntology.domain.port.out.MetadataRepository;
import org.synanton.syntology.domain.port.out.ProjectRepository;
import org.synanton.syntology.domain.service.ProjectConflictException;
import org.synanton.syntology.domain.service.ProjectManifestDigest;
import org.synanton.syntology.domain.service.ProjectManifestValidator;
import org.synanton.syntology.domain.service.ProjectNotFoundException;
import org.synanton.syntology.domain.service.ProjectReleaseService;
import org.synanton.syntology.domain.service.ProjectService;
import org.synanton.syntology.domain.service.ProjectValidationException;
import org.synanton.syntology.domain.service.ProjectValidationService;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = SyntologyApplication.class, properties = "syntology.auth.enabled=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProjectLifecycleIntegrationTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String TENANT = "tenant-a";
    private static final String ACTOR = "actor:owner";
    private static final String RELEASE_ID = "release:insurance-core:3.2.0";
    private static final String RELEASE_DIGEST = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
    private static final String JWT_SECRET = "dev-secret-at-least-32-bytes-long!!";
    private static final byte[] CONTENT = "{\"terms\":[]}".getBytes(StandardCharsets.UTF_8);

    @Autowired
    private ProjectService projectService;
    @Autowired
    private ProjectValidationService validationService;
    @Autowired
    private ProjectReleaseService releaseService;
    @Autowired
    private ProjectManifestValidator manifestValidator;
    @Autowired
    private ProjectManifestDigest manifestDigest;
    @Autowired
    private ProjectRepository projectRepository;
    @Autowired
    private MetadataRepository metadataRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private MockMvc mockMvc;

    @AfterEach
    void clearContext() {
        TenantContext.clear();
    }

    @Test
    void exactSnapshotValidation_isImmutableAndNotInheritedByNextRevision() throws Exception {
        actor(TENANT, ACTOR);
        String projectId = newProjectId();
        ProjectArtifact artifact = projectAndArtifact(projectId);
        ProjectRevision first = projectService.createRevision(projectId, 0, manifestJson(projectId, 1, artifact));
        ProjectValidationRun run = validationService.validate(projectId, 1);

        assertThat(run.outcome()).isEqualTo(ProjectValidationRun.SUCCESS);
        assertThat(run.manifestDigest()).isEqualTo(first.manifestDigest());
        assertThat(run.inputFingerprint()).startsWith("sha256:");
        assertThat(validationService.validate(projectId, 1)).isEqualTo(run);
        assertThat(projectRepository.listValidationRuns(TENANT, projectId, 1)).hasSize(1);
        assertThat(validationService.evaluateEligibility(projectId, 1).eligible()).isTrue();

        ObjectNode secondManifest = manifest(projectId, 2, artifact);
        secondManifest.withArray("validation_refs").addObject()
                .put("validation_run_id", run.validationRunId())
                .put("validator_version", run.validatorVersion())
                .put("profile_version", run.profileVersion())
                .put("result_digest", run.resultDigest());
        secondManifest.put("manifest_digest",
                manifestValidator.generateDigest(TENANT, ACTOR, write(secondManifest)).computedDigest());
        try {
            projectService.createRevision(projectId, 1, write(secondManifest));
        } catch (ProjectValidationException ex) {
            throw new AssertionError(ex.diagnostics().toString(), ex);
        }
        ProjectEligibility secondEligibility = validationService.evaluateEligibility(projectId, 2);
        assertThat(secondEligibility.eligible()).isFalse();
        assertThat(secondEligibility.diagnostics())
                .extracting(ProjectManifestValidationResult.Diagnostic::code)
                .containsExactly("validation_required");

        validationService.validate(projectId, 2);
        assertThat(validationService.evaluateEligibility(projectId, 2).eligible()).isTrue();
        assertThat(projectService.getRevision(projectId, 1).manifestJson()).isEqualTo(first.manifestJson());
    }

    @Test
    void validation_failedThenRecovered_createsNewImmutableSuccessEvidence() {
        actor(TENANT, ACTOR);
        String projectId = newProjectId();
        projectService.createProject(projectId);
        ProjectArtifact artifact = projectService.createArtifact(projectId, "ontology:insurance-core",
                ProjectManifest.ArtifactKind.ONTOLOGY_MODULE, 7, "text/turtle", null,
                "provenance:ontology:7", CONTENT);
        metadataRepository.insert(new OntologyVersion(
                UUID.randomUUID(), TENANT, "3.2.0", "Insurance Core", null, "/graph", "DEPRECATED",
                Instant.EPOCH, RELEASE_ID, RELEASE_DIGEST, "insurance-core"));
        projectService.createRevision(projectId, 0, ontologyManifestJson(projectId, artifact, 1));
        jdbcTemplate.update(
                "UPDATE syntology.ontology_versions SET release_digest = ? WHERE tenant_id = ? AND release_id = ?",
                "b".repeat(64), TENANT, RELEASE_ID);
        ProjectValidationRun failed = validationService.validate(projectId, 1);
        assertThat(failed.outcome()).isEqualTo(ProjectValidationRun.FAILED);

        jdbcTemplate.update(
                "UPDATE syntology.ontology_versions SET release_digest = ? WHERE tenant_id = ? AND release_id = ?",
                RELEASE_DIGEST, TENANT, RELEASE_ID);
        ProjectValidationRun recovered = validationService.validate(projectId, 1);

        assertThat(recovered.outcome()).isEqualTo(ProjectValidationRun.SUCCESS);
        assertThat(recovered.validationRunId()).isNotEqualTo(failed.validationRunId());
        assertThat(projectRepository.listValidationRuns(TENANT, projectId, 1)).hasSize(2);
        assertThat(validationService.evaluateEligibility(projectId, 1).eligible()).isTrue();
        assertThat(projectRepository.findValidationRunById(TENANT, failed.validationRunId()))
                .map(ProjectValidationRun::outcome)
                .contains(ProjectValidationRun.FAILED);
    }

    @Test
    void eligibility_oldSuccessDoesNotAuthorizeNewerInvalidSnapshot() {
        actor(TENANT, ACTOR);
        String projectId = newProjectId();
        String releaseId = "release:insurance-core:" + UUID.randomUUID();
        projectService.createProject(projectId);
        ProjectArtifact artifact = projectService.createArtifact(projectId, "ontology:insurance-core",
                ProjectManifest.ArtifactKind.ONTOLOGY_MODULE, 7, "text/turtle", null,
                "provenance:ontology:7", CONTENT);
        metadataRepository.insert(new OntologyVersion(
                UUID.randomUUID(), TENANT, "3.2.0-" + UUID.randomUUID().toString().substring(0, 8),
                "Insurance Core", null, "/graph", "DEPRECATED", Instant.EPOCH, releaseId, RELEASE_DIGEST,
                "insurance-core"));
        ProjectRevision first = projectService.createRevision(
                projectId, 0, ontologyManifestJson(projectId, artifact, 1, releaseId));
        ProjectValidationRun firstRun = validationService.validate(projectId, 1);
        assertThat(firstRun.outcome()).isEqualTo(ProjectValidationRun.SUCCESS);
        assertThat(validationService.evaluateEligibility(projectId, 1).eligible()).isTrue();
        projectService.createRevision(projectId, 1, ontologyManifestJson(projectId, artifact, 2, releaseId));

        jdbcTemplate.update(
                "UPDATE syntology.ontology_versions SET release_digest = ? WHERE tenant_id = ? AND release_id = ?",
                "b".repeat(64), TENANT, releaseId);
        ProjectEligibility newer = validationService.evaluateEligibility(projectId, 2);
        assertThat(newer.eligible()).isFalse();
        assertThat(newer.diagnostics())
                .extracting(ProjectManifestValidationResult.Diagnostic::code)
                .contains("ontology_release_digest_mismatch");
        assertThat(projectRepository.findValidationRunById(TENANT, firstRun.validationRunId()))
                .map(ProjectValidationRun::outcome)
                .contains(ProjectValidationRun.SUCCESS);
        assertThat(projectService.getRevision(projectId, 1).manifestDigest()).isEqualTo(first.manifestDigest());

        jdbcTemplate.update(
                "UPDATE syntology.ontology_versions SET release_digest = ? WHERE tenant_id = ? AND release_id = ?",
                RELEASE_DIGEST, TENANT, releaseId);
        ProjectEligibility newerWithoutRun = validationService.evaluateEligibility(projectId, 2);
        assertThat(newerWithoutRun.eligible()).isFalse();
        assertThat(newerWithoutRun.diagnostics())
                .extracting(ProjectManifestValidationResult.Diagnostic::code)
                .containsExactly("validation_required");
        assertThat(validationService.evaluateEligibility(projectId, 1).eligible()).isTrue();
        validationService.validate(projectId, 2);
        assertThat(validationService.evaluateEligibility(projectId, 2).eligible()).isTrue();
    }

    @Test
    void artifactSubstitution_storedBytesDifferingFromDescriptor_rejected() {
        actor(TENANT, ACTOR);
        String projectId = newProjectId();
        ProjectArtifact artifact = projectAndArtifact(projectId);
        jdbcTemplate.update(
                "UPDATE syntology.project_artifacts SET content = ? WHERE tenant_id = ? AND project_id = ? "
                        + "AND artifact_id = ? AND artifact_revision = ?",
                "substituted".getBytes(StandardCharsets.UTF_8), TENANT, projectId,
                artifact.artifactId(), artifact.artifactRevision());

        assertThatThrownBy(() -> projectService.createRevision(
                projectId, 0, manifestJson(projectId, 1, artifact)))
                .isInstanceOf(ProjectValidationException.class)
                .satisfies(error -> assertThat(((ProjectValidationException) error).diagnostics())
                        .extracting(ProjectManifestValidationResult.Diagnostic::code)
                        .containsExactly("artifact_digest_mismatch"));
        assertThat(projectRepository.findProject(TENANT, projectId).orElseThrow().currentRevision()).isZero();
        assertThat(projectRepository.listRevisions(TENANT, projectId)).isEmpty();
    }

    @Test
    void authorizedReplay_otherOwnerAndTenant_cannotRecoverExistingResources() {
        actor(TENANT, ACTOR);
        String projectId = newProjectId();
        ProjectArtifact artifact = projectAndArtifact(projectId);
        projectService.createRevision(projectId, 0, manifestJson(projectId, 1, artifact));
        ProjectValidationRun run = validationService.validate(projectId, 1);
        String manifest = manifestJson(projectId, 1, artifact);

        actor(TENANT, "actor:other");
        assertThatThrownBy(() -> projectService.createProject(projectId))
                .isInstanceOf(ProjectNotFoundException.class);
        assertThatThrownBy(() -> projectService.createArtifact(projectId, artifact.artifactId(),
                artifact.artifactKind(), artifact.artifactRevision(), artifact.mediaType(), artifact.profileId(),
                artifact.provenanceRef(), CONTENT)).isInstanceOf(ProjectNotFoundException.class);
        assertThatThrownBy(() -> projectService.createRevision(projectId, 0, manifest))
                .isInstanceOf(ProjectNotFoundException.class);
        assertThatThrownBy(() -> validationService.validate(projectId, 1))
                .isInstanceOf(ProjectNotFoundException.class);
        assertThatThrownBy(() -> validationService.evaluateEligibility(projectId, 1))
                .isInstanceOf(ProjectNotFoundException.class);

        actor("tenant-b", ACTOR);
        assertThatThrownBy(() -> projectService.createArtifact(projectId, artifact.artifactId(),
                artifact.artifactKind(), artifact.artifactRevision(), artifact.mediaType(), artifact.profileId(),
                artifact.provenanceRef(), CONTENT)).isInstanceOf(ProjectNotFoundException.class);
        assertThatThrownBy(() -> projectService.createRevision(projectId, 0, manifest))
                .isInstanceOf(ProjectNotFoundException.class);
        assertThatThrownBy(() -> validationService.validate(projectId, 1))
                .isInstanceOf(ProjectNotFoundException.class);
        assertThatThrownBy(() -> projectService.getProject(projectId))
                .isInstanceOf(ProjectNotFoundException.class);

        assertThat(projectRepository.findProject(TENANT, projectId)).isPresent();
        assertThat(projectRepository.findValidationRunById(TENANT, run.validationRunId())).isPresent();
    }

    @Test
    void projectRelease_requiresEligibility_isIdempotentAndDoesNotChangeActiveOntology() {
        actor(TENANT, ACTOR);
        String projectId = newProjectId();
        ProjectArtifact artifact = projectAndArtifact(projectId);
        ProjectRevision revision = projectService.createRevision(
                projectId, 0, manifestJson(projectId, 1, artifact));
        int activeBefore = metadataRepository.findAll("demo").size();

        assertThatThrownBy(() -> releaseService.createRelease(projectId, 1, revision.manifestDigest()))
                .isInstanceOf(ProjectValidationException.class);
        assertThat(releaseService.listReleases(projectId)).isEmpty();

        ProjectValidationRun run = validationService.validate(projectId, 1);
        ProjectRelease release = releaseService.createRelease(projectId, 1, revision.manifestDigest());
        ProjectRelease replay = releaseService.createRelease(projectId, 1, revision.manifestDigest());

        assertThat(release.releaseId()).isNotBlank();
        assertThat(release.projectId()).isEqualTo(projectId);
        assertThat(release.projectRevision()).isEqualTo(1);
        assertThat(release.manifestDigest()).isEqualTo(revision.manifestDigest());
        assertThat(release.validationRunId()).isEqualTo(run.validationRunId());
        assertThat(replay).isEqualTo(release);
        assertThat(releaseService.getRelease(projectId, release.releaseId())).isEqualTo(release);
        assertThat(releaseService.listReleases(projectId)).containsExactly(release);
        assertThat(metadataRepository.findAll("demo")).hasSize(activeBefore);
    }

    @Test
    void projectRelease_newerDraftRejectsFirstPublicationOfStaleRevision() {
        actor(TENANT, ACTOR);
        String projectId = newProjectId();
        ProjectArtifact artifact = projectAndArtifact(projectId);
        ProjectRevision first = projectService.createRevision(projectId, 0, manifestJson(projectId, 1, artifact));
        validationService.validate(projectId, 1);
        ObjectNode second = manifest(projectId, 2, artifact);
        second.put("project_profile", "profile-v2");
        second.put("manifest_digest",
                manifestValidator.generateDigest(TENANT, ACTOR, write(second)).computedDigest());
        projectService.createRevision(projectId, 1, write(second));

        assertThatThrownBy(() -> releaseService.createRelease(projectId, 1, first.manifestDigest()))
                .isInstanceOf(ProjectConflictException.class);
        assertThat(releaseService.listReleases(projectId)).isEmpty();
    }

    @Test
    void projectRelease_ontologyModuleResolution_pinsExactContainedModule() throws Exception {
        actor(TENANT, ACTOR);
        String projectId = newProjectId();
        String releaseId = "release:insurance-core:" + UUID.randomUUID();
        projectService.createProject(projectId);
        ProjectArtifact artifact = projectService.createArtifact(projectId, "ontology:insurance-core",
                ProjectManifest.ArtifactKind.ONTOLOGY_MODULE, 7, "text/turtle", null,
                "provenance:ontology:7", CONTENT);
        metadataRepository.insert(new OntologyVersion(
                UUID.randomUUID(), TENANT, "3.2.0-" + UUID.randomUUID().toString().substring(0, 8),
                "Insurance Core", null, "/graph", "DEPRECATED", Instant.EPOCH, releaseId, RELEASE_DIGEST,
                "insurance-core"));
        ProjectRevision revision = projectService.createRevision(
                projectId, 0, ontologyManifestJson(projectId, artifact, 1, releaseId));
        validationService.validate(projectId, 1);
        ProjectRelease release = releaseService.createRelease(projectId, 1, revision.manifestDigest());

        ProjectReleaseModule module = releaseService.resolveModule(
                TENANT, ACTOR, release.releaseId(), "insurance-core");

        assertThat(module).isEqualTo(new ProjectReleaseModule(
                release.releaseId(), release.manifestDigest(), "insurance-core", releaseId,
                "sha256:" + RELEASE_DIGEST));
        assertThatThrownBy(() -> releaseService.resolveModule(
                TENANT, ACTOR, release.releaseId(), "other"))
                .isInstanceOf(ProjectNotFoundException.class);
        assertThatThrownBy(() -> releaseService.resolveModule(
                "tenant-b", ACTOR, release.releaseId(), "insurance-core"))
                .isInstanceOf(ProjectNotFoundException.class);
        assertThatThrownBy(() -> releaseService.resolveModule(
                TENANT, "actor:other", release.releaseId(), "insurance-core"))
                .isInstanceOf(ProjectNotFoundException.class);
        assertThat(releaseService.resolveModule(
                TENANT, "synflux-extraction", release.releaseId(), "insurance-core")).isEqualTo(module);
        mockMvc.perform(get("/v1/tenants/{tenantId}/project-releases/{releaseId}/ontology-modules/insurance-core",
                        TENANT, release.releaseId())
                        .header("Authorization", "Bearer " + token(TENANT, "synflux-extraction")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.projectReleaseId").value(release.releaseId()))
                .andExpect(jsonPath("$.projectReleaseDigest").value(release.manifestDigest()))
                .andExpect(jsonPath("$.ontologyId").value("insurance-core"))
                .andExpect(jsonPath("$.releaseId").value(releaseId))
                .andExpect(jsonPath("$.releaseDigest").value(RELEASE_DIGEST));
        mockMvc.perform(get("/v1/tenants/{tenantId}/project-releases/{releaseId}/ontology-modules/missing",
                        TENANT, release.releaseId())
                        .header("Authorization", "Bearer " + token(TENANT, "synflux-extraction")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("ontology_module_not_found"));
        mockMvc.perform(get("/v1/tenants/{tenantId}/project-releases/missing-release/ontology-modules/insurance-core",
                        TENANT)
                        .header("Authorization", "Bearer " + token(TENANT, "synflux-extraction")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("project_release_not_found"));
    }

    @Test
    void projectRelease_otherOwnerAndTenant_cannotInspectOrReplay() {
        actor(TENANT, ACTOR);
        String projectId = newProjectId();
        ProjectArtifact artifact = projectAndArtifact(projectId);
        ProjectRevision revision = projectService.createRevision(
                projectId, 0, manifestJson(projectId, 1, artifact));
        validationService.validate(projectId, 1);
        ProjectRelease release = releaseService.createRelease(projectId, 1, revision.manifestDigest());

        actor(TENANT, "actor:other");
        assertThatThrownBy(() -> releaseService.getRelease(projectId, release.releaseId()))
                .isInstanceOf(ProjectNotFoundException.class);
        assertThatThrownBy(() -> releaseService.listReleases(projectId))
                .isInstanceOf(ProjectNotFoundException.class);
        assertThatThrownBy(() -> releaseService.createRelease(projectId, 1, revision.manifestDigest()))
                .isInstanceOf(ProjectNotFoundException.class);

        actor("tenant-b", ACTOR);
        assertThatThrownBy(() -> releaseService.getRelease(projectId, release.releaseId()))
                .isInstanceOf(ProjectNotFoundException.class);
        assertThat(metadataRepository.findAll("demo")).isNotEmpty();
    }

    @Test
    void artifactRegistration_contentAddressedAndImmutable() {
        actor(TENANT, ACTOR);
        String projectId = newProjectId();
        ProjectArtifact artifact = projectAndArtifact(projectId);

        ProjectArtifact replay = projectService.createArtifact(projectId, artifact.artifactId(),
                artifact.artifactKind(), artifact.artifactRevision(), artifact.mediaType(), artifact.profileId(),
                artifact.provenanceRef(), CONTENT);

        assertThat(replay.contentDigest()).isEqualTo(artifact.contentDigest());
        assertThat(replay.content()).isEqualTo(CONTENT);
        assertThatThrownBy(() -> projectService.createArtifact(projectId, artifact.artifactId(),
                artifact.artifactKind(), artifact.artifactRevision(), artifact.mediaType(), artifact.profileId(),
                artifact.provenanceRef(), "changed".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(ProjectConflictException.class);
        assertThat(projectService.getArtifact(projectId, artifact.artifactId(), artifact.artifactRevision()).content())
                .isEqualTo(CONTENT);
    }

    @Test
    void createRevision_missingArtifactOrStaleHead_rollsBackEveryWrite() {
        actor(TENANT, ACTOR);
        String projectId = newProjectId();
        ProjectArtifact artifact = projectAndArtifact(projectId);
        projectService.createRevision(projectId, 0, manifestJson(projectId, 1, artifact));

        assertThatThrownBy(() -> projectService.createRevision(projectId, 0, manifestJson(projectId, 2, artifact)))
                .isInstanceOf(ProjectConflictException.class)
                .hasMessageContaining("expected current revision");
        assertThat(projectRepository.findProject(TENANT, projectId).orElseThrow().currentRevision()).isEqualTo(1);
        assertThat(projectRepository.listRevisions(TENANT, projectId)).hasSize(1);

        ProjectArtifact unavailable = new ProjectArtifact(
                TENANT, projectId, "artifact:missing", ProjectManifest.ArtifactKind.CONTROLLED_VOCABULARY,
                9, artifact(projectId, "artifact:missing", 9).contentDigest(), "application/json", null,
                "provenance:missing", CONTENT, Instant.EPOCH);
        assertThatThrownBy(() -> projectService.createRevision(projectId, 1, manifestJson(projectId, 2, unavailable)))
                .isInstanceOf(ProjectValidationException.class);
        assertThat(projectRepository.findProject(TENANT, projectId).orElseThrow().currentRevision()).isEqualTo(1);
        assertThat(projectRepository.listRevisions(TENANT, projectId)).hasSize(1);
    }

    @Test
    void createRevision_concurrentSameExpectedHead_allowsOnlyOneRevision() throws Exception {
        actor(TENANT, ACTOR);
        String projectId = newProjectId();
        ProjectArtifact artifact = projectAndArtifact(projectId);
        String manifest = manifestJson(projectId, 1, artifact);
        ObjectNode competingManifest = manifest(projectId, 1, artifact);
        competingManifest.put("project_profile", "other-profile-v1");
        competingManifest.put("manifest_digest",
                manifestValidator.generateDigest(TENANT, ACTOR, write(competingManifest)).computedDigest());
        String competingJson = write(competingManifest);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<String>> attempts = List.of(
                    executor.submit(() -> createRevisionConcurrently(projectId, manifest, start)),
                    executor.submit(() -> createRevisionConcurrently(projectId, competingJson, start)));
            start.countDown();
            List<String> outcomes = attempts.stream().map(future -> {
                try {
                    return future.get();
                } catch (Exception ex) {
                    throw new AssertionError(ex);
                }
            }).toList();
            assertThat(outcomes).containsExactlyInAnyOrder("created", "conflict");
            assertThat(projectRepository.findProject(TENANT, projectId).orElseThrow().currentRevision()).isEqualTo(1);
            assertThat(projectRepository.listRevisions(TENANT, projectId)).hasSize(1);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void eligibility_existingEvidenceWithDifferentFingerprint_isStale() {
        actor(TENANT, ACTOR);
        String projectId = newProjectId();
        ProjectArtifact artifact = projectAndArtifact(projectId);
        ProjectRevision revision = projectService.createRevision(projectId, 0, manifestJson(projectId, 1, artifact));
        projectRepository.insertValidationRun(new ProjectValidationRun(
                TENANT, projectId, 1, revision.manifestDigest(), "validation:stale", "validator-v1", "profile-v1",
                "project-manifest-v1", "sha256:000", ProjectValidationRun.SUCCESS, "sha256:111", "{}",
                ACTOR, Instant.EPOCH));

        ProjectEligibility eligibility = validationService.evaluateEligibility(projectId, 1);

        assertThat(eligibility.eligible()).isFalse();
        assertThat(eligibility.diagnostics())
                .extracting(ProjectManifestValidationResult.Diagnostic::code)
                .containsExactly("validation_stale");
    }

    @Test
    void projectOperations_otherOwnerAndForeignTenant_areRejected() {
        actor(TENANT, ACTOR);
        String projectId = newProjectId();
        projectService.createProject(projectId);

        actor(TENANT, "actor:other");
        assertThatThrownBy(() -> projectService.getProject(projectId))
                .isInstanceOf(ProjectNotFoundException.class);
        assertThat(projectService.listProjects()).isEmpty();

        actor("tenant-b", ACTOR);
        assertThatThrownBy(() -> projectService.getProject(projectId))
                .isInstanceOf(ProjectNotFoundException.class);
    }

    @Test
    void managementApi_revisionValidationAndEligibility_endToEnd() throws Exception {
        actor(TENANT, ACTOR);
        String projectId = newProjectId();
        mockMvc.perform(post("/api/v1/projects")
                        .header("Authorization", "Bearer " + token(TENANT, ACTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":\"" + projectId + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.projectId").value(projectId))
                .andExpect(jsonPath("$.currentRevision").value(0));

        ProjectArtifact artifact = artifact(projectId, "vocabulary:policy-terms", 4);
        ObjectNode artifactRequest = MAPPER.createObjectNode();
        artifactRequest.put("artifactId", artifact.artifactId());
        artifactRequest.put("artifactKind", artifact.artifactKind().wireValue());
        artifactRequest.put("artifactRevision", artifact.artifactRevision());
        artifactRequest.put("mediaType", artifact.mediaType());
        artifactRequest.put("profileId", artifact.profileId());
        artifactRequest.put("provenanceRef", artifact.provenanceRef());
        artifactRequest.put("contentBase64", java.util.Base64.getEncoder().encodeToString(CONTENT));
        mockMvc.perform(post("/api/v1/projects/{projectId}/artifacts", projectId)
                        .header("Authorization", "Bearer " + token(TENANT, ACTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(write(artifactRequest)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.contentDigest").value(artifact.contentDigest()));

        ObjectNode revisionRequest = MAPPER.createObjectNode();
        revisionRequest.put("expectedProjectRevision", 0);
        revisionRequest.set("manifest", manifest(projectId, 1, artifact));
        mockMvc.perform(post("/api/v1/projects/{projectId}/revisions", projectId)
                        .header("Authorization", "Bearer " + token(TENANT, ACTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(write(revisionRequest)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.projectRevision").value(1))
                .andExpect(jsonPath("$.manifest.project_id").value(projectId));

        mockMvc.perform(post("/api/v1/projects/{projectId}/revisions/1/validations", projectId)
                        .header("Authorization", "Bearer " + token(TENANT, ACTOR)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.outcome").value("SUCCESS"))
                .andExpect(jsonPath("$.manifestDigest").value(manifestDigest(artifact, projectId, 1)));
        mockMvc.perform(get("/api/v1/projects/{projectId}/revisions/1/eligibility", projectId)
                        .header("Authorization", "Bearer " + token(TENANT, ACTOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eligible").value(true))
                .andExpect(jsonPath("$.validationRunId").isNotEmpty());
        mockMvc.perform(get("/api/v1/projects/{projectId}/revisions", projectId)
                        .header("Authorization", "Bearer " + token(TENANT, ACTOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
        String releaseDigest = manifestDigest(artifact, projectId, 1);
        var releaseResult = mockMvc.perform(
                        post("/api/v1/projects/{projectId}/revisions/1/releases", projectId)
                                .header("Authorization", "Bearer " + token(TENANT, ACTOR))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"expectedManifestDigest\":\"" + releaseDigest + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.projectRevision").value(1))
                .andExpect(jsonPath("$.manifestDigest").value(releaseDigest))
                .andExpect(jsonPath("$.ontologyModules").isArray())
                .andReturn();
        String releaseId = MAPPER.readTree(releaseResult.getResponse().getContentAsString())
                .get("releaseId").asText();
        mockMvc.perform(get("/api/v1/projects/{projectId}/releases/{releaseId}", projectId, releaseId)
                        .header("Authorization", "Bearer " + token(TENANT, ACTOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.releaseId").value(releaseId))
                .andExpect(jsonPath("$.validationRunId").isNotEmpty());
        mockMvc.perform(get("/api/v1/projects/{projectId}/releases", projectId)
                        .header("Authorization", "Bearer " + token(TENANT, ACTOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void managementApi_missingActor_returnsCanonical401() throws Exception {
        TenantContext.clear();

        mockMvc.perform(post("/api/v1/projects")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"projectId\":\"project:unauthenticated\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.detail").value("Missing Bearer token"))
                .andExpect(jsonPath("$.retryable").value(false))
                .andExpect(jsonPath("$.request_id").isNotEmpty());
    }

    @Test
    void managementApi_duplicateKeysAndMalformedInput_failClosedWithoutWrites() throws Exception {
        actor(TENANT, ACTOR);
        String projectId = newProjectId();
        ProjectArtifact artifact = projectAndArtifact(projectId);
        String duplicateManifest = manifestJson(projectId, 1, artifact)
                .replaceFirst("\\{", "{\"project_id\":\"project:duplicate\",");
        String duplicateRequest = "{\"expectedProjectRevision\":0,\"manifest\":" + duplicateManifest + "}";

        mockMvc.perform(post("/api/v1/projects/{projectId}/revisions", projectId)
                        .header("Authorization", "Bearer " + token(TENANT, ACTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(duplicateRequest))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        assertThat(projectRepository.findProject(TENANT, projectId).orElseThrow().currentRevision()).isZero();
        assertThat(projectRepository.listRevisions(TENANT, projectId)).isEmpty();

        mockMvc.perform(post("/api/v1/projects/{projectId}/revisions", projectId)
                        .header("Authorization", "Bearer " + token(TENANT, ACTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedProjectRevision\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        ObjectNode missingContent = MAPPER.createObjectNode();
        missingContent.put("artifactId", "artifact:missing-content");
        missingContent.put("artifactKind", "controlled_vocabulary");
        missingContent.put("artifactRevision", 1);
        missingContent.put("mediaType", "application/json");
        missingContent.put("provenanceRef", "provenance:missing-content");
        mockMvc.perform(post("/api/v1/projects/{projectId}/artifacts", projectId)
                        .header("Authorization", "Bearer " + token(TENANT, ACTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(write(missingContent)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void identifiers_unsafeForRoutes_rejectedBeforePersistence() {
        actor(TENANT, ACTOR);

        assertThatThrownBy(() -> projectService.createProject("project id with spaces"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(projectRepository.findProject(TENANT, "project id with spaces")).isEmpty();
    }

    @Test
    void createProject_concurrentIdenticalReplay_returnsSameOwnerWithoutConflict() throws Exception {
        String projectId = newProjectId();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<String>> attempts = List.of(
                    executor.submit(() -> createProjectConcurrently(projectId, start)),
                    executor.submit(() -> createProjectConcurrently(projectId, start)));
            start.countDown();
            for (Future<String> attempt : attempts) {
                assertThat(attempt.get()).isEqualTo("created");
            }
            assertThat(projectRepository.findProject(TENANT, projectId)).isPresent();
        } finally {
            executor.shutdownNow();
        }
    }

    private String createProjectConcurrently(String projectId, CountDownLatch start) throws Exception {
        start.await();
        actor(TENANT, ACTOR);
        try {
            projectService.createProject(projectId);
            return "created";
        } finally {
            TenantContext.clear();
        }
    }

    private String createRevisionConcurrently(String projectId, String manifest, CountDownLatch start)
            throws Exception {
        start.await();
        actor(TENANT, ACTOR);
        try {
            projectService.createRevision(projectId, 0, manifest);
            return "created";
        } catch (ProjectConflictException ex) {
            return "conflict";
        } finally {
            TenantContext.clear();
        }
    }

    private ProjectArtifact projectAndArtifact(String projectId) {
        projectService.createProject(projectId);
        return projectService.createArtifact(projectId, "vocabulary:policy-terms",
                ProjectManifest.ArtifactKind.CONTROLLED_VOCABULARY, 4, "application/json", "vocabulary-profile-v1",
                "provenance:vocabulary:4", CONTENT);
    }

    private ProjectArtifact artifact(String projectId, String artifactId, long revision) {
        return new ProjectArtifact(TENANT, projectId, artifactId, ProjectManifest.ArtifactKind.CONTROLLED_VOCABULARY,
                revision, "sha256:" + org.synanton.syntology.domain.service.OntologyDigest.sha256(CONTENT),
                "application/json", "vocabulary-profile-v1", "provenance:vocabulary:" + revision,
                CONTENT, Instant.EPOCH);
    }

    private String ontologyManifestJson(String projectId, ProjectArtifact artifact, long revision) {
        return ontologyManifestJson(projectId, artifact, revision, RELEASE_ID);
    }

    private String ontologyManifestJson(
            String projectId, ProjectArtifact artifact, long revision, String releaseId) {
        try {
            ObjectNode manifest = (ObjectNode) MAPPER.readTree(fixture("valid-ontology-project.json"));
            manifest.put("project_id", projectId);
            manifest.put("project_revision", revision);
            ((ObjectNode) manifest.get("provenance")).put("created_by", ACTOR);
            ((ObjectNode) manifest.withArray("ontology_modules").get(0)).put("ontology_release_id", releaseId);
            ObjectNode artifactNode = (ObjectNode) manifest.withArray("artifacts").get(0);
            artifactNode.put("content_digest", artifact.contentDigest());
            manifest.put("manifest_digest",
                    manifestValidator.generateDigest(TENANT, ACTOR, MAPPER.writeValueAsString(manifest))
                            .computedDigest());
            return MAPPER.writeValueAsString(manifest);
        } catch (java.io.IOException ex) {
            throw new AssertionError(ex);
        }
    }

    private String manifestJson(String projectId, long revision, ProjectArtifact artifact) {
        return write(manifest(projectId, revision, artifact));
    }

    private ObjectNode manifest(String projectId, long revision, ProjectArtifact artifact) {
        try {
            ObjectNode manifest = (ObjectNode) MAPPER.readTree(fixture());
            manifest.put("project_id", projectId);
            manifest.put("project_revision", revision);
            ((ObjectNode) manifest.get("provenance")).put("created_by", ACTOR);
            manifest.withArray("artifacts").removeAll();
            ObjectNode artifactNode = manifest.withArray("artifacts").addObject();
            artifactNode.put("artifact_id", artifact.artifactId());
            artifactNode.put("artifact_kind", artifact.artifactKind().wireValue());
            artifactNode.put("artifact_revision", artifact.artifactRevision());
            artifactNode.put("content_digest", artifact.contentDigest());
            artifactNode.put("media_type", artifact.mediaType());
            if (artifact.profileId() != null) {
                artifactNode.put("profile_id", artifact.profileId());
            }
            artifactNode.put("provenance_ref", artifact.provenanceRef());
            manifest.withArray("dependencies").removeAll();
            manifest.withArray("validation_refs").removeAll();
            ProjectManifestValidationResult generated = manifestValidator.generateDigest(
                    TENANT, ACTOR, write(manifest));
            assertThat(generated.valid()).as(generated.diagnostics().toString()).isTrue();
            manifest.put("manifest_digest", generated.computedDigest());
            return manifest;
        } catch (java.io.IOException ex) {
            throw new AssertionError(ex);
        }
    }

    private String manifestDigest(ProjectArtifact artifact, String projectId, long revision) {
        return manifest(projectId, revision, artifact).get("manifest_digest").asText();
    }

    private String fixture() {
        return fixture("valid-project.json");
    }

    private String fixture(String name) {
        try (var input = getClass().getResourceAsStream("/project-manifests/v1/" + name)) {
            if (input == null) {
                throw new IllegalStateException("Missing manifest fixture");
            }
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (java.io.IOException ex) {
            throw new AssertionError(ex);
        }
    }

    private String newProjectId() {
        return "project:" + UUID.randomUUID();
    }

    private void actor(String tenantId, String actorId) {
        TenantContext.clear();
        TenantContext.set(new SubjectAssertion(actorId, 1, List.of(), tenantId,
                Instant.parse("2030-01-01T00:00:00Z")));
    }

    private String token(String tenantId, String actorId) {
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
        } catch (com.nimbusds.jose.JOSEException ex) {
            throw new AssertionError(ex);
        }
    }

    private String write(JsonNode value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new AssertionError(ex);
        }
    }
}
