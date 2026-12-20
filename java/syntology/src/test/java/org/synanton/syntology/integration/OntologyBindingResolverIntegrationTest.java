package org.synanton.syntology.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.synanton.common.jwt.SubjectAssertion;
import org.synanton.common.tenant.TenantContext;
import org.synanton.syntology.app.SyntologyApplication;
import org.synanton.syntology.domain.model.OntologyVersion;
import org.synanton.syntology.domain.model.ontology.OntologyBindingResolution;
import org.synanton.syntology.domain.model.ontology.OntologyBindingResolutionCandidateOutcome;
import org.synanton.syntology.domain.model.ontology.OntologyBindingResolutionException;
import org.synanton.syntology.domain.model.ontology.OntologyBindingResolutionRequest;
import org.synanton.syntology.domain.model.ontology.OntologyBindingResolutionSource;
import org.synanton.syntology.domain.model.ontology.OntologyBindingRevision;
import org.synanton.syntology.domain.model.ontology.OntologyBindingSelection;
import org.synanton.syntology.domain.model.project.ProjectArtifact;
import org.synanton.syntology.domain.model.project.ProjectManifest;
import org.synanton.syntology.domain.model.project.ProjectRelease;
import org.synanton.syntology.domain.port.out.MetadataRepository;
import org.synanton.syntology.domain.service.OntologyBindingResolver;
import org.synanton.syntology.domain.service.OntologyBindingService;
import org.synanton.syntology.domain.service.ProjectManifestValidator;
import org.synanton.syntology.domain.service.ProjectReleaseService;
import org.synanton.syntology.domain.service.ProjectService;
import org.synanton.syntology.domain.service.ProjectValidationService;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(classes = SyntologyApplication.class, properties = "syntology.auth.enabled=true")
@ActiveProfiles("test")
class OntologyBindingResolverIntegrationTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String ACTOR = "actor:resolver-owner";
    private static final String RELEASE_DIGEST = "a".repeat(64);
    private static final byte[] CONTENT = "{\"terms\":[]}".getBytes(StandardCharsets.UTF_8);

    @Autowired
    private OntologyBindingResolver resolver;
    @Autowired
    private OntologyBindingService bindingService;
    @Autowired
    private ProjectService projectService;
    @Autowired
    private ProjectValidationService validationService;
    @Autowired
    private ProjectReleaseService projectReleaseService;
    @Autowired
    private ProjectManifestValidator manifestValidator;
    @Autowired
    private MetadataRepository metadataRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @AfterEach
    void clearContext() {
        TenantContext.clear();
    }

    @Test
    void workspaceDefaultResolutionIsDeterministicUsesRevisionAndHasNoSideEffects() throws Exception {
        String tenant = uniqueTenant();
        Target firstTarget = createRelease(tenant, ACTOR, "insurance-core");
        Target secondTarget = createRelease(tenant, ACTOR, "insurance-core");
        actor(tenant, ACTOR);
        OntologyBindingRevision created = bindingService.createWorkspaceDefault(
                firstTarget.projectReleaseId(), firstTarget.projectReleaseDigest(),
                firstTarget.ontologyId(), firstTarget.ontologyReleaseId(),
                firstTarget.ontologyReleaseDigest(), null, "initial");
        long headsBefore = count("ontology_bindings", tenant);
        long revisionsBefore = count("ontology_binding_revisions", tenant);
        long auditBefore = count("ontology_binding_audit", tenant);

        OntologyBindingResolution firstResolve = resolver.resolve(
                new OntologyBindingResolutionRequest("legacy-ontology", null, null));
        OntologyBindingResolution repeatedResolve = resolver.resolve(
                new OntologyBindingResolutionRequest("legacy-ontology", null, null));

        assertThat(firstResolve).isEqualTo(repeatedResolve);
        assertThat(firstResolve.source()).isEqualTo(OntologyBindingResolutionSource.WORKSPACE_DEFAULT);
        assertThat(firstResolve.scopeType().name()).isEqualTo("WORKSPACE_DEFAULT");
        assertThat(firstResolve.scopeKey()).isEqualTo(tenant);
        assertThat(firstResolve.bindingId()).isEqualTo(created.bindingId());
        assertThat(firstResolve.bindingRevision()).isEqualTo(1L);
        assertThat(firstResolve.projectReleaseId()).isEqualTo(firstTarget.projectReleaseId());
        assertThat(firstResolve.projectReleaseDigest()).isEqualTo(firstTarget.projectReleaseDigest());
        assertThat(firstResolve.ontologyId()).isEqualTo(firstTarget.ontologyId());
        assertThat(firstResolve.ontologyReleaseId()).isEqualTo(firstTarget.ontologyReleaseId());
        assertThat(firstResolve.ontologyReleaseDigest()).isEqualTo(firstTarget.ontologyReleaseDigest());
        assertThat(firstResolve.contractVersion()).isEqualTo(OntologyBindingResolver.CONTRACT_VERSION);
        assertThat(firstResolve.diagnostics()).extracting(candidate -> candidate.outcome())
                .containsExactly(OntologyBindingResolutionCandidateOutcome.NOT_CONFIGURED,
                        OntologyBindingResolutionCandidateOutcome.SELECTED);
        assertThat(count("ontology_bindings", tenant)).isEqualTo(headsBefore);
        assertThat(count("ontology_binding_revisions", tenant)).isEqualTo(revisionsBefore);
        assertThat(count("ontology_binding_audit", tenant)).isEqualTo(auditBefore);

        bindingService.updateBinding(created.bindingId(), 1, secondTarget.projectReleaseId(),
                secondTarget.projectReleaseDigest(), secondTarget.ontologyId(),
                secondTarget.ontologyReleaseId(), secondTarget.ontologyReleaseDigest(), null,
                "update target");
        OntologyBindingResolution updatedResolve = resolver.resolve(
                new OntologyBindingResolutionRequest("legacy-ontology", null, null));
        assertThat(updatedResolve.bindingRevision()).isEqualTo(2L);
        assertThat(updatedResolve.projectReleaseId()).isEqualTo(secondTarget.projectReleaseId());
        assertThat(updatedResolve.ontologyReleaseId()).isEqualTo(secondTarget.ontologyReleaseId());
        assertThat(count("ontology_bindings", tenant)).isEqualTo(headsBefore);
        assertThat(count("ontology_binding_revisions", tenant)).isEqualTo(revisionsBefore + 1);
        assertThat(count("ontology_binding_audit", tenant)).isEqualTo(auditBefore + 1);
    }

    @Test
    void explicitSelectionsOverrideWorkspaceAndLegacyProcessSelectionIsDistinguishable()
            throws Exception {
        String tenant = uniqueTenant();
        Target workspaceTarget = createRelease(tenant, ACTOR, "insurance-core");
        Target explicitTarget = createRelease(tenant, ACTOR, "insurance-core");
        actor(tenant, ACTOR);
        bindingService.createWorkspaceDefault(
                workspaceTarget.projectReleaseId(), workspaceTarget.projectReleaseDigest(),
                workspaceTarget.ontologyId(), workspaceTarget.ontologyReleaseId(),
                workspaceTarget.ontologyReleaseDigest(), null, null);
        long revisionCountBefore = count("ontology_binding_revisions", tenant);
        long auditCountBefore = count("ontology_binding_audit", tenant);

        OntologyBindingSelection selection = new OntologyBindingSelection(
                explicitTarget.projectReleaseId(), explicitTarget.projectReleaseDigest(),
                explicitTarget.ontologyId(), explicitTarget.ontologyReleaseId(),
                explicitTarget.ontologyReleaseDigest());
        OntologyBindingResolution perRun = resolver.resolve(
                new OntologyBindingResolutionRequest("legacy-ontology", selection, null));
        assertThat(perRun.source()).isEqualTo(OntologyBindingResolutionSource.EXPLICIT_RUN);
        assertThat(perRun.projectReleaseId()).isEqualTo(explicitTarget.projectReleaseId());
        assertThat(perRun.bindingId()).isNull();
        assertThat(perRun.diagnostics()).singleElement()
                .extracting(candidate -> candidate.outcome())
                .isEqualTo(OntologyBindingResolutionCandidateOutcome.SELECTED);

        OntologyBindingSelection legacySelection = new OntologyBindingSelection(
                explicitTarget.projectReleaseId(), explicitTarget.ontologyId());
        OntologyBindingResolution legacy = resolver.resolve(
                new OntologyBindingResolutionRequest("legacy-ontology", null, legacySelection));
        assertThat(legacy.source())
                .isEqualTo(OntologyBindingResolutionSource.EXPLICIT_PROJECT_RELEASE);
        assertThat(legacy.projectReleaseId()).isEqualTo(explicitTarget.projectReleaseId());
        assertThat(legacy.ontologyReleaseDigest()).isEqualTo(explicitTarget.ontologyReleaseDigest());

        OntologyBindingSelection badDigest = new OntologyBindingSelection(
                explicitTarget.projectReleaseId(), "sha256:" + "f".repeat(64),
                explicitTarget.ontologyId(), explicitTarget.ontologyReleaseId(),
                explicitTarget.ontologyReleaseDigest());
        OntologyBindingResolutionException mismatch = failure(
                new OntologyBindingResolutionRequest("legacy-ontology", badDigest, null));
        assertThat(mismatch.code()).isEqualTo("BINDING_DIGEST_MISMATCH");
        assertThat(mismatch.diagnostics().getLast().code()).isEqualTo("BINDING_DIGEST_MISMATCH");
        assertThat(count("ontology_binding_revisions", tenant)).isEqualTo(revisionCountBefore);
        assertThat(count("ontology_binding_audit", tenant)).isEqualTo(auditCountBefore);

        actor(tenant, ACTOR);
        OntologyBindingResolution workspaceStillCurrent = resolver.resolve(
                new OntologyBindingResolutionRequest("legacy-ontology", null, null));
        assertThat(workspaceStillCurrent.source())
                .isEqualTo(OntologyBindingResolutionSource.WORKSPACE_DEFAULT);
        assertThat(workspaceStillCurrent.projectReleaseId())
                .isEqualTo(workspaceTarget.projectReleaseId());
    }

    @Test
    void revokedOrInvalidWorkspaceBindingNeverFallsBackToLegacyActive() throws Exception {
        String tenant = uniqueTenant();
        Target target = createRelease(tenant, ACTOR, "insurance-core");
        insertActiveLegacyRelease(tenant, "legacy-ontology", "legacy-release-1");
        actor(tenant, ACTOR);
        OntologyBindingRevision created = bindingService.createWorkspaceDefault(
                target.projectReleaseId(), target.projectReleaseDigest(), target.ontologyId(),
                target.ontologyReleaseId(), target.ontologyReleaseDigest(), null, null);
        bindingService.revokeBinding(created.bindingId(), 1, "retire");

        OntologyBindingResolutionException revoked = failure(
                new OntologyBindingResolutionRequest("legacy-ontology", null, null));
        assertThat(revoked.code()).isEqualTo("BINDING_REVOKED");
        assertThat(revoked.diagnostics().getLast().outcome())
                .isEqualTo(OntologyBindingResolutionCandidateOutcome.REJECTED);
        assertThat(revoked.diagnostics().getLast().code()).isEqualTo("BINDING_REVOKED");

        actor(tenant, ACTOR);
        OntologyBindingRevision reactivated = bindingService.reactivateBinding(
                created.bindingId(), 2, target.projectReleaseId(), target.projectReleaseDigest(),
                target.ontologyId(), target.ontologyReleaseId(), target.ontologyReleaseDigest(),
                null, "restore");
        jdbcTemplate.update(
                "UPDATE syntology.ontology_binding_revisions SET ontology_release_digest = ? "
                        + "WHERE tenant_id = ? AND binding_id = ? AND revision = ?",
                "sha256:" + "f".repeat(64), tenant, reactivated.bindingId(), reactivated.revision());
        OntologyBindingResolutionException invalid = failure(
                new OntologyBindingResolutionRequest("legacy-ontology", null, null));
        assertThat(invalid.code()).isEqualTo("BINDING_DIGEST_MISMATCH");
        assertThat(invalid.diagnostics()).noneSatisfy(candidate ->
                assertThat(candidate.source()).isEqualTo(
                        OntologyBindingResolutionSource.LEGACY_ACTIVE_DEFAULT));
    }

    @Test
    void legacyActiveUsedOnlyWhenBothHigherPrecedenceSourcesAreAbsent() {
        String tenant = uniqueTenant();
        insertActiveLegacyRelease(tenant, "legacy-ontology", "legacy-release-1");
        actor(tenant, ACTOR);

        OntologyBindingResolution result = resolver.resolve(
                new OntologyBindingResolutionRequest("legacy-ontology", null, null));

        assertThat(result.source()).isEqualTo(OntologyBindingResolutionSource.LEGACY_ACTIVE_DEFAULT);
        assertThat(result.bindingId()).isNull();
        assertThat(result.bindingRevision()).isNull();
        assertThat(result.projectReleaseId()).isNull();
        assertThat(result.projectReleaseDigest()).isNull();
        assertThat(result.ontologyId()).isEqualTo("legacy-ontology");
        assertThat(result.ontologyReleaseId()).isEqualTo("legacy-release-1");
        assertThat(result.ontologyReleaseDigest()).isEqualTo("d".repeat(64));
        assertThat(result.diagnostics()).extracting(candidate -> candidate.outcome())
                .containsExactly(OntologyBindingResolutionCandidateOutcome.NOT_CONFIGURED,
                        OntologyBindingResolutionCandidateOutcome.NOT_CONFIGURED,
                        OntologyBindingResolutionCandidateOutcome.SELECTED);
    }

    @Test
    void crossTenantExplicitTargetIsRedactedAndDoesNotLeakOrFallBack() throws Exception {
        String ownerTenant = uniqueTenant();
        String callerTenant = uniqueTenant();
        Target foreignTarget = createRelease(ownerTenant, ACTOR, "insurance-core");
        insertActiveLegacyRelease(callerTenant, "legacy-ontology", "legacy-release-1");
        actor(callerTenant, "actor:other-tenant");

        OntologyBindingResolutionException failure = failure(
                new OntologyBindingResolutionRequest("legacy-ontology",
                        new OntologyBindingSelection(foreignTarget.projectReleaseId(),
                                foreignTarget.projectReleaseDigest(), foreignTarget.ontologyId(),
                                foreignTarget.ontologyReleaseId(), foreignTarget.ontologyReleaseDigest()),
                        null));

        assertThat(failure.code()).isEqualTo("BINDING_PROJECT_RELEASE_NOT_FOUND");
        var candidate = failure.diagnostics().getLast();
        assertThat(candidate.visibility()).isEqualTo("REDACTED");
        assertThat(candidate.code()).isEqualTo("CANDIDATE_UNAVAILABLE");
        assertThat(candidate.projectReleaseId()).isNull();
        assertThat(candidate.projectReleaseDigest()).isNull();
        assertThat(candidate.ontologyId()).isNull();
        assertThat(candidate.ontologyReleaseId()).isNull();
        assertThat(candidate.ontologyReleaseDigest()).isNull();
        assertThat(failure.getMessage()).doesNotContain(foreignTarget.projectReleaseId());
    }

    private OntologyBindingResolutionException failure(OntologyBindingResolutionRequest request) {
        try {
            resolver.resolve(request);
            throw new AssertionError("expected resolution failure");
        } catch (OntologyBindingResolutionException failure) {
            return failure;
        }
    }

    private long count(String table, String tenant) {
        Long value = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM syntology." + table + " WHERE tenant_id = ?",
                Long.class, tenant);
        return value == null ? 0 : value;
    }

    private void insertActiveLegacyRelease(String tenant, String ontologyId, String releaseId) {
        metadataRepository.insert(new OntologyVersion(
                UUID.randomUUID(), tenant, "v-" + UUID.randomUUID().toString().substring(0, 12),
                "Legacy Active", null, "/graph", "ACTIVE", Instant.now(), releaseId,
                "d".repeat(64), ontologyId));
    }

    private Target createRelease(String tenantId, String actorId, String ontologyId)
            throws Exception {
        actor(tenantId, actorId);
        String projectId = "project:resolver-" + UUID.randomUUID();
        String releaseId = "release:" + ontologyId + ":" + UUID.randomUUID();
        projectService.createProject(projectId);
        ProjectArtifact artifact = projectService.createArtifact(projectId, "ontology:" + ontologyId,
                ProjectManifest.ArtifactKind.ONTOLOGY_MODULE, 7, "text/turtle", null,
                "provenance:ontology:7", CONTENT);
        metadataRepository.insert(new OntologyVersion(
                UUID.randomUUID(), tenantId,
                "v-" + UUID.randomUUID().toString().substring(0, 12),
                "Binding target", null, "/graph", "DEPRECATED", Instant.EPOCH, releaseId,
                RELEASE_DIGEST, ontologyId));
        ObjectNode manifest;
        try (var input = getClass().getResourceAsStream(
                "/project-manifests/v1/valid-ontology-project.json")) {
            if (input == null) {
                throw new IllegalStateException("Missing ontology manifest fixture");
            }
            manifest = (ObjectNode) MAPPER.readTree(input);
        }
        manifest.put("project_id", projectId);
        manifest.put("project_revision", 1);
        ((ObjectNode) manifest.get("provenance")).put("created_by", actorId);
        ObjectNode module = (ObjectNode) manifest.withArray("ontology_modules").get(0);
        module.put("ontology_definition_id", ontologyId);
        module.put("ontology_release_id", releaseId);
        module.put("ontology_release_digest", "sha256:" + RELEASE_DIGEST);
        ObjectNode artifactNode = (ObjectNode) manifest.withArray("artifacts").get(0);
        artifactNode.put("artifact_id", artifact.artifactId());
        artifactNode.put("content_digest", artifact.contentDigest());
        String manifestJson = MAPPER.writeValueAsString(manifest);
        manifest.put("manifest_digest", manifestValidator.generateDigest(
                tenantId, actorId, manifestJson).computedDigest());
        manifestJson = MAPPER.writeValueAsString(manifest);
        projectService.createRevision(projectId, 0, manifestJson);
        validationService.validate(projectId, 1);
        ProjectRelease release = projectReleaseService.createRelease(
                projectId, 1, manifest.get("manifest_digest").asText());
        return new Target(release.releaseId(), release.manifestDigest(), ontologyId, releaseId,
                "sha256:" + RELEASE_DIGEST);
    }

    private static void actor(String tenantId, String actorId) {
        TenantContext.clear();
        TenantContext.set(new SubjectAssertion(actorId, 1, List.of(), tenantId,
                Instant.parse("2030-01-01T00:00:00Z")));
    }

    private static String uniqueTenant() {
        return "resolution-tenant-" + UUID.randomUUID();
    }

    private record Target(
            String projectReleaseId,
            String projectReleaseDigest,
            String ontologyId,
            String ontologyReleaseId,
            String ontologyReleaseDigest
    ) {
    }
}
