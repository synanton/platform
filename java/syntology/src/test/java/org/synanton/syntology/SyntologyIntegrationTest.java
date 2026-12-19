package org.synanton.syntology;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.synanton.syntology.domain.service.OntologyDigest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.synanton.syntology.app.SyntologyApplication;
import org.synanton.syntology.domain.port.out.MetadataRepository;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(classes = SyntologyApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SyntologyIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MetadataRepository metadataRepository;

    @Test
    void shouldSeedOntologyAndReturnGraph() throws Exception {
        mockMvc.perform(get("/api/v1/ontology/versions").header("X-Tenant-ID", "demo"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(greaterThan(0))))
                .andExpect(jsonPath("$[0].releaseId").isNotEmpty())
                .andExpect(jsonPath("$[0].releaseDigest").isNotEmpty());

        mockMvc.perform(get("/api/v1/ontology/graph").param("version", "1.0.0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nodes", hasSize(greaterThan(0))))
                .andExpect(jsonPath("$.edges").exists());
    }

    @Test
    void shouldExposeCapabilities() throws Exception {
        mockMvc.perform(get("/api/v1/ontology/capabilities"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.module_id").value("syntology"))
                .andExpect(jsonPath("$.features.SHACL_VALIDATION").value("NATIVE"))
                .andExpect(jsonPath("$.features.ONTOLOGY_DRAFT_AUTHORING").value("NATIVE"))
                .andExpect(jsonPath("$.features.ONTOLOGY_DRAFT_SUPPORTED_CONSTRAINTS")
                        .value("datatype,minCount,maxCount,allowedValue"))
                .andExpect(jsonPath("$.features.ONTOLOGY_DRAFT_IMPORT").value("turtle,hcl"))
                .andExpect(jsonPath("$.features.ONTOLOGY_DRAFT_VALIDATION").value("NATIVE"))
                .andExpect(jsonPath("$.features.ONTOLOGY_DRAFT_PUBLICATION").value("NATIVE"))
                .andExpect(jsonPath("$.features.ONTOLOGY_DRAFT_RELEASE_EXPORT").value("json"));
    }

    @Test
    void shouldListMcpTools() throws Exception {
        mockMvc.perform(get("/mcp"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("syntology"));
    }

    @Test
    void shouldResolveEntityByLabel() throws Exception {
        mockMvc.perform(get("/api/v1/ontology/entities")
                        .param("label", "Product")
                        .param("version", "1.0.0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.label").value("Product"));
    }

    @Test
    void shouldValidateConceptStub() throws Exception {
        mockMvc.perform(
                        post("/api/v1/ontology/validate")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"label\":\"Product\",\"uri\":\"http://example#Product\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(true));
    }

    @Test
    void shouldValidateRelationDomainAndRange() throws Exception {
        mockMvc.perform(
                        post("/api/v1/ontology/validate-relation")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"subjectType\":\"Product\",\"predicate\":\"has supplier\","
                                        + "\"objectType\":\"Supplier\",\"ontologyVersion\":\"1.0.0\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conformant").value(true))
                .andExpect(jsonPath("$.violations").isEmpty());
    }

    @Test
    void shouldRejectRelationDomainMismatchWithStructuredViolation() throws Exception {
        mockMvc.perform(
                        post("/api/v1/ontology/validate-relation")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"subjectType\":\"Order\",\"predicate\":\"has supplier\","
                                        + "\"objectType\":\"Supplier\",\"ontologyVersion\":\"1.0.0\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conformant").value(false))
                .andExpect(jsonPath("$.violations[0].code").value("domain_mismatch"));
    }

    @Test
    void phase5RelationFixtureMatchesPinnedOntologyAndValidationContract() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        Path repoRoot = Path.of("../..").toAbsolutePath().normalize();
        JsonNode manifest = mapper.readTree(Files.readString(
                repoRoot.resolve("evaluation/phase5-relations-v1.json")));
        Path fixturePath = repoRoot.resolve(manifest.get("fixture_file").asText());
        String fixtureText = Files.readString(fixturePath);
        assertThat(sha256(Files.readAllBytes(fixturePath)))
                .isEqualTo(manifest.get("fixture_sha256").asText());
        JsonNode ontology = manifest.get("ontology");
        byte[] turtle = Files.readAllBytes(repoRoot.resolve(ontology.get("turtle_file").asText()));
        assertThat(sha256(turtle)).isEqualTo(ontology.get("turtle_sha256").asText());
        assertThat(OntologyDigest.releaseDigest("turtle", Map.of("content", turtle)))
                .isEqualTo(ontology.get("release_digest").asText());

        var seeded = metadataRepository.findByVersion("demo", ontology.get("version").asText()).orElseThrow();
        assertThat(seeded.ontologyId()).isEqualTo(ontology.get("ontology_id").asText());
        assertThat(seeded.releaseDigest()).isEqualTo(ontology.get("release_digest").asText());
        assertThat(seeded.releaseId()).isNotBlank();

        Map<String, JsonNode> mentions = new HashMap<>();
        for (JsonNode mention : manifest.get("mentions")) {
            mentions.put(mention.get("id").asText(), mention);
            String surface = mention.get("surface_form").asText();
            int start = mention.get("char_start").asInt();
            int end = mention.get("char_end").asInt();
            assertThat(fixtureText.substring(start, end)).isEqualTo(surface);
        }
        for (JsonNode candidate : manifest.get("positive_candidates")) {
            mockMvc.perform(post("/api/v1/ontology/validate-relation")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(validationBody(mapper, candidate, mentions, ontology.get("version").asText())))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.conformant").value(true))
                    .andExpect(jsonPath("$.violations").isEmpty());
        }
        for (JsonNode candidate : manifest.get("negative_candidates")) {
            var response = mockMvc.perform(post("/api/v1/ontology/validate-relation")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(validationBody(mapper, candidate, mentions, ontology.get("version").asText())))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.conformant").value(false))
                    .andReturn().getResponse().getContentAsString();
            JsonNode body = mapper.readTree(response);
            List<String> codes = new java.util.ArrayList<>();
            body.get("violations").forEach(violation -> codes.add(violation.get("code").asText()));
            assertThat(codes).contains(candidate.get("expected_code").asText());
        }
    }

    @Test
    void priorFiveE650PredictionCandidatesReplayAgainstPinnedOntology() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        Path repositoryRoot = Path.of("../..").toAbsolutePath().normalize();
        JsonNode prediction = mapper.readTree(Files.readString(
                        repositoryRoot.resolve("evaluation/llm-predictions.json")))
                .get("e650-live-dense-v2");
        Map<String, JsonNode> mentions = new HashMap<>();
        for (JsonNode mention : prediction.get("preEntities")) {
            mentions.put(mention.get("mentionId").asText(), mention);
        }
        Map<String, String> expectedByPredicate = Map.of(
                "has_component", "unknown_predicate",
                "performs_on", "unknown_predicate",
                "verifies", "unknown_predicate",
                "replaces", "unknown_predicate",
                "tested_every", "domain_mismatch");
        assertThat(prediction.get("relations")).hasSize(expectedByPredicate.size());
        for (JsonNode relation : prediction.get("relations")) {
            JsonNode subject = mentions.get(relation.get("subjectMentionId").asText());
            JsonNode object = mentions.get(relation.get("objectMentionId").asText());
            String predicate = relation.get("predicate").asText();
            String response = mockMvc.perform(post("/api/v1/ontology/validate-relation")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(mapper.writeValueAsString(Map.of(
                                    "subjectType", subject.get("proposedType").asText(),
                                    "predicate", predicate,
                                    "objectType", object.get("proposedType").asText(),
                                    "ontologyVersion", "1.0.0"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.conformant").value(false))
                    .andReturn().getResponse().getContentAsString();
            List<String> codes = new java.util.ArrayList<>();
            mapper.readTree(response).get("violations")
                    .forEach(violation -> codes.add(violation.get("code").asText()));
            assertThat(codes)
                    .as("prior e650 candidate %s", predicate)
                    .contains(expectedByPredicate.get(predicate));
        }
    }

    private static String validationBody(ObjectMapper mapper, JsonNode candidate,
                                         Map<String, JsonNode> mentions, String version) throws Exception {
        JsonNode subject = mentions.get(candidate.get("subject").asText());
        JsonNode object = mentions.get(candidate.get("object").asText());
        return mapper.writeValueAsString(Map.of(
                "subjectType", subject.get("proposed_type").asText(),
                "predicate", candidate.get("predicate").asText(),
                "objectType", object.get("proposed_type").asText(),
                "ontologyVersion", version));
    }

    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    @Test
    void shouldValidateTransitiveTypeInheritance() throws Exception {
        MockMultipartFile zip = new MockMultipartFile(
                "file", "ontology.zip", "application/zip", zipSchemaBundle());
        mockMvc.perform(multipart("/api/v1/admin/ontology/schemas")
                        .file(zip)
                        .param("version", "1.2.0")
                        .param("entry", "schema.hcl"))
                .andExpect(status().isOk());

        mockMvc.perform(
                        post("/api/v1/ontology/validate-relation")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"subjectType\":\"Purchase Order\",\"predicate\":\"belongs to\","
                                        + "\"objectType\":\"Sales Order\",\"ontologyVersion\":\"1.2.0\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conformant").value(true));
    }

    @Test
    void shouldRejectUnknownRelationPredicate() throws Exception {
        mockMvc.perform(
                        post("/api/v1/ontology/validate-relation")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"subjectType\":\"Product\",\"predicate\":\"nope\","
                                        + "\"objectType\":\"Supplier\",\"ontologyVersion\":\"1.0.0\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conformant").value(false))
                .andExpect(jsonPath("$.violations[0].code").value("unknown_predicate"));
    }

    @Test
    void publishesActualItBooksV1SchemaWithStableReleaseIdentity() throws Exception {
        byte[] schema = actualItBooksSchema();
        MockMultipartFile zip = new MockMultipartFile(
                "file", "it-books-v1.zip", "application/zip", zipBytes(schema));

        mockMvc.perform(multipart("/api/v1/admin/ontology/schemas")
                        .file(zip)
                        .param("version", "it-books-v1")
                        .param("entry", "schema.hcl"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ontologyId").value("it-books"))
                .andExpect(jsonPath("$.releaseId").isNotEmpty())
                .andExpect(jsonPath("$.releaseDigest").isNotEmpty());

        var stored = metadataRepository.findByVersion("demo", "it-books-v1").orElseThrow();
        mockMvc.perform(get("/v1/tenants/demo/ontology-releases/" + stored.releaseId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ontologyId").value("it-books"))
                .andExpect(jsonPath("$.version").value("it-books-v1"))
                .andExpect(jsonPath("$.releaseDigest").value(stored.releaseDigest()));
        mockMvc.perform(get("/v1/tenants/demo/active-ontology-version")
                        .param("ontologyId", "it-books"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.releaseId").value(stored.releaseId()))
                .andExpect(jsonPath("$.releaseDigest").value(stored.releaseDigest()));

        mockMvc.perform(get("/api/v1/admin/ontology/schemas/it-books-v1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ontology.id").value("it-books"))
                .andExpect(jsonPath("$.classes", hasSize(greaterThan(1))));

        var reloaded = metadataRepository.findByVersion("demo", "it-books-v1").orElseThrow();
        assertThat(reloaded.releaseId()).isEqualTo(stored.releaseId());
        assertThat(reloaded.releaseDigest()).isEqualTo(stored.releaseDigest());

        mockMvc.perform(get("/v1/tenants/demo/active-ontology-version"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ontologyId").value("supply-chain"));
    }

    @Test
    void publishesItBooksReleaseWithoutReplacingSupplyChainActiveRelease() throws Exception {
        MockMultipartFile zip = new MockMultipartFile(
                "file", "it-books.zip", "application/zip", zipResource("schemas/it-books-test.hcl"));

        mockMvc.perform(multipart("/api/v1/admin/ontology/schemas")
                        .file(zip)
                        .param("version", "it-books-test-v1")
                        .param("entry", "schema.hcl"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ontologyId").value("it-books"))
                .andExpect(jsonPath("$.releaseId").isNotEmpty())
                .andExpect(jsonPath("$.releaseDigest").isNotEmpty());

        mockMvc.perform(get("/v1/tenants/demo/active-ontology-version")
                        .param("ontologyId", "it-books"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ontologyId").value("it-books"))
                .andExpect(jsonPath("$.activeVersion").value("it-books-test-v1"));

        // The default active lookup remains Supply Chain; IT Books activation is not global.
        mockMvc.perform(get("/v1/tenants/demo/active-ontology-version"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ontologyId").value("supply-chain"))
                .andExpect(jsonPath("$.activeVersion").value(org.hamcrest.Matchers.not("it-books-test-v1")));

        mockMvc.perform(get("/api/v1/admin/ontology/schemas/it-books-test-v1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ontology.id").value("it-books"));

        var firstRelease = metadataRepository.findByVersion("demo", "it-books-test-v1").orElseThrow();
        MockMultipartFile secondZip = new MockMultipartFile(
                "file", "it-books-v2.zip", "application/zip", zipResource("schemas/it-books-test.hcl"));
        mockMvc.perform(multipart("/api/v1/admin/ontology/schemas")
                        .file(secondZip)
                        .param("version", "it-books-test-v2")
                        .param("entry", "schema.hcl"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ontologyId").value("it-books"));

        var retained = metadataRepository.findByVersion("demo", "it-books-test-v1").orElseThrow();
        assertThat(retained.releaseId()).isEqualTo(firstRelease.releaseId());
        assertThat(retained.releaseDigest()).isEqualTo(firstRelease.releaseDigest());
        assertThat(retained.status()).isEqualTo("DEPRECATED");

        mockMvc.perform(get("/v1/tenants/demo/active-ontology-version")
                        .param("ontologyId", "it-books"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activeVersion").value("it-books-test-v2"));
        mockMvc.perform(get("/v1/tenants/demo/active-ontology-version"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ontologyId").value("supply-chain"));
    }

    @Test
    void shouldLoadHclSchemaBundleAndExposeIr() throws Exception {
        MockMultipartFile zip = new MockMultipartFile(
                "file",
                "ontology.zip",
                "application/zip",
                zipSchemaBundle()
        );

        mockMvc.perform(multipart("/api/v1/admin/ontology/schemas")
                        .file(zip)
                        .param("version", "1.1.0")
                        .param("entry", "schema.hcl"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value("1.1.0"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.releaseId").isNotEmpty())
                .andExpect(jsonPath("$.releaseDigest").isNotEmpty());

        mockMvc.perform(get("/api/v1/admin/ontology/schemas/1.1.0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ontology.id").value("supply-chain"))
                .andExpect(jsonPath("$.classes", hasSize(greaterThan(1))));

        mockMvc.perform(get("/api/v1/ontology/entities")
                        .param("label", "Supplier")
                        .param("version", "1.1.0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.label").value("Supplier"));
    }

    private static byte[] zipSchemaBundle() throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(buffer)) {
            addZipEntry(zip, "schema.hcl", "schemas/schema.hcl");
            addZipEntry(zip, "_common.hcl", "schemas/_common.hcl");
        }
        return buffer.toByteArray();
    }

    private static byte[] zipResource(String resource) throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(buffer)) {
            addZipEntry(zip, "schema.hcl", resource);
        }
        return buffer.toByteArray();
    }

    private static byte[] zipBytes(byte[] content) throws Exception {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(buffer)) {
            zip.putNextEntry(new ZipEntry("schema.hcl"));
            zip.write(content);
            zip.closeEntry();
        }
        return buffer.toByteArray();
    }

    private static byte[] actualItBooksSchema() throws Exception {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null) {
            Path candidate = dir.resolve("schemas/it-books/v1/schema.hcl");
            if (java.nio.file.Files.exists(candidate)) {
                return java.nio.file.Files.readAllBytes(candidate);
            }
            dir = dir.getParent();
        }
        throw new IllegalStateException("schemas/it-books/v1/schema.hcl not found from "
                + Path.of("").toAbsolutePath());
    }

    private static void addZipEntry(ZipOutputStream zip, String name, String resource) throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        try (var in = SyntologyIntegrationTest.class.getClassLoader().getResourceAsStream(resource)) {
            in.transferTo(zip);
        }
        zip.closeEntry();
    }
}
