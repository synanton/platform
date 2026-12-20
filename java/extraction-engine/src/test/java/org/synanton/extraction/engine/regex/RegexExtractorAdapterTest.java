package org.synanton.extraction.engine.regex;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.api.Test;
import org.synanton.extraction.engine.ExtractionContext;
import org.synanton.extraction.engine.ExtractionResult;
import org.synanton.extraction.engine.PreEntity;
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
