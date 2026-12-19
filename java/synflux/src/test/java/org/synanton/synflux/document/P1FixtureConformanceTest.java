package org.synanton.synflux.document;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Structural conformance for the synthetic CC0 IT Books excerpt using its canonical SCEP payload.
 * This is not the A2 evaluation fixture and makes no quality/entity judgments.
 */
class P1FixtureConformanceTest {

    private static final String FIXTURE = "fixtures/p1-cc0-it-books.md";

    @Test
    void fixtureConformsAcrossTwoCanonicalMappings() throws Exception {
        byte[] bytes = fixture();
        CompatibilityReference.Fixture reference = CompatibilityReference.fixture("p1-cc0");
        assertThat(sha256(bytes)).isEqualTo(reference.sourceSha256());
        CanonicalDocumentStructureMapper.Mapping mapping = CanonicalEvaluationFixtures.map(
            "p1-cc0", "tenant-a", "source-p1");
        DocumentStructure first = mapping.canonical();
        DocumentStructure second = CanonicalEvaluationFixtures.map(
            "p1-cc0", "tenant-a", "source-p1").canonical();

        assertThat(mapping.legacyCompatibility().text()).isEqualTo(first.text());
        assertThat(first.parserName()).isEqualTo("text-adapter");
        assertThat(first.parserVersion()).isEqualTo("1.0");
        assertThat(first.normalizationVersion()).isEqualTo("scep-markdown-structural:1");
        assertThat(first.chunkingConfig()).isEqualTo("scep-structural-sections-v1");
        assertThat(first.sourceId()).isEqualTo("source-p1");
        assertThat(first.sourceVersionId()).isEqualTo("version-1");

        assertThat(ids(first)).containsExactlyElementsOf(ids(second));
        assertThat(chunkIds(first)).containsExactlyElementsOf(chunkIds(second));

        for (DocumentStructure.Element element : first.elements()) {
            assertThat(element.geometryStatus()).isEqualTo(DocumentStructure.GeometryStatus.NOT_APPLICABLE);
            assertThat(element.boundingBox()).isNull();
            assertThat(element.parserName()).isEqualTo(first.parserName());
            assertThat(first.text().substring(element.documentStartOffset(), element.documentEndOffset()))
                .isEqualTo(element.text());
            DocumentStructure.Chunk chunk = first.chunks().stream()
                .filter(c -> c.chunkId().equals(element.chunkId()))
                .findFirst().orElseThrow();
            assertThat(chunk.text().substring(element.chunkStartOffset(), element.chunkEndOffset()))
                .isEqualTo(element.text());
        }
        for (DocumentStructure.Chunk chunk : first.chunks()) {
            assertThat(first.text().substring(chunk.documentStartOffset(), chunk.documentEndOffset()))
                .isEqualTo(chunk.text());
        }

        StructuralEvidenceResolver.Evidence evidence = new StructuralEvidenceResolver()
            .resolveDocumentSpan(first, first.text().indexOf("A page is"),
                first.text().indexOf("A page is") + "A page is".length());
        assertThat(evidence.text()).isEqualTo("A page is");
        assertThat(evidence.elements()).isNotEmpty();
        assertThat(evidence.elements().getFirst().geometryStatus())
            .isEqualTo(DocumentStructure.GeometryStatus.NOT_APPLICABLE);
    }

    private static List<String> ids(DocumentStructure structure) {
        return structure.elements().stream().map(DocumentStructure.Element::elementId).toList();
    }

    private static List<String> chunkIds(DocumentStructure structure) {
        return structure.chunks().stream().map(DocumentStructure.Chunk::chunkId).toList();
    }

    private static byte[] fixture() throws Exception {
        try (InputStream input = P1FixtureConformanceTest.class.getClassLoader().getResourceAsStream(FIXTURE)) {
            assertThat(input).as("fixture resource " + FIXTURE).isNotNull();
            return input.readAllBytes();
        }
    }

    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }
}
