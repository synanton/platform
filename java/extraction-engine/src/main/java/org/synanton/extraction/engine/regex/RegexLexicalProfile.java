package org.synanton.extraction.engine.regex;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.synanton.extraction.engine.json.Json;

/**
 * Explicit, versioned deterministic lexical profile for the next V6-A control.
 * Legacy behaviour stays the default when no profile is supplied.
 */
public record RegexLexicalProfile(
        String profileId,
        int revision,
        boolean maskStructuralHeadingLines,
        boolean maskTableChunks,
        boolean sentenceSubjectPhrases,
        boolean cueCoordinatedPhrases,
        boolean propagateEmphasisTerms
) {
    public static final String SCHEMA_VERSION = "v6a-next-extraction-profile-v1";
    public static final RegexLexicalProfile LEGACY = new RegexLexicalProfile(
            "legacy", 0, false, false, false, false, false);

    public static RegexLexicalProfile load(Path path) {
        String contents;
        try {
            contents = Files.readString(path);
        } catch (IOException e) {
            throw new IllegalArgumentException("cannot read lexical profile: " + path, e);
        }
        Map<String, Object> root = Json.parseObject(contents);
        String schema = Json.string(root, "schema_version", "");
        if (!SCHEMA_VERSION.equals(schema)) {
            throw new IllegalArgumentException("unsupported lexical profile schema: " + schema);
        }
        String profileId = Json.string(root, "profile_id", "");
        if (profileId.isBlank()) {
            throw new IllegalArgumentException("lexical profile_id must not be blank");
        }
        int revision = Json.integer(root, "revision", 0);
        if (revision < 1) {
            throw new IllegalArgumentException("lexical profile revision must be positive");
        }
        return new RegexLexicalProfile(
                profileId,
                revision,
                requiredBoolean(root, "mask_structural_heading_lines"),
                requiredBoolean(root, "mask_table_chunks"),
                requiredBoolean(root, "sentence_subject_phrases"),
                requiredBoolean(root, "cue_coordinated_phrases"),
                requiredBoolean(root, "propagate_emphasis_terms"));
    }

    private static boolean requiredBoolean(Map<String, Object> root, String key) {
        Object value = root.get(key);
        if (!(value instanceof Boolean flag)) {
            throw new IllegalArgumentException("lexical profile field must be boolean: " + key);
        }
        return flag;
    }
}
