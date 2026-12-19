package org.synanton.extraction.engine.contract;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.synanton.extraction.compiler.ReleaseIdentity;
import org.synanton.extraction.compiler.SchemaCompileRequest;
import org.synanton.extraction.compiler.SchemaCompiler;
import org.synanton.extraction.engine.ExtractionContext;
import org.synanton.extraction.engine.ExtractionResult;
import org.synanton.extraction.engine.PreEntity;
import org.synanton.extraction.engine.TextSegment;
import org.synanton.extraction.engine.jsonl.JsonlLineParser;
import org.synanton.extraction.engine.llm.LlmExtractionAdapter;
import org.synanton.extraction.engine.provenance.ExtractionCacheKey;
import org.synanton.llm.CompletionRequest;
import org.synanton.llm.CompletionResponse;
import org.synanton.llm.EmbedRequest;
import org.synanton.llm.EmbedResponse;
import org.synanton.llm.LlmClient;

import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExtractionSchemaArtifactLoaderTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void loadsVerifiedArtifactAndExposesOnlyItsDeclaredVocabulary(@TempDir Path tempDir)
            throws Exception {
        SchemaCompiler.CompileResult compiled = new SchemaCompiler().compile(request(), releaseId -> release());
        compiled.writeTo(tempDir);
        ExtractionSchemaArtifact artifact =
            new ExtractionSchemaArtifactLoader().load(tempDir.resolve("extraction-schema.json"));

        assertThat(artifact.schemaDigest()).isEqualTo(compiled.schemaDigest());
        assertThat(artifact.schemaFormatVersion()).isEqualTo("1.0.0");
        assertThat(artifact.compilerVersion()).isEqualTo("ogce-schema-compiler-0.1.0");
        assertThat(artifact.ontologyId()).isEqualTo("mini-genealogy");
        assertThat(artifact.releaseId()).isEqualTo("rel-1");
        assertThat(artifact.entityTypes()).containsExactlyInAnyOrder("Person", "Note");
        assertThat(artifact.properties()).containsOnlyKeys("hasParent", "text");
        assertThat(artifact.properties().get("hasParent").kind()).isEqualTo("object");
        assertThat(artifact.properties().get("hasParent").domain()).containsExactly("Person");
        assertThat(artifact.properties().get("hasParent").range()).isEqualTo("Person");
        assertThat(artifact.properties().get("text").kind()).isEqualTo("datatype");
        assertThat(artifact.properties().get("text").range()).isEqualTo("xsd:string");
        assertThat(artifact.allowsRelation("Person", "hasParent", "Person")).isTrue();
        assertThat(artifact.allowsRelation("Person", "hasParent", "Note")).isFalse();
        assertThat(artifact.allowsRelation("Person", "UNKNOWN", "Person")).isFalse();
        assertThat(artifact.allowsEntityType("Person")).isTrue();
        assertThat(artifact.allowsEntityType("UNKNOWN")).isFalse();
        assertThat(artifact.lineSchema().path("jsonl_contract_version").asText())
            .isEqualTo("synanton.extraction.jsonl/v1");
        assertThat(artifact.lineSchema().path("json_schema").path("$defs").has("entityLine"))
            .isTrue();
        assertThat(artifact.lineSchema().path("json_schema").path("$defs").has("relationLine"))
            .isTrue();

        String entityLine = "{\"type\":\"entity\",\"surfaceForm\":\"Alice\",\"proposedType\":\"Person\"}";
        String relationLine = "{\"type\":\"relation\",\"subjectForm\":\"Alice\","
            + "\"predicate\":\"hasParent\",\"objectForm\":\"Bob\",\"evidenceQuote\":\"Alice Bob\"}";
        var parsed = new JsonlLineParser().parse(entityLine + "\n" + relationLine);
        assertThat(parsed.accepted()).hasSize(2);
        assertThat(parsed.rejected()).isEmpty();
        assertThat(artifact.allowsRelation(
            "Person", parsed.accepted().get(1).value().get("predicate").toString(), "Person"))
            .isTrue();
    }

    @Test
    void failsClosedOnMissingTamperedAndUnsupportedArtifacts() throws Exception {
        SchemaCompiler.CompileResult compiled = new SchemaCompiler().compile(request(), releaseId -> release());
        ExtractionSchemaArtifactLoader loader = new ExtractionSchemaArtifactLoader();

        ObjectNode missingDigest = ((ObjectNode) compiled.artifact()).deepCopy();
        missingDigest.remove("schema_digest");
        assertCode(() -> loader.load(missingDigest), "SCHEMA_DIGEST_REQUIRED");

        ObjectNode tamperedDigest = ((ObjectNode) compiled.artifact()).deepCopy();
        tamperedDigest.put("schema_digest", "0".repeat(64));
        assertCode(() -> loader.load(tamperedDigest), "SCHEMA_DIGEST_MISMATCH");

        ObjectNode tamperedContent = ((ObjectNode) compiled.artifact()).deepCopy();
        ((ObjectNode) tamperedContent.path("classes").get(0)).put("label", "Tampered");
        assertCode(() -> loader.load(tamperedContent), "SCHEMA_DIGEST_MISMATCH");

        ObjectNode unsupportedLineSchema = ((ObjectNode) compiled.artifact()).deepCopy();
        ((ObjectNode) unsupportedLineSchema.path("line_schema"))
            .put("jsonl_contract_version", "synanton.extraction.jsonl/v0");
        ObjectNode payload = unsupportedLineSchema.deepCopy();
        payload.remove("schema_digest");
        unsupportedLineSchema.put("schema_digest",
            ExtractionSchemaArtifactLoader.canonicalSha256(payload));
        assertCode(() -> loader.load(unsupportedLineSchema), "LINE_SCHEMA_UNSUPPORTED");

        ObjectNode unsupportedFormat = ((ObjectNode) compiled.artifact()).deepCopy();
        unsupportedFormat.put("schema_format_version", "2.0.0");
        payload = unsupportedFormat.deepCopy();
        payload.remove("schema_digest");
        unsupportedFormat.put("schema_digest",
            ExtractionSchemaArtifactLoader.canonicalSha256(payload));
        assertCode(() -> loader.load(unsupportedFormat), "SCHEMA_ARTIFACT_INVALID");

        ObjectNode unknownSchema = ((ObjectNode) compiled.artifact()).deepCopy();
        unknownSchema.put("schema_id", "other.schema");
        payload = unknownSchema.deepCopy();
        payload.remove("schema_digest");
        unknownSchema.put("schema_digest",
            ExtractionSchemaArtifactLoader.canonicalSha256(payload));
        assertCode(() -> loader.load(unknownSchema), "SCHEMA_ARTIFACT_INVALID");
    }

    @Test
    void llmAdapterConsumesVerifiedArtifactAndPinsDigestWithoutFallback(@TempDir Path tempDir)
            throws Exception {
        SchemaCompiler.CompileResult compiled = new SchemaCompiler().compile(request(), releaseId -> release());
        compiled.writeTo(tempDir);
        ExtractionSchemaArtifact artifact =
            new ExtractionSchemaArtifactLoader().load(tempDir.resolve("extraction-schema.json"));

        AtomicReference<CompletionRequest> captured = new AtomicReference<>();
        LlmClient client = new LlmClient() {
            @Override
            public CompletionResponse complete(CompletionRequest request) {
                captured.set(request);
                String content = "{\"type\":\"entity\",\"surfaceForm\":\"Alice\","
                    + "\"proposedType\":\"Person\"}\n"
                    + "{\"type\":\"entity\",\"surfaceForm\":\"Bob\","
                    + "\"proposedType\":\"Person\"}\n"
                    + "{\"type\":\"relation\",\"subjectForm\":\"Alice\","
                    + "\"predicate\":\"hasParent\",\"objectForm\":\"Bob\","
                    + "\"evidenceQuote\":\"Alice Bob\"}\n";
                return new CompletionResponse(content, 15, 20, "stop", "schema-req", "schema-exec");
            }

            @Override
            public EmbedResponse embed(EmbedRequest request) {
                throw new UnsupportedOperationException();
            }
        };
        LlmExtractionAdapter adapter = new LlmExtractionAdapter(
            client, "artifact-model", 512, null, "extraction-v2", artifact);
        TextSegment segment = new TextSegment("chunk-a", "Alice Bob", 0);
        ExtractionContext context = new ExtractionContext(
            "demo", "doc-a", Set.of("UndeclaredType"), "11111111-1111-1111-1111-111111111111");
        ExtractionResult result = adapter.extract(segment, context);

        assertThat(result.relations()).hasSize(1);
        assertThat(result.relations().getFirst().predicate()).isEqualTo("hasParent");
        assertThat(result.quarantined()).isEmpty();
        assertThat(result.provenance().schemaVersion()).isEqualTo("1.0.0");
        assertThat(result.provenance().schemaDigest()).isEqualTo(artifact.schemaDigest());
        String prompt = captured.get().systemPrompt();
        assertThat(prompt)
            .contains("schemaDigest=" + artifact.schemaDigest())
            .contains("Person --hasParent--> Person")
            .contains("Note, Person")
            .doesNotContain("Use Concept")
            .doesNotContain("Organization")
            .doesNotContain("UndeclaredType");
        ExtractionCacheKey cacheKey = adapter.cacheKey(segment, context).orElseThrow();
        assertThat(cacheKey.schemaDigest()).isEqualTo(artifact.schemaDigest());
    }

    @Test
    void artifactAdapterRefusesLegacyVocabularyEvenWhenContextDeclaresIt(@TempDir Path tempDir)
            throws Exception {
        SchemaCompiler.CompileResult compiled = new SchemaCompiler().compile(request(), releaseId -> release());
        compiled.writeTo(tempDir);
        ExtractionSchemaArtifact artifact =
            new ExtractionSchemaArtifactLoader().load(tempDir.resolve("extraction-schema.json"));
        LlmClient client = new LlmClient() {
            @Override
            public CompletionResponse complete(CompletionRequest request) {
                String content = "{\"type\":\"entity\",\"surfaceForm\":\"Acme\","
                    + "\"proposedType\":\"Organization\"}\n"
                    + "{\"type\":\"entity\",\"surfaceForm\":\"Alice\","
                    + "\"proposedType\":\"Person\"}\n"
                    + "{\"type\":\"relation\",\"subjectForm\":\"Alice\","
                    + "\"predicate\":\"hasSupplier\",\"objectForm\":\"Acme\","
                    + "\"evidenceQuote\":\"Alice Acme\"}\n";
                return new CompletionResponse(content, 10, 10, "stop", "req", "exec");
            }

            @Override
            public EmbedResponse embed(EmbedRequest request) {
                throw new UnsupportedOperationException();
            }
        };
        LlmExtractionAdapter adapter = new LlmExtractionAdapter(
            client, "artifact-model", 512, null, "extraction-v2", artifact);
        ExtractionResult result = adapter.extract(
            new TextSegment("chunk-b", "Alice Acme", 0),
            new ExtractionContext(
                "demo", "doc-b", Set.of("Organization"), "22222222-2222-2222-2222-222222222222"));
        assertThat(result.preEntities()).extracting(PreEntity::surfaceForm)
            .containsExactly("Alice");
        assertThat(result.relations()).isEmpty();
        assertThat(result.quarantined()).extracting(line -> line.reasonCode())
            .containsExactly("UNKNOWN_ENTITY_TYPE", "UNKNOWN_PREDICATE");
        assertThat(result.provenance().schemaDigest()).isEqualTo(artifact.schemaDigest());
    }

    @Test
    void artifactAdapterRefusesLegacyShapedOutputVocabulary(@TempDir Path tempDir)
            throws Exception {
        SchemaCompiler.CompileResult compiled = new SchemaCompiler().compile(request(), releaseId -> release());
        compiled.writeTo(tempDir);
        ExtractionSchemaArtifact artifact =
            new ExtractionSchemaArtifactLoader().load(tempDir.resolve("extraction-schema.json"));
        LlmClient client = new LlmClient() {
            @Override
            public CompletionResponse complete(CompletionRequest request) {
                String content = "{\"preEntities\":[{\"surfaceForm\":\"Acme\","
                    + "\"proposedType\":\"Organization\"},{\"surfaceForm\":\"Alice\","
                    + "\"proposedType\":\"Person\"}],\"relations\":[{\"subjectForm\":\"Alice\","
                    + "\"predicate\":\"hasSupplier\",\"objectForm\":\"Acme\","
                    + "\"evidenceQuote\":\"Alice Acme\"}]}";
                return new CompletionResponse(content, 10, 10, "stop", "req", "exec");
            }

            @Override
            public EmbedResponse embed(EmbedRequest request) {
                throw new UnsupportedOperationException();
            }
        };
        LlmExtractionAdapter adapter = new LlmExtractionAdapter(
            client, "artifact-model", 512, null, "extraction-v2", artifact);
        ExtractionResult result = adapter.extract(
            new TextSegment("chunk-b", "Alice Acme", 0),
            new ExtractionContext(
                "demo", "doc-b", Set.of("Organization"), "22222222-2222-2222-2222-222222222222"));
        assertThat(result.preEntities()).extracting(PreEntity::surfaceForm)
            .containsExactly("Alice");
        assertThat(result.relations()).isEmpty();
        assertThat(result.quarantined()).extracting(line -> line.reasonCode())
            .containsExactly("UNKNOWN_ENTITY_TYPE", "UNKNOWN_PREDICATE");
    }

    private void assertCode(ThrowingRunnable action, String code) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(
            SchemaArtifactException.class,
            error -> assertThat(error.code()).isEqualTo(code));
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    private SchemaCompileRequest request() throws Exception {
        JsonNode ir = MAPPER.readTree("""
            {
              "ontology": {"id": "mini-genealogy", "label": "Mini Genealogy"},
              "classes": [
                {"id": "Person", "label": "Person"},
                {"id": "Note", "label": "Note", "properties": [
                  {"name": "text", "datatype": "xsd:string"}
                ]}
              ],
              "relations": [
                {"id": "hasParent", "label": "has parent", "domain": "Person", "range": "Person"}
              ]
            }
            """);
        return SchemaCompileRequest.fromRelease(
            release(), ir, SchemaCompiler.SUPPORTED_COMPILER_VERSION,
            SchemaCompiler.SUPPORTED_SCHEMA_FORMAT_VERSION);
    }

    private ReleaseIdentity release() {
        return new ReleaseIdentity(
            "demo", "mini-genealogy", "v1", "rel-1", "a".repeat(64));
    }
}
