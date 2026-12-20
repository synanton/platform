package org.synanton.extraction.engine.regex;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.InputStream;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.synanton.extraction.engine.ExtractionContext;
import org.synanton.extraction.engine.ExtractionResult;
import org.synanton.extraction.engine.PreEntity;
import org.synanton.extraction.engine.TextMask;
import org.synanton.extraction.engine.TextSegment;

class RegexExtractorAdapterTest {

    private static final ExtractionContext CONTEXT = new ExtractionContext("tenant", "doc", Set.of());

    @Test
    void masksMetadataCommentsHeadingsAndBoundaryCrossingNoise() {
        String text = "# Document title\n"
                + "**Author:** Alice **Edition:** 1\n"
                + "<!-- SPDX-License-Identifier: CC0-1.0 -->\n"
                + "## Chapter 1: Intro\n"
                + "A **distributed system** is a collection. It is useful.\n"
                + "**Raft** is a consensus algorithm.\n"
                + "**Remote Procedure Call (RPC)** is a mechanism.";
        ExtractionResult result = new RegexExtractorAdapter()
                .extract(new TextSegment("c1", text, 0), CONTEXT);

        assertThat(result.preEntities())
                .extracting(PreEntity::surfaceForm)
                .doesNotContain("Author", "Edition", "SPDX-License-Identifier",
                        "Document title", "Chapter", "Intro", "It", "A");
        assertThat(result.preEntities()).allSatisfy(entity ->
                assertThat(entity.surfaceForm()).doesNotContain("\n"));
        assertThat(result.preEntities()).anySatisfy(entity -> {
            assertThat(entity.surfaceForm()).isEqualTo("distributed system");
            assertThat(entity.proposedType()).isEqualTo("Concept");
            assertThat(entity.charStart()).isEqualTo(text.indexOf("distributed system"));
            assertThat(entity.charEnd()).isEqualTo(text.indexOf("distributed system") + "distributed system".length());
        });
        assertThat(result.preEntities()).anySatisfy(entity -> {
            assertThat(entity.surfaceForm()).isEqualTo("Raft");
            assertThat(entity.proposedType()).isEqualTo("Algorithm");
        });
        assertThat(result.preEntities()).anySatisfy(entity -> {
            assertThat(entity.surfaceForm()).isEqualTo("RPC");
            assertThat(entity.proposedType()).isEqualTo("Concept");
        });
    }

    @Test
    void confirmedV6A4DefectFixturesRemainClosed() throws Exception {
        JsonNode cases;
        try (InputStream input = getClass().getClassLoader()
                .getResourceAsStream("fixtures/regex/v6a4-confirmed-defects.json")) {
            assertThat(input).isNotNull();
            cases = new ObjectMapper().readTree(input);
        }
        RegexExtractorAdapter adapter = new RegexExtractorAdapter();
        for (JsonNode fixture : cases) {
            String text = fixture.path("text").asText();
            ExtractionResult result = adapter.extract(new TextSegment("fixture", text, 0), CONTEXT);
            for (JsonNode forbidden : fixture.path("forbidden")) {
                assertThat(result.preEntities())
                        .as(fixture.path("name").asText() + " forbids " + forbidden.asText())
                        .extracting(PreEntity::surfaceForm)
                        .doesNotContain(forbidden.asText());
            }
            for (JsonNode expected : fixture.path("expected")) {
                String surface = expected.path("surface").asText();
                String type = expected.path("type").asText();
                assertThat(result.preEntities())
                        .as(fixture.path("name").asText() + " expects " + surface + "/" + type)
                        .anySatisfy(entity -> {
                            assertThat(entity.surfaceForm()).isEqualTo(surface);
                            assertThat(entity.proposedType()).isEqualTo(type);
                        });
            }
            assertThat(result.preEntities()).allSatisfy(entity -> {
                assertThat(text.substring(entity.charStart(), entity.charEnd()))
                        .isEqualTo(entity.surfaceForm());
            });
        }
    }

