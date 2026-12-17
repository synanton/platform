package org.synanton.syntology.domain.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.erdtman.jcs.JsonCanonicalizer;
import org.junit.jupiter.api.Test;
import org.synanton.syntology.domain.model.project.ProjectManifest;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

class ProjectManifestDigestTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String VALID_DIGEST =
            "sha256:3d421eeb849147c8fde95041415bbef4f14a739f8cac63b96641c911610fed1d";

    private final ProjectManifestDigest digest = new ProjectManifestDigest();

    @Test
    void calculate_repeatedCalculation_returnsIndependentGoldenDigest() throws Exception {
        JsonNode manifest = fixture();

        String first = digest.calculate(manifest);
        String second = digest.calculate(manifest);

        assertThat(first).isEqualTo(second).isEqualTo(VALID_DIGEST);
    }

    @Test
    void calculate_reorderedObjectKeys_preservesDigest() throws Exception {
        JsonNode original = fixture();
        JsonNode reordered = reverseObjectKeys(original);

        assertThat(digest.calculate(reordered)).isEqualTo(digest.calculate(original)).isEqualTo(VALID_DIGEST);
    }

    @Test
    void calculate_changedManifestDigestOnly_excludesDigestField() throws Exception {
        ObjectNode original = (ObjectNode) fixture();
        ObjectNode changed = original.deepCopy();
        changed.put("manifest_digest", "sha256:ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffff");

        assertThat(digest.calculate(changed)).isEqualTo(digest.calculate(original));
    }

    @Test
    void calculate_changedNestedDigest_changesManifestDigest() throws Exception {
        ObjectNode original = (ObjectNode) fixture();
        ObjectNode changed = original.deepCopy();
        ((ObjectNode) changed.withArray("artifacts").get(0))
                .put("content_digest", "sha256:4444444444444444444444444444444444444444444444444444444444444444");

        assertThat(digest.calculate(changed)).isNotEqualTo(digest.calculate(original));
    }

    @Test
    void calculate_reorderedSemanticallyDeclaredArray_changesDigest() throws Exception {
        ObjectNode original = (ObjectNode) fixture();
        ObjectNode changed = original.deepCopy();
        ArrayNode artifacts = changed.withArray("artifacts");
        JsonNode first = artifacts.get(0);
        artifacts.remove(0);
        artifacts.add(first);

        assertThat(digest.calculate(changed)).isNotEqualTo(digest.calculate(original));
    }

    @Test
    void calculate_changedProjectOrArtifactIdentityAndRevision_changesDigest() {
        List<Consumer<ObjectNode>> mutations = List.of(
                manifest -> manifest.put("project_id", "project:other"),
                manifest -> manifest.put("project_revision", 13),
                manifest -> ((ObjectNode) manifest.withArray("artifacts").get(0))
                        .put("artifact_id", "vocabulary:other"),
                manifest -> ((ObjectNode) manifest.withArray("artifacts").get(0))
                        .put("artifact_revision", 5)
        );
        for (int index = 0; index < mutations.size(); index++) {
            ObjectNode changed = ((ObjectNode) fixture()).deepCopy();
            mutations.get(index).accept(changed);

            assertThat(digest.calculate(changed)).as("identity mutation %s", index).isNotEqualTo(VALID_DIGEST);
        }
    }

    @Test
    void canonicalize_typedV1Model_usesExplicitSnakeCaseSchema() {
        ProjectManifest manifest = new ProjectManifest(
                1,
                "project:minimal",
                1,
                "profile-v1",
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                new ProjectManifest.Provenance("server-derived", null, null),
                null
        );

        assertThat(digest.canonicalize(manifest)).isEqualTo(
                "{\"artifacts\":[],\"dependencies\":[],\"manifest_version\":1,\"ontology_modules\":[],"
                        + "\"project_id\":\"project:minimal\",\"project_profile\":\"profile-v1\","
                        + "\"project_revision\":1,\"provenance\":{\"created_by\":\"server-derived\"},"
                        + "\"stages\":[],\"validation_refs\":[]}");
    }

    @Test
    void jsonCanonicalizer_rfc8785PrimitiveVector_matchesCanonicalUtf8() throws Exception {
        String input = """
                {"numbers":[333333333.33333329,1E30,4.50,2e-3,0.000000000000000000000000001],\
                "string":"\\u20ac$\\u000F\\u000aA'\\u0042\\u0022\\u005c\\\\\\\"\\/",\
                "literals":[null,true,false]}
                """;

        byte[] canonical = new JsonCanonicalizer(input).getEncodedUTF8();

        assertThat(HexFormat.of().formatHex(canonical)).isEqualTo(
                "7b226c69746572616c73223a5b6e756c6c2c747275652c66616c73655d2c226e756d62657273223a"
                        + "5b3333333333333333332e333333333333332c31652b33302c342e352c302e3030322c31652d32375d"
                        + "2c22737472696e67223a22e282ac245c75303030665c6e4127425c225c5c5c5c5c222f227d");
    }

    @Test
    void jsonCanonicalizer_rfc8785NumberEdgeCases_matchesExpectedRepresentations() throws Exception {
        String input = "[0,-0,5e-324,-5e-324,1.7976931348623157e308,9007199254740992,"
                + "295147905179352830000,9.999999999999997e22,1e23,1.0000000000000001e23,"
                + "999999999999999700000,999999999999999900000,1e21,9.999999999999997e-7,0.000001,"
                + "333333333.3333332,333333333.33333325,333333333.3333333,333333333.3333334,"
                + "333333333.33333343,-0.0000033333333333333333,1424953923781206.25]";

        assertThat(new JsonCanonicalizer(input).getEncodedString()).isEqualTo(
                "[0,0,5e-324,-5e-324,1.7976931348623157e+308,9007199254740992,295147905179352830000,"
                        + "9.999999999999997e+22,1e+23,1.0000000000000001e+23,999999999999999700000,"
                        + "999999999999999900000,1e+21,9.999999999999997e-7,0.000001,333333333.3333332,"
                        + "333333333.33333325,333333333.3333333,333333333.3333334,333333333.33333343,"
                        + "-0.0000033333333333333333,1424953923781206.2]");
    }

    @Test
    void jsonCanonicalizer_rfc8785UnicodeKeys_usesUtf16CodeUnitOrder() throws Exception {
        String input = "{\"\\u20ac\":\"Euro Sign\",\"\\r\":\"Carriage Return\","
                + "\"\\ufb33\":\"Hebrew Letter Dalet With Dagesh\",\"1\":\"One\","
                + "\"\\ud83d\\ude00\":\"Emoji: Grinning Face\",\"\\u0080\":\"Control\","
                + "\"\\u00f6\":\"Latin Small Letter O With Diaeresis\"}";

        assertThat(new JsonCanonicalizer(input).getEncodedString()).isEqualTo(
                "{\"\\r\":\"Carriage Return\",\"1\":\"One\",\"\u0080\":\"Control\","
                        + "\"ö\":\"Latin Small Letter O With Diaeresis\",\"€\":\"Euro Sign\","
                        + "\"😀\":\"Emoji: Grinning Face\",\"דּ\":\"Hebrew Letter Dalet With Dagesh\"}");
    }

    private JsonNode fixture() {
        try (InputStream input = getClass().getResourceAsStream("/project-manifests/v1/valid-project.json")) {
            if (input == null) {
                throw new IllegalStateException("Missing valid-project.json fixture");
            }
            return MAPPER.readTree(input.readAllBytes());
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private JsonNode reverseObjectKeys(JsonNode node) {
        if (node.isObject()) {
            List<String> names = new ArrayList<>();
            node.fieldNames().forEachRemaining(names::add);
            names.sort(Comparator.reverseOrder());
            ObjectNode reversed = MAPPER.createObjectNode();
            for (String name : names) {
                reversed.set(name, reverseObjectKeys(node.get(name)));
            }
            return reversed;
        }
        if (node.isArray()) {
            ArrayNode reversed = MAPPER.createArrayNode();
            node.forEach(child -> reversed.add(reverseObjectKeys(child)));
            return reversed;
        }
        return node;
    }
}
