package org.synanton.synflux.document;

import org.synanton.extraction.v1.BoundingBox;
import org.synanton.extraction.v1.CanonicalTextRange;
import org.synanton.extraction.v1.DocumentElement;
import org.synanton.extraction.v1.DocumentElementType;
import org.synanton.extraction.v1.DocumentPayload;
import org.synanton.extraction.v1.PdfGeometry;
import org.synanton.extraction.v1.SourceLocation;
import org.synanton.synflux.chunking.CanonicalTextEvidence;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Evaluation/conformance-only mapping from canonical SCEP payloads into the historical
 * {@link DocumentStructure} evidence model.
 *
 * <p>The canonical view uses canonical payload identity, text, ordering, hierarchy and typed
 * source-location geometry. The legacy compatibility view is an explicit frozen-reference
 * projection used only to verify unchanged P1/A2/A4 evaluation outputs; it keeps the historical
 * deterministic identity, section boundaries and parser provenance while sourcing content from
 * the canonical payload. Every intentional difference is reported in {@link Mapping#differences()}.
 */
public final class CanonicalDocumentStructureMapper {

    private static final String LEGACY_PARSER = "Synanton Markdown Adapter";
    private static final String LEGACY_PARSER_VERSION = "1";
    private static final String LEGACY_NORMALIZATION = "NFC_UTF16_V1";
    private static final String LEGACY_CHUNKING = "markdown-heading-v1";

    public record Context(
        String tenantId,
        String sourceId,
        String processorName,
        String processorVersion
    ) {
        public Context {
            requireText(tenantId, "tenantId");
            requireText(sourceId, "sourceId");
            processorName = processorName == null || processorName.isBlank()
                ? "content-extractor" : processorName;
            processorVersion = processorVersion == null || processorVersion.isBlank()
                ? "unknown" : processorVersion;
        }

        public Context(String tenantId, String sourceId) {
            this(tenantId, sourceId, "content-extractor", "unknown");
        }
    }

    public record Difference(String code, String detail) {
        public Difference {
            requireText(code, "code");
            detail = detail == null ? "" : detail;
        }
    }

    public record Mapping(
        DocumentStructure canonical,
        DocumentStructure legacyCompatibility,
        List<Difference> differences,
        Map<String, List<String>> hierarchy,
        Map<String, List<SourceLocation>> sourceLocations,
        Map<String, String> metadata,
        Map<String, String> compatibilityToCanonicalElementIds
    ) {
        public Mapping {
            Objects.requireNonNull(canonical, "canonical");
            Objects.requireNonNull(legacyCompatibility, "legacyCompatibility");
            differences = List.copyOf(differences);
            hierarchy = immutableListMap(hierarchy);
            sourceLocations = immutableListMap(sourceLocations);
            metadata = Map.copyOf(metadata);
            compatibilityToCanonicalElementIds = Map.copyOf(compatibilityToCanonicalElementIds);
        }
    }

    private CanonicalDocumentStructureMapper() {
    }

    public static Mapping map(DocumentPayload payload, Context context) {
        Objects.requireNonNull(payload, "payload");
        Objects.requireNonNull(context, "context");
        if (!payload.hasSource()) {
            throw new IllegalArgumentException("canonical source descriptor is required");
        }
        String sourceVersionId = payload.getSource().getSourceVersion();
        requireText(sourceVersionId, "source.sourceVersion");
        requireText(payload.getSource().getSourceDigest(), "source.sourceDigest");
        String mediaType = !payload.getSource().getMediaType().isBlank()
            ? payload.getSource().getMediaType() : payload.getMediaType();
        requireText(mediaType, "mediaType");
        String sourceFormat = payload.getSource().getSourceFormat();
        requireText(sourceFormat, "source.sourceFormat");
        if (!payload.hasIdentity()) {
            throw new IllegalArgumentException("canonical document identity is required");
        }
        String documentId = payload.getIdentity().getDocumentId();
        requireText(documentId, "identity.documentId");

        CanonicalTextEvidence canonicalEvidence = CanonicalTextEvidence.from(payload);
        if (!canonicalEvidence.available()) {
            throw new IllegalArgumentException(
                "valid canonical text projection is required: " + canonicalEvidence.reason());
        }
        String text = canonicalEvidence.text();
        String normalizationProfile = canonicalNormalizationProfile(payload);
        List<Difference> differences = new ArrayList<>();
        boolean pageBased = isPageBased(mediaType, sourceFormat);

        Map<String, List<String>> hierarchy = new LinkedHashMap<>();
        Map<String, List<SourceLocation>> sourceLocations = new LinkedHashMap<>();
        Set<String> childIds = new HashSet<>();
        for (DocumentElement element : payload.getElementsList()) {
            hierarchy.put(element.getId(), List.copyOf(element.getChildIdsList()));
            sourceLocations.put(element.getId(), List.copyOf(element.getSourceLocationsList()));
            childIds.addAll(element.getChildIdsList());
        }

        GeometryResolver geometry = new GeometryResolver(pageBased, differences);
        List<Draft> canonicalDrafts = new ArrayList<>();
        for (DocumentElement element : payload.getElementsList()) {
            if (element.getId().isBlank()) {
                differences.add(new Difference("CANONICAL_ELEMENT_ID_MISSING",
                    "element text=" + element.getText()));
                continue;
            }
            CanonicalTextEvidence.Range range = canonicalEvidence.range(element.getId()).orElse(null);
            if (range == null) {
                differences.add(new Difference("CANONICAL_ELEMENT_RANGE_ABSENT",
                    element.getId()));
                continue;
            }
            ResolvedGeometry resolved = geometry.resolve(element);
            canonicalDrafts.add(new Draft(
                element.getId(), element.getId(), range.start(), range.end(),
                mapType(element.getType()), element.getText(), resolved.pageNumber(),
                resolved.boundingBox(), resolved.status(), element.getLevel()));
        }
        if (!geometry.pages().isEmpty()) {
            differences.add(new Difference("PAGE_DIMENSIONS_UNAVAILABLE",
                geometry.pages().size()
                    + " page(s); width/height absent from canonical payload"));
        }

        DocumentStructure canonical = buildStructure(
            text, canonicalDrafts, context, sourceVersionId, documentId, mediaType,
            normalizationProfile, "scep-structural-sections-v1",
            context.processorName(), context.processorVersion(), geometry.pages());

        List<Draft> legacyDrafts = legacyDrafts(
            payload, canonicalDrafts, childIds, text, differences);
        DocumentStructure legacy = buildStructure(
            text, legacyDrafts, context, sourceVersionId, documentId, mediaType,
            LEGACY_NORMALIZATION, LEGACY_CHUNKING,
            LEGACY_PARSER, LEGACY_PARSER_VERSION, geometry.pages());

        Map<String, String> legacyToCanonical = new LinkedHashMap<>();
        for (Draft draft : legacyDrafts) {
            if (draft.canonicalId() != null) {
                legacyToCanonical.put(draft.id(), draft.canonicalId());
            }
        }
        addCompatibilityDifferences(differences, canonical, legacy, legacyDrafts);
        differences.sort(Comparator.comparing(Difference::code)
            .thenComparing(Difference::detail));

        return new Mapping(
            canonical, legacy, differences, hierarchy, sourceLocations,
            new LinkedHashMap<>(payload.getMetadataMap()), legacyToCanonical);
    }

    private static List<Draft> legacyDrafts(
        DocumentPayload payload,
        List<Draft> canonicalDrafts,
        Set<String> childIds,
        String text,
        List<Difference> differences
    ) {
        List<Draft> source = canonicalDrafts.stream()
            .filter(d -> !childIds.contains(d.canonicalId()))
            .sorted(Comparator.comparingInt(Draft::documentStartOffset))
            .toList();
        List<Draft> result = new ArrayList<>();
        int cursor = 0;
        for (Draft top : source) {
            if (top.documentStartOffset() > cursor) {
                addPreambleDrafts(result, text, cursor, top.documentStartOffset(), differences);
            }
            String legacyText = top.text();
            if (top.type() == DocumentStructure.ElementType.TABLE) {
                differences.add(new Difference("CONDITIONAL_TABLE_REPRESENTATION",
                    top.canonicalId()
                        + " uses canonical table text without raw pipe/separator syntax"));
            }
            if (top.type() == DocumentStructure.ElementType.LIST) {
                String slice = text.substring(top.documentStartOffset(), top.documentEndOffset());
                if (!slice.equals(legacyText)) {
                    legacyText = slice;
                    differences.add(new Difference("LIST_REPRESENTATION_CANONICAL",
                        "top-level list text uses canonical structural slice"));
                }
            }
            result.add(new Draft(null, top.canonicalId(), top.documentStartOffset(),
                top.documentEndOffset(), top.type(), legacyText, top.pageNumber(),
                top.boundingBox(), top.geometryStatus(), top.level()));
            cursor = top.documentEndOffset();
        }
        if (cursor < text.length()) {
            addPreambleDrafts(result, text, cursor, text.length(), differences);
        }
        result.sort(Comparator.comparingInt(Draft::documentStartOffset));
        for (int i = 0; i < result.size(); i++) {
            Draft d = result.get(i);
            result.set(i, new Draft(
                legacyId(payload.getIdentity().getDocumentId(), "element", i),
                d.canonicalId(), d.documentStartOffset(), d.documentEndOffset(),
                d.type(), d.text(), d.pageNumber(), d.boundingBox(),
                d.geometryStatus(), d.level()));
        }
        return result;
    }

    private static void addPreambleDrafts(List<Draft> target, String text, int regionStart,
                                          int regionEnd, List<Difference> differences) {
        int start = regionStart;
        int end = regionEnd;
        if (start < end && text.charAt(start) == '\n') {
            start++;
        }
        if (end > start && text.charAt(end - 1) == '\n') {
            end--;
        }
        if (start >= end || text.substring(start, end).isBlank()) {
            return;
        }
        int segmentStart = start;
        for (int i = start; i <= end; i++) {
            boolean split = i == end || text.charAt(i) == '\n';
            if (!split) {
                continue;
            }
            int segEnd = i;
            while (segmentStart < segEnd && text.charAt(segmentStart) == '\n') {
                segmentStart++;
            }
            while (segEnd > segmentStart && text.charAt(segEnd - 1) == '\n') {
                segEnd--;
            }
            if (segEnd > segmentStart && !text.substring(segmentStart, segEnd).isBlank()) {
                target.add(new Draft(null, null, segmentStart, segEnd,
                    DocumentStructure.ElementType.PARAGRAPH,
                    text.substring(segmentStart, segEnd), null, null,
                    DocumentStructure.GeometryStatus.NOT_APPLICABLE, 0));
                differences.add(new Difference("LEGACY_PREAMBLE_ELEMENT",
                    segmentStart + ".." + segEnd));
            }
            segmentStart = i + 1;
        }
    }

    private static DocumentStructure buildStructure(
        String text,
        List<Draft> drafts,
        Context context,
        String sourceVersionId,
        String documentId,
        String mediaType,
        String normalizationVersion,
        String chunkingConfig,
        String parserName,
        String parserVersion,
        List<ResolvedPage> pages
    ) {
        List<Draft> ordered = drafts.stream()
            .sorted(Comparator.comparingInt(Draft::documentStartOffset))
            .toList();
        List<ChunkBoundary> boundaries = new ArrayList<>();
        boundaries.add(new ChunkBoundary(0, ""));
        String[] headingStack = new String[6];
        for (Draft draft : ordered) {
            if (draft.type() != DocumentStructure.ElementType.HEADING) {
                continue;
            }
            int level = Math.max(1, Math.min(6, draft.level() == 0 ? 1 : draft.level()));
            headingStack[level - 1] = draft.text();
            for (int i = level; i < headingStack.length; i++) {
                headingStack[i] = null;
            }
            String path = String.join(" > ", nonNull(headingStack));
            int start = draft.documentStartOffset();
            if (start == 0) {
                boundaries.set(0, new ChunkBoundary(0, path));
            } else if (start > boundaries.getLast().start()) {
                boundaries.add(new ChunkBoundary(start, path));
            }
        }

        List<DocumentStructure.Chunk> chunks = new ArrayList<>();
        for (int i = 0; i < boundaries.size(); i++) {
            int start = boundaries.get(i).start();
            int end = i + 1 < boundaries.size()
                ? boundaries.get(i + 1).start() - 1 : text.length();
            if (end < start) {
                end = start;
            }
            String chunkId = legacyId(documentId, "chunk", i);
            List<String> elementIds = new ArrayList<>();
            for (Draft draft : ordered) {
                if (draft.documentStartOffset() >= start && draft.documentEndOffset() <= end) {
                    elementIds.add(draft.id());
                }
            }
            chunks.add(new DocumentStructure.Chunk(
                chunkId, i, boundaries.get(i).sectionPath(), start, end,
                text.substring(start, end), elementIds));
        }

        List<DocumentStructure.Element> elements = new ArrayList<>();
        for (Draft draft : ordered) {
            DocumentStructure.Chunk chunk = chunks.stream()
                .filter(c -> c.documentStartOffset() <= draft.documentStartOffset()
                    && c.documentEndOffset() >= draft.documentEndOffset())
                .findFirst().orElse(chunks.getLast());
            elements.add(new DocumentStructure.Element(
                draft.id(), draft.pageNumber(), draft.type(), elements.size(), chunk.chunkId(),
                draft.documentStartOffset() - chunk.documentStartOffset(),
                draft.documentEndOffset() - chunk.documentStartOffset(),
                draft.documentStartOffset(), draft.documentEndOffset(),
                draft.boundingBox(), draft.geometryStatus(), draft.text(),
                parserName, parserVersion));
        }
        List<DocumentStructure.Page> mappedPages = pages.stream()
            .sorted(Comparator.comparingInt(ResolvedPage::pageNumber))
            .map(p -> new DocumentStructure.Page(
                p.pageNumber(), Float.NaN, Float.NaN, p.coordinateSystem(), p.unit()))
            .toList();
        return new DocumentStructure(
            context.tenantId(), context.sourceId(), sourceVersionId,
            documentId, mediaType, normalizationVersion, chunkingConfig,
            parserName, parserVersion, text, mappedPages, elements, chunks);
    }

    private static void addCompatibilityDifferences(
        List<Difference> differences,
        DocumentStructure canonical,
        DocumentStructure legacy,
        List<Draft> legacyDrafts
    ) {
        if (!canonical.elements().isEmpty()) {
            differences.add(new Difference("CANONICAL_ELEMENT_IDENTITY",
                "canonical payload ids replace legacy ordinal UUIDs"));
        }
        if (!canonical.parserName().equals(legacy.parserName())
            || !canonical.parserVersion().equals(legacy.parserVersion())
            || !canonical.normalizationVersion().equals(legacy.normalizationVersion())
            || !canonical.chunkingConfig().equals(legacy.chunkingConfig())) {
            differences.add(new Difference("CANONICAL_PROVENANCE",
                canonical.parserName() + "/" + canonical.parserVersion() + "/"
                    + canonical.normalizationVersion() + "/" + canonical.chunkingConfig()));
        }
        long preambleCount = legacyDrafts.stream().filter(d -> d.canonicalId() == null).count();
        if (preambleCount > 0) {
            differences.add(new Difference("LEGACY_PREAMBLE_ELEMENTS",
                preambleCount + " non-structural preamble segment(s) exist only in legacy view"));
        }
        if (!canonical.elements().isEmpty()
            && canonical.elements().size() != legacy.elements().size()) {
            differences.add(new Difference("CANONICAL_HIERARCHY_EXPANSION",
                canonical.elements().size() + " canonical elements vs "
                    + legacy.elements().size() + " compatibility elements"));
        }
    }

    private static String canonicalNormalizationProfile(DocumentPayload payload) {
        String profile = "";
        String version = "";
        for (DocumentElement element : payload.getElementsList()) {
            CanonicalTextRange range = element.getCanonicalTextRange();
            if (range.hasIdentity()) {
                profile = range.getIdentity().getNormalizationProfile();
                version = range.getIdentity().getNormalizationVersion();
                if (!profile.isBlank()) {
                    break;
                }
            }
        }
        if (profile.isBlank()) {
            profile = "canonical-text";
        }
        if (version.isBlank()) {
            version = "1";
        }
        return profile + ":" + version;
    }

    private static boolean isPageBased(String mediaType, String sourceFormat) {
        String normalizedMedia = mediaType.toLowerCase(Locale.ROOT);
        String normalizedFormat = sourceFormat.toLowerCase(Locale.ROOT);
        if (normalizedMedia.contains("pdf") || normalizedFormat.equals("pdf")) {
            return true;
        }
        return !(normalizedFormat.equals("markdown") || normalizedFormat.equals("text")
            || normalizedFormat.equals("html") || normalizedMedia.startsWith("text/"));
    }

    private static DocumentStructure.ElementType mapType(DocumentElementType type) {
        return switch (type) {
            case ELEMENT_HEADING -> DocumentStructure.ElementType.HEADING;
            case ELEMENT_PARAGRAPH, ELEMENT_CAPTION, ELEMENT_FOOTNOTE, ELEMENT_HEADER,
                 ELEMENT_FOOTER, ELEMENT_SECTION -> DocumentStructure.ElementType.PARAGRAPH;
            case ELEMENT_LIST, ELEMENT_LIST_ITEM -> DocumentStructure.ElementType.LIST;
            case ELEMENT_TABLE, ELEMENT_TABLE_ROW, ELEMENT_TABLE_CELL ->
                DocumentStructure.ElementType.TABLE;
            case ELEMENT_CODE_BLOCK -> DocumentStructure.ElementType.CODE;
            case ELEMENT_IMAGE, ELEMENT_FIGURE -> DocumentStructure.ElementType.FIGURE;
            default -> DocumentStructure.ElementType.OTHER;
        };
    }

    private static boolean finite(float... values) {
        for (float value : values) {
            if (!Float.isFinite(value)) {
                return false;
            }
        }
        return true;
    }

    private static List<String> nonNull(String[] values) {
        List<String> result = new ArrayList<>();
        for (String value : values) {
            if (value != null) {
                result.add(value);
            }
        }
        return result;
    }

    private static String legacyId(String documentId, String kind, int ordinal) {
        String value = documentId + "|" + kind + "|" + ordinal;
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8)).toString();
    }

    private static void requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
    }

    private static <T> Map<String, List<T>> immutableListMap(Map<String, List<T>> map) {
        Map<String, List<T>> copy = new LinkedHashMap<>();
        map.forEach((k, v) -> copy.put(k, List.copyOf(v)));
        return Map.copyOf(copy);
    }

    private record Draft(
        String id,
        String canonicalId,
        int documentStartOffset,
        int documentEndOffset,
        DocumentStructure.ElementType type,
        String text,
        Integer pageNumber,
        DocumentStructure.BoundingBox boundingBox,
        DocumentStructure.GeometryStatus geometryStatus,
        int level
    ) {}

    private record ChunkBoundary(int start, String sectionPath) {}

    private record ResolvedGeometry(
        Integer pageNumber,
        DocumentStructure.BoundingBox boundingBox,
        DocumentStructure.GeometryStatus status
    ) {}

    private record ResolvedPage(int pageNumber, String coordinateSystem, String unit) {}

    private record TypedGeometry(ResolvedGeometry geometry, ResolvedPage page) {}

    private static final class GeometryResolver {
        private final boolean pageBased;
        private final List<Difference> differences;
        private final Map<Integer, ResolvedPage> pages = new LinkedHashMap<>();

        private GeometryResolver(boolean pageBased, List<Difference> differences) {
            this.pageBased = pageBased;
            this.differences = differences;
        }

        ResolvedGeometry resolve(DocumentElement element) {
            if (!pageBased) {
                return new ResolvedGeometry(null, null,
                    DocumentStructure.GeometryStatus.NOT_APPLICABLE);
            }
            List<TypedGeometry> typed = new ArrayList<>();
            for (SourceLocation location : element.getSourceLocationsList()) {
                if (location.getLocationCase() != SourceLocation.LocationCase.PDF_GEOMETRY) {
                    continue;
                }
                PdfGeometry pdf = location.getPdfGeometry();
                if (pdf.getPageNumber() <= 0 || !pdf.hasBbox()
                    || pdf.getCoordinateSystem().isBlank() || pdf.getUnit().isBlank()) {
                    differences.add(new Difference("PDF_GEOMETRY_INCOMPLETE", element.getId()));
                    continue;
                }
                BoundingBox box = pdf.getBbox();
                float x0 = (float) box.getX0();
                float y0 = (float) box.getY0();
                float x1 = (float) box.getX1();
                float y1 = (float) box.getY1();
                if (!finite(x0, y0, x1, y1) || x1 < x0 || y1 < y0) {
                    differences.add(new Difference("PDF_GEOMETRY_INVALID", element.getId()));
                    continue;
                }
                typed.add(new TypedGeometry(new ResolvedGeometry(pdf.getPageNumber(),
                    new DocumentStructure.BoundingBox(x0, y0, x1, y1),
                    DocumentStructure.GeometryStatus.AVAILABLE),
                    new ResolvedPage(pdf.getPageNumber(), pdf.getCoordinateSystem(),
                        pdf.getUnit())));
            }
            if (typed.size() == 1) {
                TypedGeometry only = typed.getFirst();
                pages.putIfAbsent(only.page().pageNumber(), only.page());
                return only.geometry();
            }
            if (typed.size() > 1) {
                differences.add(new Difference("PDF_GEOMETRY_AMBIGUOUS", element.getId()));
                return new ResolvedGeometry(null, null,
                    DocumentStructure.GeometryStatus.UNAVAILABLE);
            }
            Integer legacyPage = element.hasLocation() && element.getLocation().getPage() > 0
                ? element.getLocation().getPage() : null;
            if (element.hasLocation()) {
                differences.add(new Difference("UNTYPED_ELEMENT_LOCATION", element.getId()));
            } else {
                differences.add(new Difference("GEOMETRY_UNAVAILABLE", element.getId()));
            }
            return new ResolvedGeometry(legacyPage, null,
                DocumentStructure.GeometryStatus.UNAVAILABLE);
        }

        List<ResolvedPage> pages() {
            return List.copyOf(pages.values());
        }
    }
}
