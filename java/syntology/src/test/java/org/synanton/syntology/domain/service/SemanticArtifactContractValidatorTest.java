package org.synanton.syntology.domain.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.synanton.syntology.domain.model.project.ProjectManifest;
import org.synanton.syntology.domain.model.project.ProjectManifestValidationResult;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SemanticArtifactContractValidatorTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final SemanticArtifactContractValidator validator = new SemanticArtifactContractValidator();

    @Test
    void validFixturesSatisfyVersionedContractsAndExposeSemanticDistinctions() throws Exception {
        validateOk("taxonomy-hierarchy.json", ProjectManifest.ArtifactKind.TAXONOMY,
                SemanticArtifactContractValidator.TAXONOMY_PROFILE);
        validateOk("thesaurus-associations-collections.json", ProjectManifest.ArtifactKind.THESAURUS,
                SemanticArtifactContractValidator.THESAURUS_PROFILE);
        validateOk("typed-mappings.json", ProjectManifest.ArtifactKind.THESAURUS,
                SemanticArtifactContractValidator.MAPPING_SET_PROFILE);
        validateOk("schema-assertions.json", ProjectManifest.ArtifactKind.ONTOLOGY_MODULE,
                SemanticArtifactContractValidator.SCHEMA_ASSERTIONS_PROFILE);
        validateOk("instance-evidence-assertions.json", ProjectManifest.ArtifactKind.GRAPH_CONTEXT,
                SemanticArtifactContractValidator.INSTANCE_EVIDENCE_PROFILE);

        JsonNode taxonomy = json("taxonomy-hierarchy.json");
        assertThat(taxonomy.path("relation_direction").asText())
                .isEqualTo("subject_is_narrower_than_object");
        assertThat(taxonomy.path("hierarchy").findValuesAsText("relation_type"))
                .containsExactly("generic_broader", "partitive_broader", "instantial_broader");

        JsonNode thesaurus = json("thesaurus-associations-collections.json");
        assertThat(thesaurus.path("associative_relations").findValuesAsText("relation_type"))
                .containsOnly("related");
        assertThat(thesaurus.path("collections").get(0).path("members")).hasSize(2);
        assertThat(thesaurus.path("associative_relations").get(0).path("relation_type").asText())
                .isNotEqualTo("generic_broader");

        JsonNode mappings = json("typed-mappings.json");
        assertThat(mappings.path("mappings").findValuesAsText("predicate"))
                .containsExactly("exact_match", "close_match", "broad_match", "narrow_match",
                        "related_match");
        assertThat(mappings.path("mappings").get(0).path("provenance").path("evidence_ref").asText())
                .isNotBlank();

        JsonNode schema = json("schema-assertions.json");
        assertThat(schema.path("assertions").findValuesAsText("predicate"))
                .containsExactly("subclass_of", "domain", "range", "datatype");
        JsonNode instance = json("instance-evidence-assertions.json");
        assertThat(instance.path("assertions").findValuesAsText("predicate"))
                .containsExactly("instance_of", "asserted_relation", "attribute_value");
        assertThat(instance.path("assertions").get(0).path("evidence").path("source_ref").asText())
                .isNotBlank();
        assertThat(schema.path("assertions").get(0).has("evidence")).isFalse();
    }

    @Test
    void negativeFixturesFailWithStableActionableDiagnostics() throws Exception {
        assertCode("taxonomy-hierarchy-invalid-subclass.json", ProjectManifest.ArtifactKind.TAXONOMY,
                SemanticArtifactContractValidator.TAXONOMY_PROFILE,
                "semantic_unsupported_relation_type");
        assertCode("thesaurus-associations-collections-invalid-hierarchy.json",
                ProjectManifest.ArtifactKind.THESAURUS,
                SemanticArtifactContractValidator.THESAURUS_PROFILE,
                "semantic_unsupported_relation_type");
        assertCode("typed-mappings-invalid-missing-evidence.json",
                ProjectManifest.ArtifactKind.THESAURUS,
                SemanticArtifactContractValidator.MAPPING_SET_PROFILE,
                "semantic_evidence_required");
        assertCode("schema-assertions-invalid-instance-predicate.json",
                ProjectManifest.ArtifactKind.ONTOLOGY_MODULE,
                SemanticArtifactContractValidator.SCHEMA_ASSERTIONS_PROFILE,
                "semantic_assertion_scope_violation");
        assertCode("instance-evidence-assertions-invalid-missing-evidence.json",
                ProjectManifest.ArtifactKind.GRAPH_CONTEXT,
                SemanticArtifactContractValidator.INSTANCE_EVIDENCE_PROFILE,
                "semantic_evidence_required");
    }

    @Test
    void profileKindMismatchMalformedJsonAndUnknownProfilesAreHandledExplicitly() throws Exception {
        byte[] taxonomy = bytes("taxonomy-hierarchy.json");
        List<ProjectManifestValidationResult.Diagnostic> mismatch = validator.validate(
                ProjectManifest.ArtifactKind.CONCEPT_SCHEME,
                SemanticArtifactContractValidator.TAXONOMY_PROFILE,
                taxonomy, "/artifacts/0", "taxonomy:test");
        assertThat(mismatch).extracting(ProjectManifestValidationResult.Diagnostic::code)
                .containsExactly("semantic_artifact_kind_mismatch");

        List<ProjectManifestValidationResult.Diagnostic> malformed = validator.validate(
                ProjectManifest.ArtifactKind.TAXONOMY,
                SemanticArtifactContractValidator.TAXONOMY_PROFILE,
                "{not-json".getBytes(StandardCharsets.UTF_8), "/artifacts/0", "taxonomy:test");
        assertThat(malformed).extracting(ProjectManifestValidationResult.Diagnostic::code)
                .containsExactly("semantic_payload_malformed");

        assertThat(validator.validate(ProjectManifest.ArtifactKind.CONTROLLED_VOCABULARY,
                "vocabulary-profile-v1", "{\"terms\":[]}".getBytes(StandardCharsets.UTF_8),
                "/artifacts/0", "vocab:test")).isEmpty();
        assertThat(validator.contractVersion("vocabulary-profile-v1")).isEmpty();
        assertThat(validator.contractVersion(SemanticArtifactContractValidator.TAXONOMY_PROFILE))
                .contains("semantic-artifact-contracts-v1");
    }

    @Test
    void diagnosticsAreDeterministicallyOrderedAndRepeated() throws Exception {
        byte[] malformed = "{\"contract_version\":\"syntology.taxonomy-contract-v1\","
                .concat("\"taxonomy_id\":\"taxonomy:x\",\"relation_direction\":\"wrong\","
                        + "\"concepts\":[],\"hierarchy\":[]}")
                .getBytes(StandardCharsets.UTF_8);
        List<ProjectManifestValidationResult.Diagnostic> first = validator.validate(
                ProjectManifest.ArtifactKind.TAXONOMY,
                SemanticArtifactContractValidator.TAXONOMY_PROFILE,
                malformed, "/artifacts/0", "taxonomy:x");
        List<ProjectManifestValidationResult.Diagnostic> second = validator.validate(
                ProjectManifest.ArtifactKind.TAXONOMY,
                SemanticArtifactContractValidator.TAXONOMY_PROFILE,
                malformed, "/artifacts/0", "taxonomy:x");
        assertThat(first).isNotEmpty().isEqualTo(second);
        assertThat(first).extracting(ProjectManifestValidationResult.Diagnostic::path)
                .isSorted();
    }

    private void validateOk(String fixture, ProjectManifest.ArtifactKind kind, String profile)
            throws Exception {
        assertThat(validator.validate(kind, profile, bytes(fixture), "/artifacts/0",
                "artifact:test")).isEmpty();
    }

    private void assertCode(String fixture, ProjectManifest.ArtifactKind kind, String profile,
                            String code) throws Exception {
        List<ProjectManifestValidationResult.Diagnostic> diagnostics = validator.validate(
                kind, profile, bytes(fixture), "/artifacts/0", "artifact:test");
        assertThat(diagnostics).extracting(ProjectManifestValidationResult.Diagnostic::code)
                .contains(code);
        assertThat(diagnostics).allSatisfy(diagnostic -> {
            assertThat(diagnostic.path()).startsWith("/artifacts/0");
            assertThat(diagnostic.message()).isNotBlank();
            assertThat(diagnostic.remediation()).isNotBlank();
        });
    }

    private JsonNode json(String fixture) throws IOException {
        return MAPPER.readTree(bytes(fixture));
    }

    private byte[] bytes(String fixture) throws IOException {
        try (InputStream input = getClass().getResourceAsStream(
                "/semantic-artifacts/v1/" + fixture)) {
            if (input == null) {
                throw new IllegalStateException("Missing fixture: " + fixture);
            }
            return input.readAllBytes();
        }
    }
}
