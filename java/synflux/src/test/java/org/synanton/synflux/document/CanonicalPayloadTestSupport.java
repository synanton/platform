package org.synanton.synflux.document;

import org.synanton.extraction.v1.BindingKind;
import org.synanton.extraction.v1.BoundingBox;
import org.synanton.extraction.v1.CanonicalTextIdentity;
import org.synanton.extraction.v1.CanonicalTextRange;
import org.synanton.extraction.v1.DocumentElement;
import org.synanton.extraction.v1.DocumentElementType;
import org.synanton.extraction.v1.DocumentIdentity;
import org.synanton.extraction.v1.DocumentPayload;
import org.synanton.extraction.v1.DocumentProjection;
import org.synanton.extraction.v1.ElementLocation;
import org.synanton.extraction.v1.LineEndingPolicy;
import org.synanton.extraction.v1.LocationPrecision;
import org.synanton.extraction.v1.OffsetUnit;
import org.synanton.extraction.v1.PdfGeometry;
import org.synanton.extraction.v1.ProjectionOutcome;
import org.synanton.extraction.v1.Reproducibility;
import org.synanton.extraction.v1.SourceBinding;
import org.synanton.extraction.v1.SourceDescriptor;
import org.synanton.extraction.v1.SourceLocation;
import org.synanton.extraction.v1.TextNormalization;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/** Builds small canonical SCEP payloads for mapping tests. */
public final class CanonicalPayloadTestSupport {
    private static final String EXECUTION_ID = "test-execution";

    public record ElementSpec(
        String id,
        DocumentElementType type,
        String text,
        int start,
        int end,
        int level,
        List<String> childIds,
        List<SourceLocation> sourceLocations,
        boolean legacyLocation,
        int legacyPage,
        BoundingBox legacyBoundingBox
    ) {
        public ElementSpec {
            childIds = List.copyOf(childIds);
            sourceLocations = List.copyOf(sourceLocations);
        }

        public static ElementSpec element(String id, DocumentElementType type, String text,
                                          int start, int end) {
            return new ElementSpec(id, type, text, start, end, 0, List.of(), List.of(),
                false, 0, null);
        }

        public ElementSpec level(int level) {
            return new ElementSpec(id, type, text, start, end, level, childIds,
                sourceLocations, legacyLocation, legacyPage, legacyBoundingBox);
        }

        public ElementSpec children(String... ids) {
            return new ElementSpec(id, type, text, start, end, level, List.of(ids),
                sourceLocations, legacyLocation, legacyPage, legacyBoundingBox);
        }

        public ElementSpec sourceLocations(SourceLocation... locations) {
            return new ElementSpec(id, type, text, start, end, level, childIds,
                List.of(locations), legacyLocation, legacyPage, legacyBoundingBox);
        }

        public ElementSpec legacyLocation(int page, BoundingBox box) {
            return new ElementSpec(id, type, text, start, end, level, childIds,
                sourceLocations, true, page, box);
        }
    }

    private CanonicalPayloadTestSupport() {
    }

    public static DocumentPayload payload(
        String documentId,
        String sourceVersion,
        String mediaType,
        String sourceFormat,
        String canonicalText,
        List<ElementSpec> elements,
        Map<String, String> metadata
    ) {
        byte[] textBytes = canonicalText.getBytes(StandardCharsets.UTF_8);
        String sourceDigest = sha256(textBytes);
        String projectionDigest = "sha256:" + sourceDigest;
        CanonicalTextIdentity identity = CanonicalTextIdentity.newBuilder()
            .setCanonicalTextId("ct-v1:" + projectionDigest)
            .setCanonicalTextDigest(projectionDigest)
            .setEncoding("UTF-8")
            .setSourceDocumentId(documentId)
            .setSourceDigest(sourceDigest)
            .setSourceVersion(sourceVersion)
            .setExtractionExecutionId(EXECUTION_ID)
            .setNormalizationProfile("test-structure")
            .setNormalizationVersion("1")
            .setProjectionContractId("synanton.canonical-text")
            .setProjectionContractVersion("1")
            .setLineEndings(LineEndingPolicy.LINE_ENDING_LF)
            .setNormalization(TextNormalization.TEXT_NORMALIZATION_NFC)
            .build();

        DocumentPayload.Builder builder = DocumentPayload.newBuilder()
            .setMediaType(mediaType)
            .setFlattenedText(canonicalText)
            .setIdentity(DocumentIdentity.newBuilder().setDocumentId(documentId).build())
            .setSource(SourceDescriptor.newBuilder()
                .setMediaType(mediaType)
                .setSourceFormat(sourceFormat)
                .setSourceDigest(sourceDigest)
                .setSourceVersion(sourceVersion)
                .build())
            .addProjections(DocumentProjection.newBuilder()
                .setProjectionId("canonical-text")
                .setFormat("text/plain; charset=utf-8")
                .setContractId("synanton.canonical-text")
                .setContractVersion("1")
                .setOutcome(ProjectionOutcome.PROJECTION_OUTCOME_SUCCESS_LOSSLESS)
                .setDigest(projectionDigest)
                .setInlineContent(com.google.protobuf.ByteString.copyFrom(textBytes))
                .build());
        metadata.forEach(builder::putMetadata);
        for (ElementSpec spec : elements) {
            DocumentElement.Builder element = DocumentElement.newBuilder()
                .setId(spec.id())
                .setType(spec.type())
                .setText(spec.text())
                .setLevel(spec.level())
                .addAllChildIds(spec.childIds())
                .addAllSourceLocations(spec.sourceLocations())
                .setCanonicalTextRange(CanonicalTextRange.newBuilder()
                    .setIdentity(identity)
                    .setUnit(OffsetUnit.OFFSET_UNIT_UTF16_CODE_UNIT)
                    .setStart(spec.start())
                    .setEnd(spec.end())
                    .setNormalization(TextNormalization.TEXT_NORMALIZATION_NFC)
                    .setLineEndings(LineEndingPolicy.LINE_ENDING_LF)
                    .build());
            if (spec.legacyLocation()) {
                ElementLocation.Builder location = ElementLocation.newBuilder()
                    .setPage(spec.legacyPage());
                if (spec.legacyBoundingBox() != null) {
                    location.setBbox(spec.legacyBoundingBox());
                }
                element.setLocation(location.build());
            }
            builder.addElements(element);
        }
        return builder.build();
    }

    public static SourceLocation pdfGeometry(int page, double x0, double y0, double x1, double y1,
                                             String coordinateSystem, String unit) {
        return SourceLocation.newBuilder()
            .setLocationId("pdf-" + page + "-" + x0 + "-" + y0)
            .setSourceBinding(SourceBinding.newBuilder()
                .setKind(BindingKind.BINDING_KIND_INHERIT_DOCUMENT)
                .build())
            .setPrecision(LocationPrecision.LOCATION_PRECISION_EXACT)
            .setReproducibility(Reproducibility.REPRODUCIBILITY_EXACT_FROM_SOURCE)
            .setPdfGeometry(PdfGeometry.newBuilder()
                .setPageNumber(page)
                .setBbox(BoundingBox.newBuilder()
                    .setX0(x0).setY0(y0).setX1(x1).setY1(y1).build())
                .setCoordinateSystem(coordinateSystem)
                .setUnit(unit)
                .build())
            .build();
    }

    public static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
