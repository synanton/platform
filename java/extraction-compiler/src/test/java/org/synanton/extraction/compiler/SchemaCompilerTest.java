package org.synanton.extraction.compiler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SchemaCompilerTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void compilesPinnedReleaseDeterministicallyWithGoldenDigest(@TempDir Path tempDir) throws Exception {
        SchemaCompileRequest request = request(resource("it-books-v1-ir.json"));
        SchemaCompiler compiler = new SchemaCompiler();
        SchemaCompiler.CompileResult first = compiler.compile(request);
        SchemaCompiler.CompileResult second = compiler.compile(request);

        assertThat(first.schemaDigest()).hasSize(64).isEqualTo(second.schemaDigest());
        assertThat(first.schemaDigest()).isEqualTo("ba9273832d7f4420852a0d7ae7eb2813c81387035a4fc84afc97e303fa277043");
        assertThat(first.canonicalJson()).isEqualTo(second.canonicalJson());
        assertThat(first.artifact().path("schema_id").asText())
            .isEqualTo("synanton.extraction.schema");
        assertThat(first.artifact().path("schema_format_version").asText()).isEqualTo("1.0.0");
        assertThat(first.artifact().path("compiler_version").asText())
            .isEqualTo("ogce-schema-compiler-0.1.0");
        assertThat(first.artifact().path("ontology_release").path("ontology_id").asText())
            .isEqualTo("it-books");
        assertThat(first.artifact().path("ontology_release").path("release_id").asText())
            .isEqualTo("47fe38f8-9f72-481b-826a-6c5b12a6027a");
        assertThat(first.artifact().path("ontology_release").path("release_digest").asText())
            .isEqualTo("3a4a5edf876792ac92fa63494bd7181e4d8eb3826fb70e6fe4112d796be3831c");
        assertThat(first.artifact().path("ontology_release").path("ir_digest").asText())
            .isEqualTo(request.irDigest());

        List<String> classIds = new ArrayList<>();
        first.artifact().path("classes").forEach(node -> classIds.add(node.path("id").asText()));
        assertThat(classIds).hasSize(20).isSorted().contains("Book", "Author", "Topic", "Definition");
        List<String> propertyIds = new ArrayList<>();
        first.artifact().path("properties").forEach(node -> propertyIds.add(node.path("id").asText()));
        assertThat(propertyIds).hasSize(8).isSorted().contains("AUTHORED_BY", "COVERS_TOPIC");
        JsonNode authoredBy = first.artifact().path("properties").get(0);
        assertThat(authoredBy.path("id").asText()).isEqualTo("AUTHORED_BY");
        assertThat(authoredBy.path("kind").asText()).isEqualTo("object");
        assertThat(authoredBy.path("range").asText()).isEqualTo("Author");
        assertThat(strings(authoredBy.path("domain"))).containsExactly("Book");
        assertThat(authoredBy.path("aliases")).isEmpty();
        assertThat(authoredBy.path("inverse_of").isNull()).isTrue();

        JsonNode lineSchema = first.artifact().path("line_schema");
        assertThat(lineSchema.path("jsonl_contract_version").asText())
            .isEqualTo("synanton.extraction.jsonl/v1");
        JsonNode jsonSchema = lineSchema.path("json_schema");
        assertThat(jsonSchema.path("$schema").asText())
            .isEqualTo("https://json-schema.org/draft/2020-12/schema");
        assertThat(jsonSchema.path("oneOf")).hasSize(2);
        assertThat(strings(jsonSchema.path("$defs").path("entityLine").path("properties")
            .path("proposedType").path("enum")))
            .contains("Book", "Author", "Topic")
            .hasSize(20);
        assertThat(strings(jsonSchema.path("$defs").path("relationLine").path("properties")
            .path("predicate").path("enum")))
            .contains("AUTHORED_BY", "COVERS_TOPIC")
            .hasSize(8);

        ObjectNode digestPayload = ((ObjectNode) first.artifact()).deepCopy();
        digestPayload.remove("schema_digest");
        assertThat(first.schemaDigest()).isEqualTo(CanonicalJson.sha256(digestPayload));
        assertThat(first.artifact().path("schema_digest").asText()).isEqualTo(first.schemaDigest());

        Path firstDir = tempDir.resolve("first");
        Path secondDir = tempDir.resolve("second");
        first.writeTo(firstDir);
        second.writeTo(secondDir);
        byte[] firstBytes = Files.readAllBytes(firstDir.resolve("extraction-schema.json"));
        byte[] secondBytes = Files.readAllBytes(secondDir.resolve("extraction-schema.json"));
        assertThat(firstBytes).isEqualTo(secondBytes);
        assertThat(new String(firstBytes, StandardCharsets.UTF_8)).contains("\"schema_digest\"");
    }

    @Test
    void digestChangesTraceablyWithReleaseInputsAndRejectsUnsupportedVersions() throws Exception {
        JsonNode ir = resource("it-books-v1-ir.json");
        SchemaCompileRequest baseline = request(ir);
        SchemaCompiler compiler = new SchemaCompiler();
        SchemaCompiler.CompileResult base = compiler.compile(baseline);

        SchemaCompileRequest changedReleaseId = new SchemaCompileRequest(
            baseline.schemaFormatVersion(), baseline.compilerVersion(), baseline.ontologyId(),
            "release-other", baseline.releaseDigest(), baseline.irDigest(), baseline.ontologyIr());
        SchemaCompileRequest changedReleaseDigest = new SchemaCompileRequest(
            baseline.schemaFormatVersion(), baseline.compilerVersion(), baseline.ontologyId(),
            baseline.releaseId(), "b".repeat(64), baseline.irDigest(), baseline.ontologyIr());
        ObjectNode changedIr = ((ObjectNode) ir).deepCopy();
        ((ObjectNode) changedIr.path("ontology")).put("description", "Changed ontology description");
        SchemaCompileRequest changedIrRequest = SchemaCompileRequest.fromRelease(
            release(resource("it-books-v1-active.json")), changedIr,
            SchemaCompiler.SUPPORTED_COMPILER_VERSION, SchemaCompiler.SUPPORTED_SCHEMA_FORMAT_VERSION);

        SchemaCompiler.CompileResult byReleaseId = compiler.compile(changedReleaseId);
        SchemaCompiler.CompileResult byReleaseDigest = compiler.compile(changedReleaseDigest);
        SchemaCompiler.CompileResult byIr = compiler.compile(changedIrRequest);

        assertThat(byReleaseId.schemaDigest()).isNotEqualTo(base.schemaDigest());
        assertThat(byReleaseDigest.schemaDigest()).isNotEqualTo(base.schemaDigest());
        assertThat(byIr.schemaDigest()).isNotEqualTo(base.schemaDigest());
        assertThat(byIr.artifact().path("ontology_release").path("ir_digest").asText())
            .isNotEqualTo(base.artifact().path("ontology_release").path("ir_digest").asText());

        SchemaCompileRequest changedFormat = new SchemaCompileRequest(
            "2.0.0", baseline.compilerVersion(), baseline.ontologyId(), baseline.releaseId(),
            baseline.releaseDigest(), baseline.irDigest(), baseline.ontologyIr());
        SchemaCompileRequest changedCompiler = new SchemaCompileRequest(
            baseline.schemaFormatVersion(), "ogce-schema-compiler-0.2.0", baseline.ontologyId(),
            baseline.releaseId(), baseline.releaseDigest(), baseline.irDigest(), baseline.ontologyIr());
        assertCode(changedFormat, "SCHEMA_FORMAT_UNSUPPORTED", "schema_format_version");
        assertCode(changedCompiler, "COMPILER_VERSION_UNSUPPORTED", "compiler_version");

        SchemaCompileRequest wrongIrDigest = new SchemaCompileRequest(
            baseline.schemaFormatVersion(), baseline.compilerVersion(), baseline.ontologyId(),
            baseline.releaseId(), baseline.releaseDigest(), "c".repeat(64), baseline.ontologyIr());
        assertCode(wrongIrDigest, "ONTOLOGY_IR_DIGEST_MISMATCH", "ir_digest");

        SchemaCompileRequest wrongOntology = new SchemaCompileRequest(
            baseline.schemaFormatVersion(), baseline.compilerVersion(), "other-ontology",
            baseline.releaseId(), baseline.releaseDigest(), baseline.irDigest(), baseline.ontologyIr());
        assertCode(wrongOntology, "ONTOLOGY_ID_MISMATCH", "ontology_ir.ontology.id");
    }

    @Test
    void rejectsMalformedAndUnsupportedOntologyInputsFailClosed() throws Exception {
        JsonNode validIr = resource("it-books-v1-ir.json");
        SchemaCompileRequest baseline = request(validIr);
        SchemaCompiler compiler = new SchemaCompiler();

        assertCode(new SchemaCompileRequest(
            "", baseline.compilerVersion(), baseline.ontologyId(), baseline.releaseId(),
            baseline.releaseDigest(), baseline.irDigest(), baseline.ontologyIr()),
            "SCHEMA_REQUEST_INVALID", "schema_format_version");
        assertCode(new SchemaCompileRequest(
            baseline.schemaFormatVersion(), baseline.compilerVersion(), baseline.ontologyId(),
            baseline.releaseId(), "not-a-digest", baseline.irDigest(), baseline.ontologyIr()),
            "SCHEMA_REQUEST_INVALID", "release_digest");

        ObjectNode missingOntology = ((ObjectNode) validIr).deepCopy();
        missingOntology.remove("ontology");
        assertCode(request(missingOntology), "ONTOLOGY_IR_MALFORMED", "ontology_ir.ontology");

        ObjectNode duplicateClass = ((ObjectNode) validIr).deepCopy();
        ((ArrayNode) duplicateClass.path("classes")).add(duplicateClass.path("classes").get(0).deepCopy());
        assertCode(request(duplicateClass), "ONTOLOGY_DUPLICATE_ID", "ontology_ir.classes[20].id");

        ObjectNode unknownParent = ((ObjectNode) validIr).deepCopy();
        ((ObjectNode) unknownParent.path("classes").get(0)).putArray("superTypes").add("MissingType");
        assertCode(request(unknownParent), "ONTOLOGY_UNKNOWN_REFERENCE",
            "ontology_ir.classes[0].parents");

        ObjectNode cycle = ((ObjectNode) validIr).deepCopy();
        ((ObjectNode) cycle.path("classes").get(0)).putArray("superTypes").add("Book");
        assertCode(request(cycle), "ONTOLOGY_SUBCLASS_CYCLE", "ontology_ir.classes[0]");

        ObjectNode unknownDomain = ((ObjectNode) validIr).deepCopy();
        ((ObjectNode) unknownDomain.path("relations").get(0)).put("domain", "MissingType");
        assertCode(request(unknownDomain), "ONTOLOGY_UNKNOWN_REFERENCE",
            "ontology_ir.relations[0].domain");

        ObjectNode unsupportedDatatype = ((ObjectNode) validIr).deepCopy();
        ((ObjectNode) unsupportedDatatype.path("classes").get(0)).putArray("properties")
            .addObject().put("name", "raw").put("datatype", "xsd:binary");
        assertCode(request(unsupportedDatatype), "ONTOLOGY_DATATYPE_UNSUPPORTED",
            "ontology_ir.classes[0].properties[0].datatype");

        ObjectNode unsupportedConstruct = ((ObjectNode) validIr).deepCopy();
        unsupportedConstruct.putArray("axioms");
        assertCode(request(unsupportedConstruct), "ONTOLOGY_CONSTRUCT_UNSUPPORTED",
            "ontology_ir.axioms");

        ObjectNode badInverse = ((ObjectNode) validIr).deepCopy();
        ((ObjectNode) badInverse.path("relations").get(0)).put("inverseOf", "NO_SUCH_PROPERTY");
        assertCode(request(badInverse), "ONTOLOGY_UNKNOWN_REFERENCE",
            "ontology_ir.relations[0].inverseOf");

        ObjectNode aliasesAndDescription = ((ObjectNode) validIr).deepCopy();
        ObjectNode book = (ObjectNode) aliasesAndDescription.path("classes").get(9);
        assertThat(book.path("id").asText()).isEqualTo("Book");
        book.put("description", "A book.");
        book.putArray("aliases").add("  volume ").add("tome").add("volume");
        SchemaCompiler.CompileResult compiled = compiler.compile(request(aliasesAndDescription));
        JsonNode bookArtifact = nodeById(compiled.artifact().path("classes"), "Book");
        assertThat(bookArtifact).isNotNull();
        assertThat(bookArtifact.path("id").asText()).isEqualTo("Book");
        assertThat(bookArtifact.path("description").asText()).isEqualTo("A book.");
        assertThat(strings(bookArtifact.path("aliases"))).containsExactly("tome", "volume");
    }

    private void assertCode(SchemaCompileRequest request, String code, String field) {
        assertThatThrownBy(() -> new SchemaCompiler().compile(request))
            .isInstanceOfSatisfying(SchemaCompileException.class, error -> {
                assertThat(error.code()).isEqualTo(code);
                assertThat(error.field()).isEqualTo(field);
                assertThat(error.toJson().path("code").asText()).isEqualTo(code);
            });
    }

    private SchemaCompileRequest request(JsonNode ir) throws Exception {
        return SchemaCompileRequest.fromRelease(
            release(resource("it-books-v1-active.json")), ir,
            SchemaCompiler.SUPPORTED_COMPILER_VERSION, SchemaCompiler.SUPPORTED_SCHEMA_FORMAT_VERSION);
    }

    private static ReleaseIdentity release(JsonNode active) {
        return new ReleaseIdentity(
            active.path("tenantId").asText(), active.path("ontologyId").asText(),
            active.path("activeVersion").asText(), active.path("releaseId").asText(),
            active.path("releaseDigest").asText());
    }

    private JsonNode resource(String name) throws Exception {
        try (InputStream input = getClass().getClassLoader().getResourceAsStream(name)) {
            assertThat(input).as(name).isNotNull();
            return mapper.readTree(input);
        }
    }

    private static List<String> strings(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(node -> values.add(node.asText()));
        return values;
    }

    private static JsonNode nodeById(JsonNode array, String id) {
        for (JsonNode node : array) {
            if (id.equals(node.path("id").asText())) {
                return node;
            }
        }
        return null;
    }
}
