package org.synanton.syntology.integration;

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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.synanton.common.jwt.SubjectAssertion;
import org.synanton.common.tenant.TenantContext;
import org.synanton.syntology.app.SyntologyApplication;
import org.synanton.syntology.domain.model.OntologyVersion;
import org.synanton.syntology.domain.port.out.MetadataRepository;
import org.synanton.syntology.domain.service.OntologyDigest;
import org.synanton.syntology.domain.service.OntologyImportService;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = SyntologyApplication.class, properties = "syntology.auth.enabled=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OntologyImportIntegrationTest {
    private static final String JWT_SECRET = "dev-secret-at-least-32-bytes-long!!";
    private static final String ACTOR = "actor:importer";

    @Autowired
    private MetadataRepository metadataRepository;
    @Autowired
    private MockMvc mockMvc;

    @AfterEach
    void clearContext() {
        TenantContext.clear();
    }

    @Test
    void turtleImportCreatesAndUpdatesDraftWithoutChangingPublishedRelease() throws Exception {
        String tenant = uniqueTenant();
        String ontologyId = "ontology:turtle-" + UUID.randomUUID();
        OntologyVersion release = insertRelease(tenant, ontologyId, "Imported Release");
        String turtle = turtleOntology("Imported Turtle", "Turtle description");

        MvcResult created = mockMvc.perform(multipart(
                        "/api/v1/ontologies/{ontologyId}/draft/import", ontologyId)
                        .file(new MockMultipartFile("file", "ontology.ttl", "text/turtle",
                                turtle.getBytes(StandardCharsets.UTF_8)))
                        .param("format", "turtle")
                        .header("Authorization", "Bearer " + token(tenant, ACTOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.format").value("turtle"))
                .andExpect(jsonPath("$.sourceSha256")
                        .value(OntologyDigest.sha256(turtle.getBytes(StandardCharsets.UTF_8))))
                .andExpect(jsonPath("$.draft.ontologyId").value(ontologyId))
                .andExpect(jsonPath("$.draft.revision").value(1))
                .andExpect(jsonPath("$.draft.name").value("Imported Turtle"))
                .andExpect(jsonPath("$.draft.description").value("Turtle description"))
                .andExpect(jsonPath("$.draft.namespaces").isArray())
                .andExpect(jsonPath("$.draft.classes.length()").value(2))
                .andExpect(jsonPath("$.draft.classes[?(@.uri == 'http://example.test/ontology#Vehicle')].label")
                        .value("Vehicle"))
                .andExpect(jsonPath("$.draft.classes[?(@.uri == 'http://example.test/ontology#Vehicle')].aliases[0]")
                        .value("Policy Vehicle"))
                .andExpect(jsonPath("$['draft']['classes'][1]['annotations']['rdfs:comment']")
                        .value("A vehicle"))
                .andExpect(jsonPath("$.draft.properties[0].uri")
                        .value("http://example.test/ontology#testedEvery"))
                .andExpect(jsonPath("$.draft.properties[0].domain")
                        .value("http://example.test/ontology#Vehicle"))
                .andExpect(jsonPath("$.draft.properties[0].range")
                        .value("http://example.test/ontology#Thing"))
                .andReturn();
        assertThat(created.getResponse().getStatus()).isEqualTo(200);

        mockMvc.perform(multipart("/api/v1/ontologies/{ontologyId}/draft/import", ontologyId)
                        .file(new MockMultipartFile("file", "ontology.ttl", "text/turtle",
                                turtleOntology("Updated Turtle", "Updated").getBytes(StandardCharsets.UTF_8)))
                        .param("format", "turtle")
                        .header("Authorization", "Bearer " + token(tenant, ACTOR)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RESOURCE_CONFLICT"));

        mockMvc.perform(multipart("/api/v1/ontologies/{ontologyId}/draft/import", ontologyId)
                        .file(new MockMultipartFile("file", "ontology.ttl", "text/turtle",
                                turtleOntology("Updated Turtle", "Updated").getBytes(StandardCharsets.UTF_8)))
                        .param("format", "turtle")
                        .param("expectedRevision", "1")
                        .header("Authorization", "Bearer " + token(tenant, ACTOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.draft.revision").value(2))
                .andExpect(jsonPath("$.draft.name").value("Updated Turtle"));

        mockMvc.perform(multipart("/api/v1/ontologies/{ontologyId}/draft/import", ontologyId)
                        .file(new MockMultipartFile("file", "ontology.ttl", "text/turtle",
                                turtleOntology("Stale", "Stale").getBytes(StandardCharsets.UTF_8)))
                        .param("format", "turtle")
                        .param("expectedRevision", "1")
                        .header("Authorization", "Bearer " + token(tenant, ACTOR)))
                .andExpect(status().isConflict());

        assertThat(metadataRepository.findActive(tenant, ontologyId)).contains(release);
        assertThat(metadataRepository.findByReleaseId(tenant, release.releaseId())).contains(release);
        assertThat(metadataRepository.findAll(tenant)).containsExactly(release);
    }

    @Test
    void hclBundleImportMapsClassesNestedPropertiesRelationsAndDatatypes() throws Exception {
        String tenant = uniqueTenant();
        String ontologyId = "ontology:hcl-" + UUID.randomUUID();
        OntologyVersion release = insertRelease(tenant, ontologyId, "HCL Release");
        String hcl = """
                ontology "hcl-import" {
                  namespace   = "http://example.test/hcl#"
                  prefix      = "hx"
                  label       = "HCL Imported Ontology"
                  description = "HCL import description"
                }
                class "Thing" { label = "Thing" }
                class "Asset" {
                  label = "Asset"
                  super = ["Thing"]
                  property "code" {
                    path      = "hx:code"
                    datatype  = "xsd:string"
                    min_count = 1
                    max_count = 1
                  }
                }
                relation "refersTo" {
                  label  = "refers to"
                  domain = ["Asset"]
                  range  = ["Thing"]
                }
                """;
        MockMultipartFile bundle = new MockMultipartFile(
                "file", "schema-bundle.zip", "application/zip", zip(Map.of("schema.hcl", hcl)));

        mockMvc.perform(multipart("/api/v1/ontologies/{ontologyId}/draft/import", ontologyId)
                        .file(bundle)
                        .param("format", "hcl")
                        .header("Authorization", "Bearer " + token(tenant, ACTOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.format").value("hcl"))
                .andExpect(jsonPath("$.draft.revision").value(1))
                .andExpect(jsonPath("$.draft.name").value("HCL Imported Ontology"))
                .andExpect(jsonPath("$.draft.description").value("HCL import description"))
                .andExpect(jsonPath("$.draft.namespaces[0]").value("http://example.test/hcl#"))
                .andExpect(jsonPath("$.draft.classes[?(@.uri == 'http://example.test/hcl#Asset')].label")
                        .value("Asset"))
                .andExpect(jsonPath("$.draft.classes[?(@.uri == 'http://example.test/hcl#Asset')].superTypes[0]")
                        .value("http://example.test/hcl#Thing"))
                .andExpect(jsonPath("$.draft.properties[?(@.uri == 'http://example.test/hcl#code')].domain")
                        .value("http://example.test/hcl#Asset"))
                .andExpect(jsonPath("$.draft.properties[?(@.uri == 'http://example.test/hcl#code')].constraints[0].type")
                        .value("datatype"))
                .andExpect(jsonPath("$.draft.properties[?(@.uri == 'http://example.test/hcl#code')].constraints[0].value")
                        .value("string"))
                .andExpect(jsonPath("$.draft.properties[?(@.uri == 'http://example.test/hcl#refersTo')].domain")
                        .value("http://example.test/hcl#Asset"))
                .andExpect(jsonPath("$.draft.properties[?(@.uri == 'http://example.test/hcl#refersTo')].range")
                        .value("http://example.test/hcl#Thing"));

        String secondOntologyId = "ontology:hcl-single-" + UUID.randomUUID();
        insertRelease(tenant, secondOntologyId, "HCL Single Release");
        mockMvc.perform(multipart("/api/v1/ontologies/{ontologyId}/draft/import", secondOntologyId)
                        .file(new MockMultipartFile("file", "schema.hcl", "text/plain",
                                hcl.getBytes(StandardCharsets.UTF_8)))
                        .param("format", "hcl")
                        .header("Authorization", "Bearer " + token(tenant, ACTOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.draft.name").value("HCL Imported Ontology"))
                .andExpect(jsonPath("$.draft.classes.length()").value(2));
        assertThat(metadataRepository.findAll(tenant)).hasSize(2);
    }

    @Test
    void importFailuresReturnStructuredErrorsAndLeaveDraftAbsent() throws Exception {
        String tenant = uniqueTenant();
        String ontologyId = "ontology:invalid-import-" + UUID.randomUUID();
        OntologyVersion release = insertRelease(tenant, ontologyId, "Import Error Release");
        String token = token(tenant, ACTOR);

        mockMvc.perform(multipart("/api/v1/ontologies/{ontologyId}/draft/import", ontologyId)
                        .file(new MockMultipartFile("file", "ontology.json", "application/json", "{}".getBytes()))
                        .param("format", "json")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_IMPORT_FORMAT"))
                .andExpect(jsonPath("$.details.supportedFormats[0]").value("turtle"))
                .andExpect(jsonPath("$.details.supportedFormats[1]").value("hcl"));

        mockMvc.perform(multipart("/api/v1/ontologies/{ontologyId}/draft/import", ontologyId)
                        .file(new MockMultipartFile("file", "broken.ttl", "text/turtle",
                                "this is not turtle".getBytes(StandardCharsets.UTF_8)))
                        .param("format", "turtle")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ONTOLOGY_IMPORT_INVALID"))
                .andExpect(jsonPath("$.details.diagnostics[0].code").value("malformed_turtle"));

        String unsupportedConstruct = """
                @prefix ex: <http://example.test/unsupported#> .
                @prefix owl: <http://www.w3.org/2002/07/owl#> .
                ex:Thing a owl:Class .
                ex:Thing owl:equivalentClass ex:Other .
                """;
        mockMvc.perform(multipart("/api/v1/ontologies/{ontologyId}/draft/import", ontologyId)
                        .file(new MockMultipartFile("file", "unsupported.ttl", "text/turtle",
                                unsupportedConstruct.getBytes(StandardCharsets.UTF_8)))
                        .param("format", "turtle")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ONTOLOGY_IMPORT_INVALID"))
                .andExpect(jsonPath("$.details.diagnostics[?(@.code == 'unsupported_construct')].term")
                        .value(org.hamcrest.Matchers.hasItem("http://www.w3.org/2002/07/owl#equivalentClass")));

        String duplicateTerm = """
                @prefix ex: <http://example.test/duplicate#> .
                @prefix owl: <http://www.w3.org/2002/07/owl#> .
                @prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .
                ex:Same a owl:Class, rdf:Property .
                """;
        mockMvc.perform(multipart("/api/v1/ontologies/{ontologyId}/draft/import", ontologyId)
                        .file(new MockMultipartFile("file", "duplicate.ttl", "text/turtle",
                                duplicateTerm.getBytes(StandardCharsets.UTF_8)))
                        .param("format", "turtle")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.diagnostics[?(@.code == 'duplicate_term_uri')]").isNotEmpty());

        String unknownDomain = """
                @prefix ex: <http://example.test/domain#> .
                @prefix owl: <http://www.w3.org/2002/07/owl#> .
                @prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .
                @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
                ex:Thing a owl:Class .
                ex:relates a rdf:Property ; rdfs:domain ex:Missing ; rdfs:range ex:Thing .
                """;
        mockMvc.perform(multipart("/api/v1/ontologies/{ontologyId}/draft/import", ontologyId)
                        .file(new MockMultipartFile("file", "domain.ttl", "text/turtle",
                                unknownDomain.getBytes(StandardCharsets.UTF_8)))
                        .param("format", "turtle")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.diagnostics[?(@.code == 'unknown_domain_class')]").isNotEmpty());

        mockMvc.perform(multipart("/api/v1/ontologies/{ontologyId}/draft/import", ontologyId)
                        .file(new MockMultipartFile("file", "broken.hcl", "text/plain",
                                "include { path = \"./missing.hcl\" }\n"
                                        .getBytes(StandardCharsets.UTF_8)))
                        .param("format", "hcl")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.diagnostics[0].code").value("malformed_hcl_bundle"));

        String unsupportedDatatype = """
                ontology "datatype-import" {
                  namespace = "http://example.test/datatype#"
                  prefix = "dt"
                  label = "Datatype"
                }
                class "Thing" {
                  label = "Thing"
                  property "bad" {
                    path = "dt:bad"
                    datatype = "xsd:binary"
                  }
                }
                """;
        mockMvc.perform(multipart("/api/v1/ontologies/{ontologyId}/draft/import", ontologyId)
                        .file(new MockMultipartFile("file", "schema.hcl", "text/plain",
                                unsupportedDatatype.getBytes(StandardCharsets.UTF_8)))
                        .param("format", "hcl")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.diagnostics[0].code").value("unsupported_datatype"));

        mockMvc.perform(multipart("/api/v1/ontologies/{ontologyId}/draft/import", ontologyId)
                        .file(new MockMultipartFile("file", "huge.ttl", "text/turtle",
                                new byte[OntologyImportService.MAX_IMPORT_BYTES + 1]))
                        .param("format", "turtle")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.details.diagnostics[0].code").value("import_too_large"));

        mockMvc.perform(get("/api/v1/ontologies/{ontologyId}/draft", ontologyId)
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isNotFound());
        assertThat(metadataRepository.findAll(tenant)).containsExactly(release);
    }

    @Test
    void importDraftHonorsOwnerAndTenantAuthorization() throws Exception {
        String tenantA = uniqueTenant();
        String tenantB = uniqueTenant();
        String ontologyId = "ontology:import-auth-" + UUID.randomUUID();
        insertRelease(tenantA, ontologyId, "Auth Release");
        String turtle = turtleOntology("Private Import", "Private");

        mockMvc.perform(multipart("/api/v1/ontologies/{ontologyId}/draft/import", ontologyId)
                        .file(new MockMultipartFile("file", "ontology.ttl", "text/turtle",
                                turtle.getBytes(StandardCharsets.UTF_8)))
                        .param("format", "turtle")
                        .header("Authorization", "Bearer " + token(tenantA, ACTOR)))
                .andExpect(status().isOk());

        mockMvc.perform(multipart("/api/v1/ontologies/{ontologyId}/draft/import", ontologyId)
                        .file(new MockMultipartFile("file", "ontology.ttl", "text/turtle",
                                turtle.getBytes(StandardCharsets.UTF_8)))
                        .param("format", "turtle")
                        .param("expectedRevision", "1")
                        .header("Authorization", "Bearer " + token(tenantA, "actor:other")))
                .andExpect(status().isNotFound());
        mockMvc.perform(multipart("/api/v1/ontologies/{ontologyId}/draft/import", ontologyId)
                        .file(new MockMultipartFile("file", "ontology.ttl", "text/turtle",
                                turtle.getBytes(StandardCharsets.UTF_8)))
                        .param("format", "turtle")
                        .header("Authorization", "Bearer " + token(tenantB, ACTOR)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/v1/ontologies/{ontologyId}/draft", ontologyId)
                        .header("Authorization", "Bearer " + token(tenantA, ACTOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value(1))
                .andExpect(jsonPath("$.ownerActorId").value(ACTOR));
    }

    private OntologyVersion insertRelease(String tenant, String ontologyId, String label) {
        UUID versionId = UUID.randomUUID();
        String version = "v-" + versionId.toString().substring(0, 8);
        String digest = OntologyDigest.sha256((tenant + ontologyId).getBytes(StandardCharsets.UTF_8));
        OntologyVersion release = new OntologyVersion(
                versionId, tenant, version, label, label + " description",
                "/graph/" + tenant + "/" + version, "ACTIVE", Instant.now(),
                "release:" + versionId, digest, ontologyId);
        metadataRepository.insert(release);
        return metadataRepository.findByVersion(tenant, version).orElseThrow();
    }

    private static String turtleOntology(String name, String description) {
        return """
                @prefix ex: <http://example.test/ontology#> .
                @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
                @prefix owl: <http://www.w3.org/2002/07/owl#> .
                @prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .

                <http://example.test/ontology> a owl:Ontology ;
                    rdfs:label "%s" ;
                    rdfs:comment "%s" .

                ex:Thing a owl:Class ; rdfs:label "Thing" .
                ex:Vehicle a rdfs:Class ;
                    rdfs:label "Vehicle" ;
                    rdfs:label "Policy Vehicle" ;
                    rdfs:comment "A vehicle" ;
                    rdfs:subClassOf ex:Thing .
                ex:testedEvery a rdf:Property ;
                    rdfs:label "tested every" ;
                    rdfs:domain ex:Vehicle ;
                    rdfs:range ex:Thing .
                """.formatted(name, description);
    }

    private static byte[] zip(java.util.Map<String, String> files) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (var file : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(file.getKey()));
                zip.write(file.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return out.toByteArray();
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
        return "ontology-import-" + UUID.randomUUID();
    }
}
