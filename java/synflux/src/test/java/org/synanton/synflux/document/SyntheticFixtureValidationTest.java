package org.synanton.synflux.document;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class SyntheticFixtureValidationTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void goldManifestMatchesCanonicalBackedCompatibilityStructureWithExplicitTableDelta() throws Exception {
        Path root = repositoryRoot();
        Path fixture = root.resolve("evaluation/it-books/synthetic-ingestion-v1");
        JsonNode gold = mapper.readTree(fixture.resolve("gold/manifest.json").toFile());
        byte[] source = Files.readAllBytes(root.resolve(gold.path("fixture").path("sourcePath").asText()));
        assertThat(sha256(source)).isEqualTo(gold.path("fixture").path("sourceSha256").asText());

        CompatibilityReference.Fixture reference = CompatibilityReference.fixture("synthetic");
        CanonicalDocumentStructureMapper.Mapping mapping = CanonicalEvaluationFixtures.map(
            "synthetic", "synthetic", gold.path("fixture").path("documentId").asText());
        DocumentStructure structure = mapping.legacyCompatibility();
        int delta = reference.tableOffsetDelta();
        assertThat(delta).isNotZero();
        assertThat(mapping.differences()).anyMatch(d ->
            d.code().equals("CONDITIONAL_TABLE_REPRESENTATION"));

        Map<String, DocumentStructure.Chunk> chunks = new HashMap<>();
        for (DocumentStructure.Chunk chunk : structure.chunks()) {
            chunks.put(chunk.sectionPath(), chunk);
        }
        int appendixAStart = -1;
        int appendixAEnd = -1;
        for (JsonNode chunk : gold.path("chunks")) {
            String sectionPath = chunk.path("sectionPath").asText();
            int goldStart = chunk.path("documentStartOffset").asInt();
            int goldEnd = chunk.path("documentEndOffset").asInt();
            if (sectionPath.endsWith("Appendix A: Compact Reference")) {
                appendixAStart = goldStart;
                appendixAEnd = goldEnd;
            }
        }
        assertThat(appendixAStart).isPositive();
        for (JsonNode chunk : gold.path("chunks")) {
            String sectionPath = chunk.path("sectionPath").asText();
            int expectedStart = chunk.path("documentStartOffset").asInt();
            int expectedEnd = chunk.path("documentEndOffset").asInt();
            if (sectionPath.endsWith("Appendix A: Compact Reference")) {
                expectedEnd += delta;
            } else if (expectedStart > appendixAStart) {
                expectedStart += delta;
                expectedEnd += delta;
            }
            DocumentStructure.Chunk actual = chunks.get(sectionPath);
            assertThat(actual).as(sectionPath).isNotNull();
            assertThat(actual.documentStartOffset()).as(sectionPath).isEqualTo(expectedStart);
            assertThat(actual.documentEndOffset()).as(sectionPath).isEqualTo(expectedEnd);
        }

        Map<String, DocumentStructure.Element> elements = new HashMap<>();
        for (DocumentStructure.Element element : structure.elements()) {
            elements.put(element.elementId(), element);
        }
        for (JsonNode mention : gold.path("mentions")) {
            String surface = mention.path("surface").asText();
            int start = mention.path("span").path("start").asInt();
            int end = mention.path("span").path("end").asInt();
            if (start > appendixAEnd) {
                start += delta;
                end += delta;
            }
            assertThat(structure.text().substring(start, end))
                .as(mention.path("id").asText()).isEqualTo(surface);
            DocumentStructure.Element element = elements.get(
                mention.path("evidence").path("elementId").asText());
            assertThat(element).as(mention.path("id").asText()).isNotNull();
            assertThat(element.documentStartOffset()).isLessThanOrEqualTo(start);
            assertThat(element.documentEndOffset()).isGreaterThanOrEqualTo(end);
            assertThat(element.text()).contains(surface);
        }
    }

    private static Path repositoryRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.exists(current.resolve("settings.gradle.kts"))
                && Files.exists(current.resolve("evaluation/it-books/synthetic-ingestion-v1/gold/manifest.json"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("repository root not found");
    }

    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
