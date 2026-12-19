package org.synanton.synflux.document;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** Reads the frozen P1/A2/A4 compatibility reference for structural-mapping tests. */
public final class CompatibilityReference {
    public record Fixture(
        String fixture,
        String sourcePath,
        String sourceSha256,
        String tenantId,
        String sourceId,
        String sourceVersionId,
        String documentId,
        String legacyReferenceDigest,
        String legacyCompatibilityDigest,
        String canonicalDigest,
        boolean textEqual,
        boolean legacyElementsEqual,
        boolean legacyChunksEqual,
        int tableOffsetDelta,
        List<CanonicalDocumentStructureMapper.Difference> differences
    ) {
        public Fixture {
            differences = List.copyOf(differences);
        }
    }

    private CompatibilityReference() {
    }

    public static List<Fixture> fixtures() {
        try (InputStream input = CompatibilityReference.class.getClassLoader()
            .getResourceAsStream("fixtures/scep/compatibility-reference.json")) {
            if (input == null) {
                throw new IllegalStateException("missing compatibility reference");
            }
            JsonNode root = new ObjectMapper().readTree(input);
            List<Fixture> fixtures = new ArrayList<>();
            for (JsonNode node : root.path("fixtures")) {
                List<CanonicalDocumentStructureMapper.Difference> differences = new ArrayList<>();
                for (JsonNode diff : node.path("differences")) {
                    differences.add(new CanonicalDocumentStructureMapper.Difference(
                        diff.path("code").asText(), diff.path("detail").asText()));
                }
                fixtures.add(new Fixture(
                    node.path("fixture").asText(),
                    node.path("sourcePath").asText(),
                    node.path("sourceSha256").asText(),
                    node.path("tenantId").asText(),
                    node.path("sourceId").asText(),
                    node.path("sourceVersionId").asText(),
                    node.path("documentId").asText(),
                    node.path("legacyReferenceDigest").asText(),
                    node.path("legacyCompatibilityDigest").asText(),
                    node.path("canonicalDigest").asText(),
                    node.path("textEqual").asBoolean(),
                    node.path("legacyElementsEqual").asBoolean(),
                    node.path("legacyChunksEqual").asBoolean(),
                    node.path("tableOffsetDelta").asInt(),
                    differences));
            }
            return List.copyOf(fixtures);
        } catch (Exception e) {
            throw new IllegalStateException("failed to load compatibility reference", e);
        }
    }

    public static Fixture fixture(String name) {
        return fixtures().stream()
            .filter(f -> f.fixture().equals(name))
            .findFirst()
            .orElseThrow(() -> new IllegalArgumentException("unknown compatibility fixture: " + name));
    }
}
