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
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SchemaCompilerTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void compilesPinnedReleaseDeterministicallyWithGoldenDigest(@TempDir Path tempDir) throws Exception {
        SchemaCompileRequest request = request(resource("it-books-v1-ir.json"));
        ReleaseIdentity activeRelease = release(resource("it-books-v1-active.json"));
        SchemaCompiler compiler = new SchemaCompiler();
        SchemaCompiler.CompileResult first = compiler.compile(request, releaseId -> activeRelease);
        SchemaCompiler.CompileResult second = compiler.compile(request, releaseId -> activeRelease);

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
    void resolvesPinnedReleaseIdThroughResolverAndFailsClosedWhenAbsent() throws Exception {
        SchemaCompileRequest baseline = request(resource("it-books-v1-ir.json"));
        ReleaseIdentity resolved = resolvedFor(baseline);
        AtomicReference<String> requestedId = new AtomicReference<>();
        SchemaCompiler.CompileResult result = new SchemaCompiler().compile(baseline, releaseId -> {
            requestedId.set(releaseId);
            return resolved;
        });
        assertThat(requestedId).hasValue(baseline.releaseId());
        assertThat(result.schemaDigest())
            .isEqualTo("ba9273832d7f4420852a0d7ae7eb2813c81387035a4fc84afc97e303fa277043");
        assertThatThrownBy(() -> new SchemaCompiler().compile(baseline, releaseId -> null))
            .isInstanceOfSatisfying(SchemaCompileException.class, error -> {
                assertThat(error.code()).isEqualTo("ONTOLOGY_RELEASE_NOT_FOUND");
                assertThat(error.field()).isEqualTo("ontology_release.release_id");
            });
    }

    @Test
    void canonicalDigestIsStableAcrossUnicodeEscapingAndInputKeyOrder() throws Exception {
        JsonNode ir = resource("it-books-v1-ir.json");
        ObjectNode withUnicode = ((ObjectNode) ir).deepCopy();
        ObjectNode book = (ObjectNode) nodeById(withUnicode.path("classes"), "Book");
        assertThat(book).isNotNull();
        book.put("label", "Bücher \"quoted\" \\ path\nline");
        book.putArray("aliases").add("π").add("beta");
        SchemaCompileRequest requestA = request(withUnicode);
        SchemaCompiler.CompileResult resultA =
            new SchemaCompiler().compile(requestA, releaseId -> resolvedFor(requestA));

        ObjectNode reordered = mapper.createObjectNode();
        reordered.set("relations", withUnicode.path("relations").deepCopy());
        reordered.set("ontology", withUnicode.path("ontology").deepCopy());
        reordered.set("classes", withUnicode.path("classes").deepCopy());
        SchemaCompileRequest requestB = request(reordered);
        SchemaCompiler.CompileResult resultB =
            new SchemaCompiler().compile(requestB, releaseId -> resolvedFor(requestB));

        assertThat(resultA.schemaDigest()).isEqualTo(resultB.schemaDigest());
        assertThat(resultA.canonicalJson()).isEqualTo(resultB.canonicalJson());
        JsonNode bookArtifact = nodeById(resultA.artifact().path("classes"), "Book");
        assertThat(bookArtifact.path("label").asText())
            .isEqualTo("Bücher \"quoted\" \\ path\nline");
        assertThat(strings(bookArtifact.path("aliases"))).containsExactly("beta", "π");
    }

    @Test
    void digestChangesTraceablyWithReleaseInputsAndRejectsUnsupportedVersions() throws Exception {
        JsonNode ir = resource("it-books-v1-ir.json");
        SchemaCompileRequest baseline = request(ir);
        SchemaCompiler compiler = new SchemaCompiler();
        ReleaseIdentity baseRelease = release(resource("it-books-v1-active.json"));
        SchemaCompiler.CompileResult base = compiler.compile(baseline, releaseId -> baseRelease);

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

        ReleaseIdentity changedIdRelease = new ReleaseIdentity(
            "demo", "it-books", "it-books-v1", "release-other", baseRelease.releaseDigest());
        ReleaseIdentity changedDigestRelease = new ReleaseIdentity(
            "demo", "it-books", "it-books-v1", baseRelease.releaseId(), "b".repeat(64));
        SchemaCompiler.CompileResult byReleaseId = compiler.compile(changedReleaseId, releaseId -> changedIdRelease);
        SchemaCompiler.CompileResult byReleaseDigest =
            compiler.compile(changedReleaseDigest, releaseId -> changedDigestRelease);
        SchemaCompiler.CompileResult byIr = compiler.compile(changedIrRequest, releaseId -> baseRelease);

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
        assertCodeResolved(changedFormat, resolvedFor(changedFormat), "SCHEMA_FORMAT_UNSUPPORTED",
            "schema_format_version");
        assertCodeResolved(changedCompiler, resolvedFor(changedCompiler),
            "COMPILER_VERSION_UNSUPPORTED", "compiler_version");
        ReleaseIdentity wrongReleaseId = new ReleaseIdentity(
            "demo", "it-books", "it-books-v1", "other-release", baseRelease.releaseDigest());
        assertCodeResolved(baseline, wrongReleaseId, "ONTOLOGY_RELEASE_DIGEST_MISMATCH",
            "ontology_release.release_id");
        ReleaseIdentity wrongReleaseDigest = new ReleaseIdentity(
            "demo", "it-books", "it-books-v1", baseRelease.releaseId(), "d".repeat(64));
        assertCodeResolved(baseline, wrongReleaseDigest, "ONTOLOGY_RELEASE_DIGEST_MISMATCH",
            "ontology_release.release_digest");

        SchemaCompileRequest wrongIrDigest = new SchemaCompileRequest(
            baseline.schemaFormatVersion(), baseline.compilerVersion(), baseline.ontologyId(),
            baseline.releaseId(), baseline.releaseDigest(), "c".repeat(64), baseline.ontologyIr());
        assertCodeResolved(wrongIrDigest, baseRelease, "ONTOLOGY_IR_DIGEST_MISMATCH", "ir_digest");

        SchemaCompileRequest wrongOntology = new SchemaCompileRequest(
            baseline.schemaFormatVersion(), baseline.compilerVersion(), "other-ontology",
            baseline.releaseId(), baseline.releaseDigest(), baseline.irDigest(), baseline.ontologyIr());
        assertCodeResolved(wrongOntology, resolvedFor(wrongOntology), "ONTOLOGY_ID_MISMATCH",
            "ontology_ir.ontology.id");
    }

    @Test
    void rejectsMalformedAndUnsupportedOntologyInputsFailClosed() throws Exception {
        JsonNode validIr = resource("it-books-v1-ir.json");
        SchemaCompileRequest baseline = request(validIr);
        SchemaCompiler compiler = new SchemaCompiler();

        SchemaCompileRequest blankFormat = new SchemaCompileRequest(
            "", baseline.compilerVersion(), baseline.ontologyId(), baseline.releaseId(),
            baseline.releaseDigest(), baseline.irDigest(), baseline.ontologyIr());
        assertCodeResolved(blankFormat, resolvedFor(blankFormat),
            "SCHEMA_REQUEST_INVALID", "schema_format_version");
        SchemaCompileRequest badDigest = new SchemaCompileRequest(
            baseline.schemaFormatVersion(), baseline.compilerVersion(), baseline.ontologyId(),
            baseline.releaseId(), "not-a-digest", baseline.irDigest(), baseline.ontologyIr());
        assertCodeResolved(badDigest, release(resource("it-books-v1-active.json")),
            "SCHEMA_REQUEST_INVALID", "release_digest");

        ObjectNode missingOntology = ((ObjectNode) validIr).deepCopy();
        missingOntology.remove("ontology");
        SchemaCompileRequest missingOntologyRequest = request(missingOntology);
        assertCodeResolved(missingOntologyRequest, resolvedFor(missingOntologyRequest),
            "ONTOLOGY_IR_MALFORMED", "ontology_ir.ontology");

        ObjectNode duplicateClass = ((ObjectNode) validIr).deepCopy();
        ((ArrayNode) duplicateClass.path("classes")).add(
            duplicateClass.path("classes").get(0).deepCopy());
        SchemaCompileRequest duplicateClassRequest = request(duplicateClass);
        assertCodeResolved(duplicateClassRequest, resolvedFor(duplicateClassRequest),
            "ONTOLOGY_DUPLICATE_ID", "ontology_ir.classes[20].id");

        ObjectNode unknownParent = ((ObjectNode) validIr).deepCopy();
        ((ObjectNode) unknownParent.path("classes").get(0)).putArray("superTypes")
            .add("MissingType");
        SchemaCompileRequest unknownParentRequest = request(unknownParent);
        assertCodeResolved(unknownParentRequest, resolvedFor(unknownParentRequest),
            "ONTOLOGY_UNKNOWN_REFERENCE", "ontology_ir.classes[0].parents");

        ObjectNode cycle = ((ObjectNode) validIr).deepCopy();
        ((ObjectNode) cycle.path("classes").get(0)).putArray("superTypes").add("Book");
        SchemaCompileRequest cycleRequest = request(cycle);
        assertCodeResolved(cycleRequest, resolvedFor(cycleRequest),
            "ONTOLOGY_SUBCLASS_CYCLE", "ontology_ir.classes[0]");

        ObjectNode unknownDomain = ((ObjectNode) validIr).deepCopy();
        ((ObjectNode) unknownDomain.path("relations").get(0)).put("domain", "MissingType");
        SchemaCompileRequest unknownDomainRequest = request(unknownDomain);
        assertCodeResolved(unknownDomainRequest, resolvedFor(unknownDomainRequest),
            "ONTOLOGY_UNKNOWN_REFERENCE", "ontology_ir.relations[0].domain");

        ObjectNode unsupportedDatatype = ((ObjectNode) validIr).deepCopy();
        ((ObjectNode) unsupportedDatatype.path("classes").get(0)).putArray("properties")
            .addObject().put("name", "raw").put("datatype", "xsd:binary");
        SchemaCompileRequest unsupportedDatatypeRequest = request(unsupportedDatatype);
        assertCodeResolved(unsupportedDatatypeRequest, resolvedFor(unsupportedDatatypeRequest),
            "ONTOLOGY_DATATYPE_UNSUPPORTED",
            "ontology_ir.classes[0].properties[0].datatype");

        ObjectNode unsupportedConstruct = ((ObjectNode) validIr).deepCopy();
        unsupportedConstruct.putArray("axioms");
        SchemaCompileRequest unsupportedConstructRequest = request(unsupportedConstruct);
        assertCodeResolved(unsupportedConstructRequest, resolvedFor(unsupportedConstructRequest),
            "ONTOLOGY_CONSTRUCT_UNSUPPORTED", "ontology_ir.axioms");

        ObjectNode badInverse = ((ObjectNode) validIr).deepCopy();
        ((ObjectNode) badInverse.path("relations").get(0)).put("inverseOf", "NO_SUCH_PROPERTY");
        SchemaCompileRequest badInverseRequest = request(badInverse);
        assertCodeResolved(badInverseRequest, resolvedFor(badInverseRequest),
            "ONTOLOGY_UNKNOWN_REFERENCE", "ontology_ir.relations[0].inverseOf");

        ObjectNode aliasesAndDescription = ((ObjectNode) validIr).deepCopy();
        ObjectNode book = (ObjectNode) aliasesAndDescription.path("classes").get(9);
        assertThat(book.path("id").asText()).isEqualTo("Book");
        book.put("description", "A book.");
        book.putArray("aliases").add("  volume ").add("tome").add("volume");
        SchemaCompileRequest aliasedRequest = request(aliasesAndDescription);
        SchemaCompiler.CompileResult compiled =
            compiler.compile(aliasedRequest, releaseId -> resolvedFor(aliasedRequest));
        JsonNode bookArtifact = nodeById(compiled.artifact().path("classes"), "Book");
        assertThat(bookArtifact).isNotNull();
        assertThat(bookArtifact.path("id").asText()).isEqualTo("Book");
        assertThat(bookArtifact.path("description").asText()).isEqualTo("A book.");
        assertThat(strings(bookArtifact.path("aliases"))).containsExactly("tome", "volume");
    }

    private void assertCodeResolved(SchemaCompileRequest request, ReleaseIdentity resolvedRelease,
                                    String code, String field) {
        assertThatThrownBy(() -> new SchemaCompiler().compile(request, releaseId -> resolvedRelease))
            .isInstanceOfSatisfying(SchemaCompileException.class, error -> {
                assertThat(error.code()).isEqualTo(code);
                assertThat(error.field()).isEqualTo(field);
                assertThat(error.toJson().path("code").asText()).isEqualTo(code);
            });
    }

    private ReleaseIdentity resolvedFor(SchemaCompileRequest request) {
        return new ReleaseIdentity(
            "demo", request.ontologyId(), "it-books-v1", request.releaseId(), request.releaseDigest());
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
