package org.synanton.extraction.engine.regex;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RegexLexicalProfileTest {

    @Test
    void loadsFrozenJsonProfile(@TempDir Path tempDir) throws Exception {
        Path path = tempDir.resolve("profile.json");
        Files.writeString(path, """
                {
                  "schema_version": "v6a-next-extraction-profile-v1",
                  "profile_id": "v6a-next-deterministic-v1",
                  "revision": 1,
                  "mask_structural_heading_lines": true,
                  "mask_table_chunks": true,
                  "sentence_subject_phrases": true,
                  "cue_coordinated_phrases": true,
                  "propagate_emphasis_terms": true
                }
                """);
        RegexLexicalProfile profile = RegexLexicalProfile.load(path);
        assertThat(profile.profileId()).isEqualTo("v6a-next-deterministic-v1");
        assertThat(profile.revision()).isEqualTo(1);
        assertThat(profile.maskStructuralHeadingLines()).isTrue();
        assertThat(profile.maskTableChunks()).isTrue();
        assertThat(profile.sentenceSubjectPhrases()).isTrue();
        assertThat(profile.cueCoordinatedPhrases()).isTrue();
        assertThat(profile.propagateEmphasisTerms()).isTrue();
    }

    @Test
    void rejectsMissingOrInvalidFields(@TempDir Path tempDir) throws Exception {
        Path path = tempDir.resolve("profile.json");
        Files.writeString(path, """
                {
                  "schema_version": "v6a-next-extraction-profile-v1",
                  "profile_id": "v6a-next-deterministic-v1",
                  "revision": 1
                }
                """);
        assertThatThrownBy(() -> RegexLexicalProfile.load(path))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("mask_structural_heading_lines");
    }
}
