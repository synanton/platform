package org.synanton.synflux.document;

import org.junit.jupiter.api.Test;
import org.synanton.extraction.v1.BoundingBox;
import org.synanton.extraction.v1.DocumentElementType;
import org.synanton.extraction.v1.DocumentPayload;
import org.synanton.extraction.v1.SourceLocation;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CanonicalDocumentStructureMapperTest {

    private static final CanonicalDocumentStructureMapper.Context CONTEXT =
        new CanonicalDocumentStructureMapper.Context("tenant-a", "source-1", "text-adapter", "1.0");

    @Test
    void mapsHeadingsParagraphsListsAndHierarchyFromCanonicalPayload() {
        String text = "Title\nitem one\nitem two\nBody";
        DocumentPayload payload = CanonicalPayloadTestSupport.payload(
            "doc-md", "version-1", "text/markdown", "markdown", text,
            List.of(
                CanonicalPayloadTestSupport.ElementSpec
                    .element("e1", DocumentElementType.ELEMENT_HEADING, "Title", 0, 5).level(1),
                CanonicalPayloadTestSupport.ElementSpec
                    .element("e2", DocumentElementType.ELEMENT_LIST, "", 6, 23)
                    .level(1).children("e3", "e4"),
                CanonicalPayloadTestSupport.ElementSpec
                    .element("e3", DocumentElementType.ELEMENT_LIST_ITEM, "item one", 6, 14).level(1),
                CanonicalPayloadTestSupport.ElementSpec
                    .element("e4", DocumentElementType.ELEMENT_LIST_ITEM, "item two", 15, 23).level(1),
                CanonicalPayloadTestSupport.ElementSpec
                    .element("e5", DocumentElementType.ELEMENT_PARAGRAPH, "Body", 24, 28)),
            Map.of("Author", "Ada", "Edition", "1", "hidden", "metadata"));

        CanonicalDocumentStructureMapper.Mapping mapping =
            CanonicalDocumentStructureMapper.map(payload, CONTEXT);
        DocumentStructure structure = mapping.canonical();

        assertThat(structure.text()).isEqualTo(text);
        assertThat(structure.parserName()).isEqualTo("text-adapter");
        assertThat(structure.parserVersion()).isEqualTo("1.0");
        assertThat(structure.normalizationVersion()).isEqualTo("test-structure:1");
        assertThat(structure.elements())
            .extracting(DocumentStructure.Element::elementId)
            .containsExactly("e1", "e2", "e3", "e4", "e5");
        assertThat(structure.elements())
            .extracting(DocumentStructure.Element::elementType)
            .containsExactly(
                DocumentStructure.ElementType.HEADING,
                DocumentStructure.ElementType.LIST,
                DocumentStructure.ElementType.LIST,
                DocumentStructure.ElementType.LIST,
                DocumentStructure.ElementType.PARAGRAPH);
        assertThat(structure.elements())
            .extracting(DocumentStructure.Element::documentStartOffset)
            .containsExactly(0, 6, 6, 15, 24);
        assertThat(structure.elements())
            .allSatisfy(element -> assertThat(element.geometryStatus())
                .isEqualTo(DocumentStructure.GeometryStatus.NOT_APPLICABLE));
        assertThat(mapping.hierarchy()).containsEntry("e2", List.of("e3", "e4"));
        assertThat(mapping.hierarchy()).containsEntry("e1", List.of());
        assertThat(mapping.metadata())
            .containsEntry("Author", "Ada")
            .containsEntry("Edition", "1")
            .containsEntry("hidden", "metadata");
        assertThat(structure.elements())
            .noneSatisfy(element -> assertThat(element.text()).contains("metadata"));
        assertThat(mapping.sourceLocations()).containsKeys("e1", "e2");
        assertThat(structure.chunks()).hasSize(1);
        assertThat(structure.chunks().getFirst().sectionPath()).isEqualTo("Title");
        assertThat(structure.chunks().getFirst().text()).isEqualTo(text);
    }

    @Test
    void mapsTableHierarchyAndIsolatesMetadataFromCanonicalFixture() {
        CanonicalDocumentStructureMapper.Mapping mapping = CanonicalEvaluationFixtures.map(
            "synthetic", "synthetic", "synthetic-distributed-systems-primer-v1");
        DocumentStructure structure = mapping.canonical();

        DocumentStructure.Element table = structure.elements().stream()
            .filter(e -> e.elementId().equals("e24"))
            .findFirst().orElseThrow();
        assertThat(table.elementType()).isEqualTo(DocumentStructure.ElementType.TABLE);
        assertThat(table.text()).startsWith("Term | Short description");
        assertThat(table.documentStartOffset()).isEqualTo(2265);
        assertThat(table.documentEndOffset()).isEqualTo(2593);
        DocumentStructure.Element row = structure.elements().stream()
            .filter(e -> e.elementId().equals("e25"))
            .findFirst().orElseThrow();
        DocumentStructure.Element cell = structure.elements().stream()
            .filter(e -> e.elementId().equals("e26"))
            .findFirst().orElseThrow();
        assertThat(row.elementType()).isEqualTo(DocumentStructure.ElementType.TABLE);
        assertThat(cell.elementType()).isEqualTo(DocumentStructure.ElementType.TABLE);
        assertThat(mapping.hierarchy()).containsEntry("e24", List.of(
            "e25", "e28", "e31", "e34", "e37", "e40", "e43", "e46"));
        assertThat(mapping.hierarchy()).containsEntry("e25", List.of("e26", "e27"));
        assertThat(mapping.metadata()).containsKey("Author");
        assertThat(structure.elements())
            .noneSatisfy(e -> assertThat(e.text())
                .contains("SPDX-License-Identifier")
                .contains("**Author:**"));
        assertThat(mapping.canonical().elements().stream()
            .map(DocumentStructure.Element::elementId))
            .contains("e24", "e25", "e26");
        assertThat(mapping.canonical().chunks().stream()
            .filter(c -> c.elementIds().contains("e24"))
            .findFirst().orElseThrow().sectionPath())
            .endsWith("Appendix A: Compact Reference");
    }

    @Test
    void mapsPagesBboxesAndMakesMissingOrUntypedCoordinatesExplicit() {
        String text = "First\nSecond\nMissing\nUntyped";
        DocumentPayload payload = CanonicalPayloadTestSupport.payload(
            "doc-pdf", "version-1", "application/pdf", "pdf", text,
            List.of(
                CanonicalPayloadTestSupport.ElementSpec
                    .element("e1", DocumentElementType.ELEMENT_PARAGRAPH, "First", 0, 5)
                    .sourceLocations(CanonicalPayloadTestSupport.pdfGeometry(
                        1, 0, 0, 10, 20, "PDF_BOTTOM_LEFT", "POINT")),
                CanonicalPayloadTestSupport.ElementSpec
                    .element("e2", DocumentElementType.ELEMENT_PARAGRAPH, "Second", 6, 12)
                    .sourceLocations(CanonicalPayloadTestSupport.pdfGeometry(
                        2, 1, 2, 11, 22, "PDF_BOTTOM_LEFT", "POINT")),
                CanonicalPayloadTestSupport.ElementSpec
                    .element("e3", DocumentElementType.ELEMENT_PARAGRAPH, "Missing", 13, 20),
                CanonicalPayloadTestSupport.ElementSpec
                    .element("e4", DocumentElementType.ELEMENT_PARAGRAPH, "Untyped", 21, 28)
                    .legacyLocation(3, BoundingBox.newBuilder()
                        .setX0(1).setY0(2).setX1(3).setY1(4).build())),
            Map.of());

        CanonicalDocumentStructureMapper.Mapping mapping =
            CanonicalDocumentStructureMapper.map(payload, CONTEXT);
        DocumentStructure structure = mapping.canonical();

        assertThat(structure.pages()).hasSize(2);
        assertThat(structure.pages()).allSatisfy(page -> {
            assertThat(page.coordinateSystem()).isEqualTo("PDF_BOTTOM_LEFT");
            assertThat(page.unit()).isEqualTo("POINT");
            assertThat(page.width()).isNaN();
            assertThat(page.height()).isNaN();
        });
        DocumentStructure.Element first = element(structure, "e1");
        assertThat(first.geometryStatus()).isEqualTo(DocumentStructure.GeometryStatus.AVAILABLE);
        assertThat(first.pageNumber()).isEqualTo(1);
        assertThat(first.boundingBox())
            .isEqualTo(new DocumentStructure.BoundingBox(0, 0, 10, 20));
        DocumentStructure.Element second = element(structure, "e2");
        assertThat(second.geometryStatus()).isEqualTo(DocumentStructure.GeometryStatus.AVAILABLE);
        assertThat(second.pageNumber()).isEqualTo(2);
        assertThat(second.boundingBox())
            .isEqualTo(new DocumentStructure.BoundingBox(1, 2, 11, 22));
        DocumentStructure.Element missing = element(structure, "e3");
        assertThat(missing.geometryStatus()).isEqualTo(DocumentStructure.GeometryStatus.UNAVAILABLE);
        assertThat(missing.pageNumber()).isNull();
        assertThat(missing.boundingBox()).isNull();
        DocumentStructure.Element untyped = element(structure, "e4");
        assertThat(untyped.geometryStatus()).isEqualTo(DocumentStructure.GeometryStatus.UNAVAILABLE);
        assertThat(untyped.pageNumber()).isEqualTo(3);
        assertThat(untyped.boundingBox()).isNull();

        assertThat(mapping.differences()).anyMatch(d -> d.code().equals("PAGE_DIMENSIONS_UNAVAILABLE"));
        assertThat(mapping.differences()).anyMatch(d ->
            d.code().equals("GEOMETRY_UNAVAILABLE") && d.detail().equals("e3"));
        assertThat(mapping.differences()).anyMatch(d ->
            d.code().equals("UNTYPED_ELEMENT_LOCATION") && d.detail().equals("e4"));
        assertThat(mapping.sourceLocations().get("e1")).hasSize(1);
        assertThat(mapping.sourceLocations().get("e1").getFirst().getPdfGeometry().getPageNumber())
            .isEqualTo(1);
    }

    @Test
    void rejectsAmbiguousOrInvalidTypedGeometryWithoutGuessing() {
        DocumentPayload payload = CanonicalPayloadTestSupport.payload(
            "doc-pdf", "version-1", "application/pdf", "pdf", "Ambiguous\nInvalid",
            List.of(
                CanonicalPayloadTestSupport.ElementSpec
                    .element("e1", DocumentElementType.ELEMENT_PARAGRAPH, "Ambiguous", 0, 9)
                    .sourceLocations(
                        CanonicalPayloadTestSupport.pdfGeometry(
                            1, 0, 0, 10, 20, "PDF_BOTTOM_LEFT", "POINT"),
                        CanonicalPayloadTestSupport.pdfGeometry(
                            2, 0, 0, 10, 20, "PDF_BOTTOM_LEFT", "POINT")),
                CanonicalPayloadTestSupport.ElementSpec
                    .element("e2", DocumentElementType.ELEMENT_PARAGRAPH, "Invalid", 10, 17)
                    .sourceLocations(CanonicalPayloadTestSupport.pdfGeometry(
                        1, 10, 0, 5, 20, "PDF_BOTTOM_LEFT", "POINT"))),
            Map.of());

        CanonicalDocumentStructureMapper.Mapping mapping =
            CanonicalDocumentStructureMapper.map(payload, CONTEXT);

        assertThat(element(mapping.canonical(), "e1").geometryStatus())
            .isEqualTo(DocumentStructure.GeometryStatus.UNAVAILABLE);
        assertThat(element(mapping.canonical(), "e1").boundingBox()).isNull();
        assertThat(element(mapping.canonical(), "e2").geometryStatus())
            .isEqualTo(DocumentStructure.GeometryStatus.UNAVAILABLE);
        assertThat(element(mapping.canonical(), "e2").boundingBox()).isNull();
        assertThat(mapping.canonical().pages()).isEmpty();
        assertThat(mapping.differences()).anyMatch(d -> d.code().equals("PDF_GEOMETRY_AMBIGUOUS"));
        assertThat(mapping.differences()).anyMatch(d -> d.code().equals("PDF_GEOMETRY_INVALID"));
    }

    @Test
    void rejectsPayloadWithoutValidCanonicalTextProjection() {
        DocumentPayload payload = CanonicalPayloadTestSupport.payload(
            "doc-md", "version-1", "text/markdown", "markdown", "Body",
            List.of(CanonicalPayloadTestSupport.ElementSpec
                .element("e1", DocumentElementType.ELEMENT_PARAGRAPH, "Body", 0, 4)),
            Map.of()).toBuilder().clearProjections().build();

        assertThatThrownBy(() -> CanonicalDocumentStructureMapper.map(payload, CONTEXT))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("CANONICAL_EVIDENCE_UNAVAILABLE");
    }

    private static DocumentStructure.Element element(DocumentStructure structure, String id) {
        return structure.elements().stream()
            .filter(e -> e.elementId().equals(id))
            .findFirst().orElseThrow();
    }
}
