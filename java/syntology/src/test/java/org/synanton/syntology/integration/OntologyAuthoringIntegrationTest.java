package org.synanton.syntology.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.synanton.common.jwt.SubjectAssertion;
import org.synanton.common.tenant.TenantContext;
import org.synanton.syntology.app.SyntologyApplication;
import org.synanton.syntology.domain.model.OntologyVersion;
import org.synanton.syntology.domain.model.ontology.OntologyDraft;
import org.synanton.syntology.domain.model.ontology.OntologyDraftClass;
import org.synanton.syntology.domain.model.ontology.OntologyDraftConstraint;
import org.synanton.syntology.domain.model.ontology.OntologyDraftContent;
import org.synanton.syntology.domain.model.ontology.OntologyDraftProperty;
import org.synanton.syntology.domain.port.out.MetadataRepository;
import org.synanton.syntology.domain.port.out.OntologyAdapter;
import org.synanton.syntology.domain.service.OntologyAuthoringConflictException;
import org.synanton.syntology.domain.service.OntologyDraftNotFoundException;
import org.synanton.syntology.domain.service.OntologyDraftService;
import org.synanton.syntology.domain.service.OntologyDraftValidationException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = SyntologyApplication.class, properties = "syntology.auth.enabled=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OntologyAuthoringIntegrationTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String JWT_SECRET = "dev-secret-at-least-32-bytes-long!!";
    private static final String TENANT = "ontology-authoring-a";
    private static final String ACTOR = "actor:owner";

    @Autowired
    private OntologyDraftService draftService;
    @Autowired
    private MetadataRepository metadataRepository;
    @Autowired
    private OntologyAdapter ontologyAdapter;
    @Autowired
    private MockMvc mockMvc;

    @AfterEach
    void clearContext() {
        TenantContext.clear();
    }

    @Test
    void catalogAndDraftLifecycle_preservesPublishedReleases() throws Exception {
        String tenant = uniqueTenant();
        String ontologyId = "ontology:claims-" + UUID.randomUUID();
        OntologyVersion supplyRelease = insertRelease(tenant, "supply-chain", "1.0.0", "Supply Chain", "a");
        OntologyVersion itBooksRelease = insertRelease(tenant, "it-books", "v1", "IT Books", "b");
        actor(tenant, ACTOR);

        MvcResult created = mockMvc.perform(post("/api/v1/ontologies")
                        .header("Authorization", "Bearer " + token(tenant, ACTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(ontologyId, validContent("Claims Ontology")).toString()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ontologyId").value(ontologyId))
                .andExpect(jsonPath("$.name").value("Claims Ontology"))
                .andExpect(jsonPath("$.revision").value(1))
                .andExpect(jsonPath("$.ownerActorId").value(ACTOR))
                .andExpect(jsonPath("$.classes.length()").value(3))
                .andExpect(jsonPath("$.properties[0].domain").value("urn:claims:Vehicle"))
                .andExpect(jsonPath("$.properties[0].range").value("urn:claims:Time"))
                .andExpect(jsonPath("$.properties[0].constraints.length()").value(4))
                .andReturn();
        assertThat(created.getResponse().getHeader("Location"))
                .isEqualTo("/api/v1/ontologies/" + ontologyId + "/draft");

        mockMvc.perform(get("/api/v1/ontologies")
                        .header("Authorization", "Bearer " + token(tenant, ACTOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[?(@.ontologyId == '" + ontologyId + "')].status").value("DRAFT"))
                .andExpect(jsonPath("$[?(@.ontologyId == '" + ontologyId + "')].draft.revision").value(1))
                .andExpect(jsonPath("$[?(@.ontologyId == 'supply-chain')].status").value("ACTIVE"))
                .andExpect(jsonPath("$[?(@.ontologyId == 'supply-chain')].activeRelease.releaseId")
                        .value(supplyRelease.releaseId()))
                .andExpect(jsonPath("$[?(@.ontologyId == 'it-books')].activeRelease.releaseId")
                        .value(itBooksRelease.releaseId()));

        actor(tenant, ACTOR);
        OntologyDraft updated = draftService.updateDraft(
                ontologyId, 1, new OntologyDraftContent(
                        "Claims Ontology Edited", "Edited description",
                        List.of("urn:claims:namespace:"),
                        validClasses(), validProperties("Edited property label")));
        assertThat(updated.revision()).isEqualTo(2);
        assertThat(updated.name()).isEqualTo("Claims Ontology Edited");
        assertThat(updated.classes())
                .filteredOn(entry -> entry.uri().equals("urn:claims:Vehicle"))
                .singleElement()
                .extracting(OntologyDraftClass::aliases)
                .isEqualTo(List.of("Policy Vehicle"));

        mockMvc.perform(get("/api/v1/ontologies/{ontologyId}", ontologyId)
                        .header("Authorization", "Bearer " + token(tenant, ACTOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Claims Ontology Edited"))
                .andExpect(jsonPath("$.draft.revision").value(2))
                .andExpect(jsonPath("$.namespaces[0]").value("urn:claims:namespace:"));
        mockMvc.perform(get("/api/v1/ontologies/{ontologyId}/draft", ontologyId)
                        .header("Authorization", "Bearer " + token(tenant, ACTOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(2))
                .andExpect(jsonPath("$.classes[?(@.uri == 'urn:claims:Vehicle')].aliases[0]")
                        .value("Policy Vehicle"));

        mockMvc.perform(put("/api/v1/ontologies/{ontologyId}/draft", ontologyId)
                        .header("Authorization", "Bearer " + token(tenant, ACTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateBody(1, validContent("Stale Update")).toString()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RESOURCE_CONFLICT"));

        assertThat(metadataRepository.findActive(tenant, "supply-chain")).contains(supplyRelease);
        assertThat(metadataRepository.findActive(tenant, "it-books")).contains(itBooksRelease);
        assertThat(metadataRepository.findAll(tenant)).containsExactlyInAnyOrder(supplyRelease, itBooksRelease);
    }

    @Test
    void draftRetrievalAndEdits_validateClassesPropertiesAliasesAnnotationsReferencesAndConstraints() {
        String tenant = uniqueTenant();
        String ontologyId = "ontology:invalid-" + UUID.randomUUID();
        actor(tenant, ACTOR);
        OntologyDraft draft = draftService.createOntologyDraft(ontologyId, validContent("Valid Draft"));
        assertThat(draft.revision()).isEqualTo(1);

        OntologyDraftContent invalid = new OntologyDraftContent(
                " ",
                "x",
                List.of("not-a-uri", "urn:valid:", "urn:valid:"),
                List.of(
                        new OntologyDraftClass("urn:dup", "", List.of("Alias", "alias"), List.of(),
                                Map.of("", "value", "note", " ")),
                        new OntologyDraftClass("urn:dup", "Duplicate", List.of(), List.of("urn:missing"),
                                Map.of()),
                        new OntologyDraftClass("urn:cycle-a", "Cycle A", List.of(), List.of("urn:cycle-b"),
                                Map.of()),
                        new OntologyDraftClass("urn:cycle-b", "Cycle B", List.of(), List.of("urn:cycle-a"),
                                Map.of())),
                List.of(
                        new OntologyDraftProperty("urn:dup", "Property", List.of(), "urn:missing-domain",
                                "urn:missing-range", Map.of(),
                                List.of(new OntologyDraftConstraint("unsupported-kind", "x"),
                                        new OntologyDraftConstraint("datatype", "binary"),
                                        new OntologyDraftConstraint("minCount", "5"),
                                        new OntologyDraftConstraint("maxCount", "2"),
                                        new OntologyDraftConstraint("minCount", "-1")))));

        assertThatThrownBy(() -> draftService.updateDraft(ontologyId, 1, invalid))
                .isInstanceOfSatisfying(OntologyDraftValidationException.class, failure ->
                        assertThat(failure.diagnostics()).extracting(diagnostic -> diagnostic.code())
                                .contains("name_required", "invalid_namespace", "duplicate_namespace",
                                        "duplicate_term_uri", "label_required", "duplicate_alias",
                                        "invalid_annotation_key", "invalid_annotation_value",
                                        "unknown_supertype", "class_cycle", "unknown_domain_class",
                                        "unknown_range_class", "unsupported_constraint",
                                        "unsupported_datatype", "invalid_constraint_range"));
        assertThat(draftService.getDraft(ontologyId).revision()).isEqualTo(1);
        assertThat(draftService.getDraft(ontologyId).name()).isEqualTo("Valid Draft");
    }

    @Test
    void invalidDraftEditApi_returnsStructuredProblemDiagnosticsWithoutWriting() throws Exception {
        String tenant = uniqueTenant();
        String ontologyId = "ontology:invalid-api-" + UUID.randomUUID();
        actor(tenant, ACTOR);
        draftService.createOntologyDraft(ontologyId, validContent("Valid API Draft"));
        OntologyDraftContent invalid = new OntologyDraftContent(
                "", "invalid", List.of("not-a-uri"), List.of(), List.of());

        mockMvc.perform(put("/api/v1/ontologies/{ontologyId}/draft", ontologyId)
                        .header("Authorization", "Bearer " + token(tenant, ACTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateBody(1, invalid).toString()))
                .andExpect(status().isBadRequest())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("ONTOLOGY_DRAFT_INVALID"))
                .andExpect(jsonPath("$.details.diagnostics[?(@.code == 'name_required')].path")
                        .value(org.hamcrest.Matchers.hasItem("/name")))
                .andExpect(jsonPath("$.details.diagnostics[?(@.code == 'invalid_namespace')].path")
                        .value(org.hamcrest.Matchers.hasItem("/namespaces/0")))
                .andExpect(jsonPath("$.request_id").isNotEmpty());

        ObjectNode unknownField = updateBody(1, validContent("Changed"));
        unknownField.put("tenantId", "attacker-tenant");
        mockMvc.perform(put("/api/v1/ontologies/{ontologyId}/draft", ontologyId)
                        .header("Authorization", "Bearer " + token(tenant, ACTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(unknownField.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(put("/api/v1/ontologies/{ontologyId}/draft", ontologyId)
                        .header("Authorization", "Bearer " + token(tenant, ACTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(updateBody(0, validContent("Zero Revision")).toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        ObjectNode blankDomain = updateBody(1, validContent("Blank Domain"));
        ((ObjectNode) blankDomain.withArray("properties").get(0)).put("domain", "");
        mockMvc.perform(put("/api/v1/ontologies/{ontologyId}/draft", ontologyId)
                        .header("Authorization", "Bearer " + token(tenant, ACTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(blankDomain.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ONTOLOGY_DRAFT_INVALID"))
                .andExpect(jsonPath("$.details.diagnostics[?(@.code == 'invalid_class_reference')].path")
                        .value(org.hamcrest.Matchers.hasItem("/properties/0/domain")));

        actor(tenant, ACTOR);
        assertThat(draftService.getDraft(ontologyId).revision()).isEqualTo(1);
    }

    @Test
    void concurrentDraftUpdates_casRejectsStaleWriterWithoutSilentOverwrite() throws Exception {
        String tenant = uniqueTenant();
        String ontologyId = "ontology:concurrent-" + UUID.randomUUID();
        actor(tenant, ACTOR);
        draftService.createOntologyDraft(ontologyId, validContent("Base"));
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<String>> attempts = List.of(
                    executor.submit(() -> concurrentUpdate(tenant, ontologyId, "Writer A", start)),
                    executor.submit(() -> concurrentUpdate(tenant, ontologyId, "Writer B", start)));
            start.countDown();
            assertThat(List.of(attempts.get(0).get(), attempts.get(1).get()))
                    .containsExactlyInAnyOrder("updated", "conflict");
        } finally {
            executor.shutdownNow();
        }
        OntologyDraft current = draftService.getDraft(ontologyId);
        assertThat(current.revision()).isEqualTo(2);
        assertThat(current.name()).isIn("Writer A", "Writer B");
    }

    @Test
    void tenantAndOwnerAuthorization_deniesForeignActorsAndTenants() throws Exception {
        String tenantA = uniqueTenant();
        String tenantB = uniqueTenant();
        String ontologyId = "ontology:private-" + UUID.randomUUID();
        actor(tenantA, ACTOR);
        draftService.createOntologyDraft(ontologyId, validContent("Private Draft"));

        actor(tenantA, "actor:other");
        assertThatThrownBy(() -> draftService.getDraft(ontologyId))
                .isInstanceOf(OntologyDraftNotFoundException.class);
        assertThatThrownBy(() -> draftService.updateDraft(ontologyId, 1, validContent("Hijack")))
                .isInstanceOf(OntologyDraftNotFoundException.class);
        mockMvc.perform(get("/api/v1/ontologies/{ontologyId}/draft", ontologyId)
                        .header("Authorization", "Bearer " + token(tenantA, "actor:other")))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/ontologies")
                        .header("Authorization", "Bearer " + token(tenantA, "actor:other")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(post("/api/v1/ontologies")
                        .header("Authorization", "Bearer " + token(tenantA, "actor:other"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createBody(ontologyId, validContent("Hidden Collision")).toString()))
                .andExpect(status().isNotFound());

        actor(tenantB, ACTOR);
        assertThatThrownBy(() -> draftService.getDraft(ontologyId))
                .isInstanceOf(OntologyDraftNotFoundException.class);
        mockMvc.perform(get("/api/v1/ontologies/{ontologyId}", ontologyId)
                        .header("Authorization", "Bearer " + token(tenantB, ACTOR)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/ontologies/{ontologyId}/draft", ontologyId)
                        .header("Authorization", "Bearer " + token(tenantB, ACTOR)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/ontologies")
                        .header("Authorization", "Bearer " + token(tenantB, ACTOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        TenantContext.clear();
        assertThatThrownBy(() -> draftService.getDraft(ontologyId))
                .isInstanceOf(RuntimeException.class);
        mockMvc.perform(get("/api/v1/ontologies"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void draftForExistingRelease_isAdditiveAndLeavesReleasesAndBindingsUntouched() throws Exception {
        String tenant = uniqueTenant();
        String ontologyId = "ontology:existing-" + UUID.randomUUID();
        OntologyVersion release = insertRelease(tenant, ontologyId, "1.0.0", "Existing Release", "c");
        actor(tenant, ACTOR);

        mockMvc.perform(post("/api/v1/ontologies/{ontologyId}/draft", ontologyId)
                        .header("Authorization", "Bearer " + token(tenant, ACTOR))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createDraftBody(validContent("New Draft"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.ontologyId").value(ontologyId))
                .andExpect(jsonPath("$.revision").value(1))
                .andExpect(jsonPath("$.ownerActorId").value(ACTOR));
        actor(tenant, ACTOR);
        OntologyDraft draft = draftService.getDraft(ontologyId);
        assertThat(draft.revision()).isEqualTo(1);
        assertThat(draft.ownerActorId()).isEqualTo(ACTOR);
        assertThat(draftService.getDraft(ontologyId)).isEqualTo(draft);
        assertThat(draftService.updateDraft(ontologyId, 1, validContent("Published Draft"))
                .revision()).isEqualTo(2);

        assertThat(metadataRepository.findActive(tenant, ontologyId)).contains(release);
        assertThat(metadataRepository.findByReleaseId(tenant, release.releaseId())).contains(release);
        assertThat(metadataRepository.findAll(tenant)).containsExactly(release);
        assertThatThrownBy(() -> draftService.createDraftForExisting(ontologyId, validContent("Duplicate")))
                .isInstanceOf(OntologyAuthoringConflictException.class);
    }

    private String concurrentUpdate(String tenant, String ontologyId, String name, CountDownLatch start) {
        actor(tenant, ACTOR);
        try {
            start.await();
            try {
                draftService.updateDraft(ontologyId, 1, validContent(name));
                return "updated";
            } catch (OntologyAuthoringConflictException conflict) {
                return "conflict";
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        } finally {
            TenantContext.clear();
        }
    }

    private OntologyVersion insertRelease(
            String tenant, String ontologyId, String version, String label, String digestSeed) {
        String digest = (digestSeed + "0".repeat(64)).substring(0, 64);
        UUID versionId = UUID.randomUUID();
        String uniqueVersion = version + "-" + versionId.toString().substring(0, 8);
        OntologyVersion release = new OntologyVersion(
                versionId, tenant, uniqueVersion, label, label + " description",
                "/graph/" + tenant + "/" + uniqueVersion, "ACTIVE", Instant.now(),
                "release:" + versionId, digest, ontologyId);
        String namespace = "http://example.test/" + ontologyId + "#";
        ontologyAdapter.persistTurtle(tenant, uniqueVersion, ("""
                @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
                <%sThing> a rdfs:Class ; rdfs:label "Thing" .
                """.formatted(namespace)).getBytes(StandardCharsets.UTF_8));
        metadataRepository.insert(release);
        return metadataRepository.findByVersion(tenant, uniqueVersion).orElseThrow();
    }

    private static OntologyDraftContent validContent(String name) {
        return new OntologyDraftContent(
                name,
                "Draft description",
                List.of("urn:claims:namespace:"),
                validClasses(),
                validProperties("tested every"));
    }

    private static List<OntologyDraftClass> validClasses() {
        return List.of(
                new OntologyDraftClass("urn:claims:Thing", "Thing", List.of(), List.of(), Map.of()),
                new OntologyDraftClass("urn:claims:Vehicle", "Vehicle", List.of("Policy Vehicle"),
                        List.of("urn:claims:Thing"), Map.of("preferredLabel", "Vehicle")),
                new OntologyDraftClass("urn:claims:Time", "Time", List.of(), List.of("urn:claims:Thing"),
                        Map.of()));
    }

    private static List<OntologyDraftProperty> validProperties(String label) {
        return List.of(new OntologyDraftProperty(
                "urn:claims:testedEvery", label, List.of("tested every"),
                "urn:claims:Vehicle", "urn:claims:Time",
                Map.of("definition", "Testing interval"),
                List.of(
                        new OntologyDraftConstraint("datatype", "string"),
                        new OntologyDraftConstraint("minCount", "0"),
                        new OntologyDraftConstraint("maxCount", "1"),
                        new OntologyDraftConstraint("allowedValue", "every fifth cycle"))));
    }

    private static ObjectNode createBody(String ontologyId, OntologyDraftContent content) {
        ObjectNode body = MAPPER.valueToTree(content);
        body.put("ontologyId", ontologyId);
        return body;
    }

    private static String createDraftBody(OntologyDraftContent content) {
        return MAPPER.valueToTree(content).toString();
    }

    private static ObjectNode updateBody(long expectedRevision, OntologyDraftContent content) {
        ObjectNode body = MAPPER.valueToTree(content);
        body.put("expectedRevision", expectedRevision);
        return body;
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
        return "ontology-tenant-" + UUID.randomUUID();
    }
}
