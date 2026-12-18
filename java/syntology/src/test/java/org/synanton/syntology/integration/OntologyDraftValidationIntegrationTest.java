package org.synanton.syntology.integration;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.synanton.common.jwt.SubjectAssertion;
import org.synanton.common.tenant.TenantContext;
import org.synanton.syntology.app.SyntologyApplication;
import org.synanton.syntology.domain.model.ontology.OntologyDraft;
import org.synanton.syntology.domain.model.ontology.OntologyDraftClass;
import org.synanton.syntology.domain.model.ontology.OntologyDraftContent;
import org.synanton.syntology.domain.model.ontology.OntologyDraftProperty;
import org.synanton.syntology.domain.model.ontology.OntologyDraftValidationOutcome;
import org.synanton.syntology.domain.model.ontology.OntologyDraftSnapshot;
import org.synanton.syntology.domain.model.ontology.OntologyDraftValidationRun;
import org.synanton.syntology.domain.port.out.OntologyDraftRepository;
import org.synanton.syntology.domain.service.OntologyAuthoringConflictException;
import org.synanton.syntology.domain.service.OntologyDraftNotFoundException;
import org.synanton.syntology.domain.service.OntologyDraftService;
import org.synanton.syntology.domain.service.OntologyDraftValidationRunNotFoundException;
import org.synanton.syntology.domain.service.OntologyDraftValidationExecutor;
import org.synanton.syntology.domain.service.OntologyDraftValidationService;
import org.synanton.syntology.domain.service.OntologyDraftValidationWorker;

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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = SyntologyApplication.class, properties = {
        "syntology.auth.enabled=true"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OntologyDraftValidationIntegrationTest {
    private static final String JWT_SECRET = "dev-secret-at-least-32-bytes-long!!";
    private static final String ACTOR = "actor:validator";

    @Autowired
    private OntologyDraftService draftService;
    @Autowired
    private OntologyDraftValidationService validationService;
    @Autowired
    private OntologyDraftValidationWorker worker;
    @Autowired
    private OntologyDraftValidationExecutor executor;
    @Autowired
    private OntologyDraftRepository draftRepository;
    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void clearValidationRuns() {
        jdbcTemplate.update("DELETE FROM syntology.ontology_draft_validation_runs");
    }

    @AfterEach
    void clearContext() {
        TenantContext.clear();
    }

    @Test
    void submitValidationRunsAsynchronouslyAndKeepsExactSnapshotEvidence() throws Exception {
        String tenant = uniqueTenant();
        String ontologyId = "ontology:validation-" + UUID.randomUUID();
        actor(tenant, ACTOR);
        draftService.createOntologyDraft(ontologyId, validContent("Revision One", "Thing"));
        String token = token(tenant, ACTOR);

        MvcResult submitted = mockMvc.perform(post(
                                "/api/v1/ontologies/{ontologyId}/draft/validations", ontologyId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"draftRevision\":1}"))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Location",
                        org.hamcrest.Matchers.containsString("/draft/validations/validation:")))
                .andExpect(jsonPath("$.outcome").value("QUEUED"))
                .andExpect(jsonPath("$.ontologyId").value(ontologyId))
                .andExpect(jsonPath("$.draftRevision").value(1))
                .andExpect(jsonPath("$.draftOwnerActorId").value(ACTOR))
                .andExpect(jsonPath("$.validatorVersion")
                        .value(OntologyDraftValidationService.VALIDATOR_VERSION))
                .andExpect(jsonPath("$.contentDigest").value(
                        org.hamcrest.Matchers.matchesPattern("^sha256:[0-9a-f]{64}$")))
                .andExpect(jsonPath("$.snapshot.name").value("Revision One"))
                .andExpect(jsonPath("$.diagnostics.length()").value(0))
                .andReturn();
        String runId = com.jayway.jsonpath.JsonPath.read(
                submitted.getResponse().getContentAsString(), "$.validationRunId");

        mockMvc.perform(post("/api/v1/ontologies/{ontologyId}/draft/validations", ontologyId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"draftRevision\":1}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.validationRunId").value(runId))
                .andExpect(jsonPath("$.outcome").value("QUEUED"));
        mockMvc.perform(post("/api/v1/ontologies/{ontologyId}/draft/validations", ontologyId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"draftRevision\":1.9}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/ontologies/{ontologyId}/draft/validations", ontologyId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"draftRevision\":1,\"tenantId\":\"other\"}"))
                .andExpect(status().isBadRequest());

        assertThat(worker.processNext()).isTrue();
        assertThat(worker.processNext()).isFalse();
        actor(tenant, ACTOR);
        OntologyDraftValidationRun succeeded = validationService.getRun(ontologyId, runId);
        assertThat(succeeded.outcome()).isEqualTo(OntologyDraftValidationOutcome.SUCCEEDED);
        assertThat(succeeded.diagnostics()).isEmpty();
        assertThat(succeeded.resultDigest()).startsWith("sha256:");
        assertThat(succeeded.startedAt()).isNotNull();
        assertThat(succeeded.completedAt()).isNotNull();
        assertThat(succeeded.attemptCount()).isEqualTo(1);
        assertThat(succeeded.contentDigest())
                .isEqualTo(validationService.contentDigest(succeeded.snapshot()));
        String originalResultDigest = succeeded.resultDigest();

        mockMvc.perform(get("/api/v1/ontologies/{ontologyId}/draft/validations/{runId}",
                                ontologyId, runId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("SUCCEEDED"))
                .andExpect(jsonPath("$.snapshot.name").value("Revision One"))
                .andExpect(jsonPath("$.resultDigest").isNotEmpty());

        actor(tenant, ACTOR);
        OntologyDraft updated = draftService.updateDraft(
                ontologyId, 1, validContent("Revision Two", "Thing Two"));
        assertThat(updated.revision()).isEqualTo(2);
        actor(tenant, ACTOR);
        assertThat(validationService.getRun(ontologyId, runId)).isEqualTo(succeeded);
        assertThat(validationService.getRun(ontologyId, runId).snapshot().name())
                .isEqualTo("Revision One");
        assertThat(validationService.getRun(ontologyId, runId).resultDigest())
                .isEqualTo(originalResultDigest);

        mockMvc.perform(post("/api/v1/ontologies/{ontologyId}/draft/validations", ontologyId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"draftRevision\":1}"))
                .andExpect(status().isConflict());
        MvcResult secondSubmit = mockMvc.perform(post(
                                "/api/v1/ontologies/{ontologyId}/draft/validations", ontologyId)
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"draftRevision\":2}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.draftRevision").value(2))
                .andReturn();
        String secondRunId = com.jayway.jsonpath.JsonPath.read(
                secondSubmit.getResponse().getContentAsString(), "$.validationRunId");
        assertThat(secondRunId).isNotEqualTo(runId);
        assertThat(worker.processNext()).isTrue();
        actor(tenant, ACTOR);
        OntologyDraftValidationRun secondRun = validationService.getRun(ontologyId, secondRunId);
        assertThat(secondRun.outcome()).isEqualTo(OntologyDraftValidationOutcome.SUCCEEDED);
        assertThat(secondRun.snapshot().draftRevision()).isEqualTo(2);
        assertThat(secondRun.contentDigest()).isNotEqualTo(succeeded.contentDigest());
        assertThat(secondRun.resultDigest()).isNotEqualTo(originalResultDigest);
        assertThat(validationService.listRuns(ontologyId)).hasSize(2);
    }

    @Test
    void queuedSnapshotSurvivesDraftEditAndInvalidSnapshotProducesFailedDiagnostics() {
        String tenant = uniqueTenant();
        String ontologyId = "ontology:validation-edit-" + UUID.randomUUID();
        actor(tenant, ACTOR);
        draftService.createOntologyDraft(ontologyId, validContent("Queued Revision", "Thing"));
        OntologyDraftValidationRun queued = validationService.submit(ontologyId, 1);
        assertThat(queued.outcome()).isEqualTo(OntologyDraftValidationOutcome.QUEUED);

        actor(tenant, ACTOR);
        draftService.updateDraft(ontologyId, 1, validContent("Newer Revision", "Thing Two"));
        assertThat(worker.processNext()).isTrue();
        actor(tenant, ACTOR);
        OntologyDraftValidationRun completed = validationService.getRun(
                ontologyId, queued.validationRunId());
        assertThat(completed.outcome()).isEqualTo(OntologyDraftValidationOutcome.SUCCEEDED);
        assertThat(completed.draftRevision()).isEqualTo(1);
        assertThat(completed.snapshot().name()).isEqualTo("Queued Revision");
        assertThat(completed.contentDigest()).isEqualTo(queued.contentDigest());

        String invalidOntologyId = "ontology:validation-invalid-" + UUID.randomUUID();
        OntologyDraft invalid = new OntologyDraft(
                tenant, invalidOntologyId, ACTOR, 1, "Invalid", "",
                List.of("urn:invalid:namespace:"),
                List.of(new OntologyDraftClass("urn:invalid:Thing", "", List.of(),
                        List.of("urn:invalid:Missing"), Map.of())),
                List.of(new OntologyDraftProperty(
                        "urn:invalid:noDomain", "No domain", List.of(), null, null, Map.of(),
                        List.of(new org.synanton.syntology.domain.model.ontology.OntologyDraftConstraint(
                                "minCount", "1")))),
                ACTOR, ACTOR, Instant.now(), Instant.now());
        assertThat(draftRepository.insertDraft(invalid)).isTrue();
        actor(tenant, ACTOR);
        OntologyDraftValidationRun invalidQueued = validationService.submit(invalidOntologyId, 1);
        assertThat(worker.processNext()).isTrue();
        actor(tenant, ACTOR);
        OntologyDraftValidationRun failed = validationService.getRun(
                invalidOntologyId, invalidQueued.validationRunId());
        assertThat(failed.outcome()).isEqualTo(OntologyDraftValidationOutcome.FAILED);
        assertThat(failed.resultDigest()).startsWith("sha256:");
        assertThat(failed.diagnostics()).extracting(diagnostic -> diagnostic.code())
                .contains("label_required", "unknown_supertype", "constraint_requires_domain");
        assertThat(failed.diagnostics()).allSatisfy(diagnostic -> {
            assertThat(diagnostic.path()).isNotBlank();
            assertThat(diagnostic.message()).isNotBlank();
            assertThat(diagnostic.remediation()).isNotBlank();
        });
        actor(tenant, ACTOR);
        OntologyDraftValidationRun replayed = validationService.submit(invalidOntologyId, 1);
        assertThat(replayed).isEqualTo(failed);
        assertThat(worker.processNext()).isFalse();
    }

    @Test
    void concurrentSubmissionsForSameSnapshotReturnOneRun() throws Exception {
        String tenant = uniqueTenant();
        String ontologyId = "ont:val-concurrent-" + UUID.randomUUID();
        actor(tenant, ACTOR);
        draftService.createOntologyDraft(ontologyId, validContent("Concurrent", "Thing"));
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<String>> attempts = List.of(
                    executor.submit(() -> submitConcurrently(tenant, ontologyId, start)),
                    executor.submit(() -> submitConcurrently(tenant, ontologyId, start)));
            start.countDown();
            assertThat(attempts.get(0).get()).isEqualTo(attempts.get(1).get());
        } finally {
            executor.shutdownNow();
        }
        actor(tenant, ACTOR);
        assertThat(validationService.listRuns(ontologyId)).hasSize(1);
        assertThat(worker.processNext()).isTrue();
        assertThat(worker.processNext()).isFalse();
    }

    @Test
    void shaclExecutionConcreteProbeDetectsUnsatisfiableConstraint() {
        OntologyDraftSnapshot snapshot = new OntologyDraftSnapshot(
                "ont:shacl-probe", 1, "SHACL Probe", "",
                List.of("urn:shacl:namespace:"),
                List.of(new OntologyDraftClass("urn:shacl:Thing", "Thing",
                        List.of(), List.of(), Map.of())),
                List.of(new OntologyDraftProperty(
                        "urn:shacl:flag", "flag", List.of(),
                        "urn:shacl:Thing", null, Map.of(),
                        List.of(new org.synanton.syntology.domain.model.ontology.OntologyDraftConstraint(
                                "datatype", "boolean"),
                                new org.synanton.syntology.domain.model.ontology.OntologyDraftConstraint(
                                        "minCount", "3")))));

        var diagnostics = executor.validate(snapshot);

        assertThat(diagnostics).extracting(diagnostic -> diagnostic.code())
                .contains("shacl_violation");
    }

    @Test
    void validationRunsEnforceOwnerAndTenantAuthorization() throws Exception {
        String tenantA = uniqueTenant();
        String tenantB = uniqueTenant();
        String ontologyId = "ontology:validation-auth-" + UUID.randomUUID();
        actor(tenantA, ACTOR);
        draftService.createOntologyDraft(ontologyId, validContent("Private", "Thing"));
        OntologyDraftValidationRun run = validationService.submit(ontologyId, 1);
        String tokenA = token(tenantA, ACTOR);

        actor(tenantA, "actor:other");
        assertThatThrownBy(() -> validationService.submit(ontologyId, 1))
                .isInstanceOf(OntologyDraftNotFoundException.class);
        assertThatThrownBy(() -> validationService.getRun(ontologyId, run.validationRunId()))
                .isInstanceOf(OntologyDraftValidationRunNotFoundException.class);
        assertThat(validationService.listRuns(ontologyId)).isEmpty();
        mockMvc.perform(get("/api/v1/ontologies/{ontologyId}/draft/validations/{runId}",
                                ontologyId, run.validationRunId())
                        .header("Authorization", "Bearer " + token(tenantA, "actor:other")))
                .andExpect(status().isNotFound());

        actor(tenantB, ACTOR);
        assertThatThrownBy(() -> validationService.submit(ontologyId, 1))
                .isInstanceOf(OntologyDraftNotFoundException.class);
        assertThatThrownBy(() -> validationService.getRun(ontologyId, run.validationRunId()))
                .isInstanceOf(OntologyDraftValidationRunNotFoundException.class);
        mockMvc.perform(get("/api/v1/ontologies/{ontologyId}/draft/validations", ontologyId)
                        .header("Authorization", "Bearer " + token(tenantB, ACTOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(get("/api/v1/ontologies/{ontologyId}/draft/validations", ontologyId)
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
        mockMvc.perform(post("/api/v1/ontologies/{ontologyId}/draft/validations", ontologyId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"draftRevision\":1}"))
                .andExpect(status().isUnauthorized());

        jdbcTemplate.update(
                "UPDATE syntology.ontology_draft_validation_runs SET draft_owner_actor_id = ? "
                        + "WHERE tenant_id = ? AND validation_run_id = ?",
                "actor:hijacker", tenantA, run.validationRunId());
        actor(tenantA, ACTOR);
        assertThatThrownBy(() -> validationService.submit(ontologyId, 1))
                .isInstanceOf(OntologyDraftNotFoundException.class);
    }

    private String submitConcurrently(String tenant, String ontologyId, CountDownLatch start) {
        actor(tenant, ACTOR);
        try {
            start.await();
            return validationService.submit(ontologyId, 1).validationRunId();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        } finally {
            TenantContext.clear();
        }
    }

    private static OntologyDraftContent validContent(String name, String className) {
        return new OntologyDraftContent(
                name, "description", List.of("urn:validation:namespace:"),
                List.of(
                        new OntologyDraftClass("urn:validation:Thing", className,
                                List.of("Alias"), List.of(), Map.of("note", "value")),
                        new OntologyDraftClass("urn:validation:Time", "Time",
                                List.of(), List.of(), Map.of())),
                List.of(new OntologyDraftProperty(
                        "urn:validation:testedEvery", "tested every", List.of(),
                        "urn:validation:Thing", "urn:validation:Time", Map.of(),
                        List.of(
                                new org.synanton.syntology.domain.model.ontology.OntologyDraftConstraint(
                                        "datatype", "string"),
                                new org.synanton.syntology.domain.model.ontology.OntologyDraftConstraint(
                                        "minCount", "0"),
                                new org.synanton.syntology.domain.model.ontology.OntologyDraftConstraint(
                                        "maxCount", "1"),
                                new org.synanton.syntology.domain.model.ontology.OntologyDraftConstraint(
                                        "allowedValue", "every fifth cycle")))));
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
        return "ontology-validation-" + UUID.randomUUID();
    }
}