    @Test
    void doesNotExpandEmphasizedPhrasesIntoSubphrases() {
        String text = "A **Remote Procedure Call (RPC)** is a mechanism. **Fault tolerance** is useful.";
        ExtractionResult result = new RegexExtractorAdapter()
                .extract(new TextSegment("c1", text, 0), CONTEXT);

        assertThat(result.preEntities())
                .extracting(PreEntity::surfaceForm)
                .doesNotContain("Remote Procedure", "Procedure Call", "Fault", "Fault tolerance is");
        assertThat(result.preEntities()).anySatisfy(entity -> {
            assertThat(entity.surfaceForm()).isEqualTo("RPC");
            assertThat(entity.proposedType()).isEqualTo("Concept");
        });
        assertThat(result.preEntities()).anySatisfy(entity -> {
            assertThat(entity.surfaceForm()).isEqualTo("Fault tolerance");
            assertThat(entity.proposedType()).isEqualTo("Concept");
        });
    }

    @Test
    void doesNotEmitBareSectionNumbersAsIdentifiers() {
        String text = "1.1 Distributed Systems\n1.2 Definition: Node";
        ExtractionResult result = new RegexExtractorAdapter()
                .extract(new TextSegment("c1", text, 0), CONTEXT);

        assertThat(result.preEntities())
                .filteredOn(entity -> "Identifier".equals(entity.proposedType()))
                .isEmpty();
    }

    @Test
    void configuredProfileMasksStructureAndUsesExplicitDeterministicSignals() {
        String text = "1.1 Heading\n"
                + "Message passing is useful. It uses leader election and log replication to coordinate. "
                + "**Fault tolerance** is useful. fault tolerance succeeds.\n"
                + "Node | Info";
        List<TextMask> masks = List.of(
                new TextMask(0, 12, TextMask.HEADING),
                new TextMask(text.indexOf("Node | Info"), text.length(), TextMask.TABLE));
        RegexLexicalProfile profile = new RegexLexicalProfile(
                "test-profile", 1, true, true, true, true, true);
        ExtractionResult result = new RegexExtractorAdapter(profile)
                .extract(new TextSegment("c1", text, 0, masks), CONTEXT);

        assertThat(result.preEntities())
                .extracting(PreEntity::surfaceForm)
                .doesNotContain("Heading", "1.1", "Node", "Info");
        assertThat(result.preEntities()).anySatisfy(entity -> {
            assertThat(entity.surfaceForm()).isEqualTo("Message passing");
            assertThat(entity.proposedType()).isEqualTo("Concept");
        });
        assertThat(result.preEntities()).anySatisfy(entity ->
                assertThat(entity.surfaceForm()).isEqualTo("leader election"));
        assertThat(result.preEntities()).anySatisfy(entity ->
                assertThat(entity.surfaceForm()).isEqualTo("log replication"));
        assertThat(result.preEntities()).anySatisfy(entity ->
                assertThat(entity.surfaceForm()).isEqualTo("fault tolerance"));
        assertThat(result.preEntities()).allSatisfy(entity ->
                assertThat(text.substring(entity.charStart(), entity.charEnd()))
                        .isEqualTo(entity.surfaceForm()));
    }

    @Test
    void extractsAMentionAndACueRelationWithValidOffsets() {
        String text = "Project Halcyon-7 requires a Protocol. The relief valve is part of the secondary manifold.";
        ExtractionResult result = new RegexExtractorAdapter().extract(new TextSegment("c1", text, 0), CONTEXT);

        assertThat(result.preEntities())
                .anyMatch(entity -> entity.surfaceForm().contains("Halcyon-7"));
        assertThat(result.preEntities()).allSatisfy(entity ->
                assertThat(text.substring(entity.charStart(), entity.charEnd()))
                        .isEqualTo(entity.surfaceForm()));
        assertThat(result.relations())
                .anyMatch(relation -> relation.predicate().equals("requires")
                        && relation.subjectMentionId() != null
                        && relation.objectMentionId() != null);
        assertThat(result.relations()).allSatisfy(relation ->
                assertThat(relation.evidenceCharEnd()).isGreaterThan(relation.evidenceCharStart()));
    }
}
