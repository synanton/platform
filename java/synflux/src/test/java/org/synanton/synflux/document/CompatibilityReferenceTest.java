package org.synanton.synflux.document;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.synanton.extraction.v1.DocumentPayload;
import org.synanton.extraction.v1.OffsetUnit;
import org.synanton.extraction.v1.SourceLocation;
import org.synanton.synflux.document.evidence.EvidenceBinder;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Compares canonical-backed mappings against the frozen old-vs-canonical compatibility reference.
 * No legacy parser is invoked here.
 */
class CompatibilityReferenceTest {

    @Test
    void pinnedCanonicalFixturesMatchFrozenCompatibilityReference() throws Exception {
        JsonNode manifest = read("fixtures/scep/fixture-manifest.json");
        Path root = repositoryRoot();
        for (JsonNode declared : manifest.path("fixtures")) {
            String fixture = declared.path("fixture").asText();
            CompatibilityReference.Fixture reference = CompatibilityReference.fixture(fixture);
            byte[] source = Files.readAllBytes(root.resolve(reference.sourcePath()));
            assertThat(sha256(source)).isEqualTo(reference.sourceSha256());
            assertThat(reference.sourceSha256()).isEqualTo(declared.path("sourceSha256").asText());
            byte[] payloadBytes = resource(declared.path("payload").asText());
            assertThat(sha256(payloadBytes)).isEqualTo(declared.path("payloadSha256").asText());
            DocumentPayload payload = DocumentPayload.parseFrom(payloadBytes);
            assertThat(payload.getIdentity().getDocumentId()).isEqualTo(reference.documentId());
            assertThat(payload.getSource().getSourceVersion()).isEqualTo(reference.sourceVersionId());

            CanonicalDocumentStructureMapper.Mapping mapping =
                CanonicalDocumentStructureMapper.map(payload,
                    new CanonicalDocumentStructureMapper.Context(
                        reference.tenantId(), reference.sourceId(), "text-adapter", "1.0"));
            assertThat(StructuralArtifactDigest.sha256(mapping.legacyCompatibility()))
                .as(fixture + " legacy compatibility digest")
                .isEqualTo(reference.legacyCompatibilityDigest());
            assertThat(StructuralArtifactDigest.sha256(mapping.canonical()))
                .as(fixture + " canonical digest")
                .isEqualTo(reference.canonicalDigest());
            assertThat(mapping.differences())
                .as(fixture + " explicit compatibility differences")
                .containsExactlyElementsOf(reference.differences());
            assertThat(mapping.legacyCompatibility().text())
                .isEqualTo(mapping.canonical().text());
            if (reference.tableOffsetDelta() == 0) {
                assertThat(reference.legacyReferenceDigest())
                    .as(fixture + " preserved frozen digest")
                    .isEqualTo(reference.legacyCompatibilityDigest());
            } else {
                assertThat(mapping.differences()).anyMatch(d ->
                    d.code().equals("CONDITIONAL_TABLE_REPRESENTATION"));
            }
        }
    }

    @Test
    void verifiesMarkdownSourceProvenanceSeparatelyFromCanonicalOffsets() throws Exception {
        DocumentPayload payload = CanonicalEvaluationFixtures.payload("think-python-2e");
        Path root = repositoryRoot();
        byte[] sourceBytes = Files.readAllBytes(root.resolve(
            "evaluation/it-books/a2-v1/sources/think-python-2e-excerpt.md"));
        var heading = payload.getElementsList().stream()
            .filter(e -> e.getId().equals("e1"))
            .findFirst().orElseThrow();
        SourceLocation location = heading.getSourceLocationsList().getFirst();
        assertThat(location.getTextRange().getUnit()).isEqualTo(OffsetUnit.OFFSET_UNIT_UTF8_BYTE);
        assertThat(location.getTextRange().getCoordinateSpace())
            .isEqualTo(org.synanton.extraction.v1.CoordinateSpace.COORDINATE_SPACE_ORIGINAL_SOURCE);
        int start = (int) location.getTextRange().getStart();
        int end = (int) location.getTextRange().getEnd();
        String raw = new String(sourceBytes, start, end - start, StandardCharsets.UTF_8);
        assertThat(raw).startsWith("# Think Python: How to Think Like a Computer Scientist");
        var canonical = CanonicalEvaluationFixtures.map(
            "think-python-2e", "a2-tenant", "think-python-2e").canonical();
        var canonicalHeading = canonical.elements().stream()
            .filter(e -> e.elementId().equals("e1"))
            .findFirst().orElseThrow();
        assertThat(canonicalHeading.documentStartOffset()).isNotEqualTo(start);
        assertThat(canonical.text().substring(
            canonicalHeading.documentStartOffset(), canonicalHeading.documentEndOffset()))
            .isEqualTo(canonicalHeading.text());
        EvidenceBinder.SourceSpanResult resolved = new EvidenceBinder().bindSourceSpan(
            payload, sourceBytes,
            new EvidenceBinder.SourceSpanCandidate("provenance", "e1", location.getLocationId(),
                EvidenceBinder.Grounding.EXACT, raw));
        assertThat(resolved.status()).isEqualTo(EvidenceBinder.Status.RESOLVED);
        assertThat(resolved.evidence().sourceStart()).isEqualTo(start);
        assertThat(resolved.evidence().sourceEnd()).isEqualTo(end);
        assertThat(resolved.evidence().sourceText()).isEqualTo(raw);
    }

    private static JsonNode read(String resource) throws Exception {
        try (InputStream input = CompatibilityReferenceTest.class.getClassLoader()
            .getResourceAsStream(resource)) {
            assertThat(input).as(resource).isNotNull();
            return new ObjectMapper().readTree(input);
        }
    }

    private static byte[] resource(String resource) throws Exception {
        try (InputStream input = CompatibilityReferenceTest.class.getClassLoader()
            .getResourceAsStream(resource)) {
            assertThat(input).as(resource).isNotNull();
            return input.readAllBytes();
        }
    }

    private static Path repositoryRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.exists(current.resolve("settings.gradle.kts"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("repository root not found");
    }

    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(
            MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
