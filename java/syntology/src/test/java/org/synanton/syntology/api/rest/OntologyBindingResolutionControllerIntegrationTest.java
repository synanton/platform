package org.synanton.syntology.api.rest;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.synanton.common.jwt.ServiceTokenMinter;
import org.synanton.common.jwt.SubjectAssertion;
import org.synanton.common.tenant.TenantContext;
import org.synanton.syntology.app.SyntologyApplication;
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
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = SyntologyApplication.class, properties = "syntology.auth.enabled=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OntologyBindingResolutionControllerIntegrationTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String ACTOR = "actor:binding-owner";
    private static final String JWT_SECRET = "dev-secret-at-least-32-bytes-long!!";
    private static final String RELEASE_DIGEST = "a".repeat(64);
    private static final byte[] CONTENT = "{\"terms\":[]}".getBytes(StandardCharsets.UTF_8);

    @Autowired
    private MockMvc mockMvc;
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
    void workspaceDefaultResolvesThroughHttpWithExactIdentityAndNoSideEffects() throws Exception {
        String tenant = uniqueTenant();
        Target first = createRelease(tenant, ACTOR, "insurance-core");
        Target second = createRelease(tenant, ACTOR, "insurance-core");
        actor(tenant, ACTOR);
        OntologyBindingRevision created = bindingService.createWorkspaceDefault(
                first.projectReleaseId(), first.projectReleaseDigest(), first.ontologyId(),
                first.ontologyReleaseId(), first.ontologyReleaseDigest(), null, "initial");
        long revisionsBefore = count("ontology_binding_revisions", tenant);
        long auditBefore = count("ontology_binding_audit", tenant);

        mockMvc.perform(post("/api/v1/ontology-bindings/resolve")
                        .header("Authorization", "Bearer " + token(tenant))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"legacyDefaultOntologyId\":\"legacy-ontology\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bindingSource").value("WORKSPACE_DEFAULT"))
                .andExpect(jsonPath("$.scopeType").value("WORKSPACE_DEFAULT"))
                .andExpect(jsonPath("$.scopeKey").value(tenant))
                .andExpect(jsonPath("$.bindingId").value(created.bindingId()))
                .andExpect(jsonPath("$.bindingRevision").value(1))
                .andExpect(jsonPath("$.projectReleaseId").value(first.projectReleaseId()))
                .andExpect(jsonPath("$.projectReleaseDigest").value(first.projectReleaseDigest()))
                .andExpect(jsonPath("$.ontologyId").value(first.ontologyId()))
                .andExpect(jsonPath("$.ontologyReleaseId").value(first.ontologyReleaseId()))
                .andExpect(jsonPath("$.ontologyReleaseDigest").value(first.ontologyReleaseDigest()))
                .andExpect(jsonPath("$.contractVersion").value("ontology-binding-resolution-v1"))
                .andExpect(jsonPath("$.diagnostics[1].outcome").value("SELECTED"));

        assertThat(count("ontology_binding_revisions", tenant)).isEqualTo(revisionsBefore);
        assertThat(count("ontology_binding_audit", tenant)).isEqualTo(auditBefore);

        actor(tenant, ACTOR);
        bindingService.updateBinding(created.bindingId(), 1, second.projectReleaseId(),
                second.projectReleaseDigest(), second.ontologyId(), second.ontologyReleaseId(),
                second.ontologyReleaseDigest(), null, "update");
        mockMvc.perform(post("/api/v1/ontology-bindings/resolve")
                        .header("Authorization", "Bearer " + token(tenant))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bindingRevision").value(2))
                .andExpect(jsonPath("$.projectReleaseId").value(second.projectReleaseId()));
    }

    @Test
    void explicitSelectionsAgreeAndConflictFailsAmbiguousWithoutFallback() throws Exception {
        String tenant = uniqueTenant();
        Target explicitTarget = createRelease(tenant, ACTOR, "insurance-core");
        Target workspaceTarget = createRelease(tenant, ACTOR, "insurance-core");
        actor(tenant, ACTOR);
        bindingService.createWorkspaceDefault(
                workspaceTarget.projectReleaseId(), workspaceTarget.projectReleaseDigest(),
                workspaceTarget.ontologyId(), workspaceTarget.ontologyReleaseId(),
                workspaceTarget.ontologyReleaseDigest(), null, null);
        String selection = """
                {"projectReleaseId":"%s","projectReleaseDigest":"%s","ontologyId":"%s",
                 "ontologyReleaseId":"%s","ontologyReleaseDigest":"%s"}
                """.formatted(explicitTarget.projectReleaseId(), explicitTarget.projectReleaseDigest(),
                explicitTarget.ontologyId(), explicitTarget.ontologyReleaseId(),
                explicitTarget.ontologyReleaseDigest());

        mockMvc.perform(post("/api/v1/ontology-bindings/resolve")
                        .header("Authorization", "Bearer " + token(tenant))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"perRunSelection\":" + selection
                                + ",\"legacyProcessSelection\":" + selection + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bindingSource").value("EXPLICIT_RUN"))
                .andExpect(jsonPath("$.bindingId").doesNotExist())
                .andExpect(jsonPath("$.projectReleaseId").value(explicitTarget.projectReleaseId()));

        String conflicting = """
                {"perRunSelection":%s,
                 "legacyProcessSelection":{"projectReleaseId":"%s","ontologyId":"%s"}}
                """.formatted(selection, workspaceTarget.projectReleaseId(),
                workspaceTarget.ontologyId());
        mockMvc.perform(post("/api/v1/ontology-bindings/resolve")
                        .header("Authorization", "Bearer " + token(tenant))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(conflicting))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BINDING_AMBIGUOUS"))
                .andExpect(jsonPath("$.diagnostics[?(@.code == 'BINDING_AMBIGUOUS')]").isNotEmpty());
    }

    @Test
    void revokedBindingFailsClosedAndDoesNotUseLegacyActive() throws Exception {
        String tenant = uniqueTenant();
        Target target = createRelease(tenant, ACTOR, "insurance-core");
        insertActiveLegacyRelease(tenant, "legacy-ontology", "legacy-release-1");
        actor(tenant, ACTOR);
        OntologyBindingRevision created = bindingService.createWorkspaceDefault(
                target.projectReleaseId(), target.projectReleaseDigest(), target.ontologyId(),
                target.ontologyReleaseId(), target.ontologyReleaseDigest(), null, null);
        bindingService.revokeBinding(created.bindingId(), 1, "retire");

        mockMvc.perform(post("/api/v1/ontology-bindings/resolve")
                        .header("Authorization", "Bearer " + token(tenant))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"legacyDefaultOntologyId\":\"legacy-ontology\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BINDING_REVOKED"))
                .andExpect(jsonPath("$.diagnostics[?(@.code == 'BINDING_REVOKED')]").isNotEmpty())
                .andExpect(jsonPath("$.diagnostics[?(@.source == 'LEGACY_ACTIVE_DEFAULT')]").isEmpty());
    }

    @Test
    void foreignTenantExplicitCandidateIsRedactedWithoutIdentityLeakage() throws Exception {
        String ownerTenant = uniqueTenant();
        String callerTenant = uniqueTenant();
        Target foreign = createRelease(ownerTenant, ACTOR, "insurance-core");
        insertActiveLegacyRelease(callerTenant, "legacy-ontology", "legacy-release-1");

        String body = """
                {"legacyDefaultOntologyId":"legacy-ontology",
                 "perRunSelection":{"projectReleaseId":"%s","projectReleaseDigest":"%s",
                   "ontologyId":"%s","ontologyReleaseId":"%s","ontologyReleaseDigest":"%s"}}
                """.formatted(foreign.projectReleaseId(), foreign.projectReleaseDigest(),
                foreign.ontologyId(), foreign.ontologyReleaseId(), foreign.ontologyReleaseDigest());
        MvcResult result = mockMvc.perform(post("/api/v1/ontology-bindings/resolve")
                        .header("Authorization", "Bearer " + token(callerTenant))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BINDING_PROJECT_RELEASE_NOT_FOUND"))
                .andExpect(jsonPath("$.diagnostics[0].visibility").value("REDACTED"))
                .andExpect(jsonPath("$.diagnostics[0].outcome").value("UNAVAILABLE"))
                .andExpect(jsonPath("$.diagnostics[0].code").value("CANDIDATE_UNAVAILABLE"))
                .andExpect(jsonPath("$.diagnostics[0].projectReleaseId").doesNotExist())
                .andReturn();
        String response = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(response)
                .doesNotContain(foreign.projectReleaseId())
                .doesNotContain(foreign.projectReleaseDigest())
                .doesNotContain(foreign.ontologyReleaseId())
                .doesNotContain(foreign.ontologyReleaseDigest());
    }

    @Test
    void missingTargetAndDigestMismatchFailClosedWithStableDiagnostics() throws Exception {
        String tenant = uniqueTenant();
        Target target = createRelease(tenant, ACTOR, "insurance-core");
        String mismatched = """
                {"perRunSelection":{"projectReleaseId":"%s","projectReleaseDigest":"sha256:%s",
                  "ontologyId":"%s","ontologyReleaseId":"%s","ontologyReleaseDigest":"%s"}}
                """.formatted(target.projectReleaseId(), "f".repeat(64), target.ontologyId(),
                target.ontologyReleaseId(), target.ontologyReleaseDigest());
        mockMvc.perform(post("/api/v1/ontology-bindings/resolve")
                        .header("Authorization", "Bearer " + token(tenant))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mismatched))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BINDING_DIGEST_MISMATCH"))
                .andExpect(jsonPath("$.diagnostics[0].code").value("BINDING_DIGEST_MISMATCH"));

        String missing = """
                {"perRunSelection":{"projectReleaseId":"release-missing","ontologyId":"insurance-core"}}
                """;
        mockMvc.perform(post("/api/v1/ontology-bindings/resolve")
                        .header("Authorization", "Bearer " + token(tenant))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(missing))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("BINDING_PROJECT_RELEASE_NOT_FOUND"))
                .andExpect(jsonPath("$.diagnostics[0].visibility").value("REDACTED"))
                .andExpect(jsonPath("$.diagnostics[0].code").value("CANDIDATE_UNAVAILABLE"));
    }

    @Test
    void legacyActiveDefaultResolvesOnlyWhenNoPersistentBindingExists() throws Exception {
        String tenant = uniqueTenant();
        insertActiveLegacyRelease(tenant, "legacy-ontology", "legacy-release-1");

        mockMvc.perform(post("/api/v1/ontology-bindings/resolve")
                        .header("Authorization", "Bearer " + token(tenant))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"legacyDefaultOntologyId\":\"legacy-ontology\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bindingSource").value("LEGACY_ACTIVE_DEFAULT"))
                .andExpect(jsonPath("$.bindingId").doesNotExist())
                .andExpect(jsonPath("$.ontologyId").value("legacy-ontology"))
                .andExpect(jsonPath("$.ontologyReleaseId").value("legacy-release-1"))
                .andExpect(jsonPath("$.diagnostics[2].outcome").value("SELECTED"));
    }

    private String token(String tenantId) {
        return new ServiceTokenMinter(JWT_SECRET).mint(tenantId, "synflux-extraction");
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
        String projectId = "project:binding-api-" + UUID.randomUUID();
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
        return "binding-api-tenant-" + UUID.randomUUID();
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
