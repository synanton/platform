package org.synanton.syntology.domain.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.synanton.syntology.domain.model.OntologyVersion;
import org.synanton.syntology.domain.model.project.ProjectManifestValidationResult;
import org.synanton.syntology.domain.port.out.MetadataRepository;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

class ProjectManifestValidatorTest {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String TENANT = "tenant-a";
    private static final String ACTOR = "actor:ontology-editor";
    private static final String VALID_DIGEST =
            "sha256:3d421eeb849147c8fde95041415bbef4f14a739f8cac63b96641c911610fed1d";
    private static final String ONTOLOGY_DIGEST =
            "sha256:6f468f13f551e3f9590bad11e89e594d4c70baa259a2a0c3a9eee53a8ee0124f";
    private static final String RELEASE_ID = "release:insurance-core:3.2.0";
    private static final String RELEASE_DIGEST = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";

    private final MetadataRepository metadataRepository = mock(MetadataRepository.class);
    private final ProjectManifestValidator validator = new ProjectManifestValidator(
            metadataRepository, new ProjectManifestDigest());

    @Test
    void validate_representativeProjectFixture_validWithPinnedDigest() {
        ProjectManifestValidationResult result = validator.validate(TENANT, ACTOR, fixture("valid-project.json"));

        assertThat(result).isEqualTo(new ProjectManifestValidationResult(true, VALID_DIGEST, List.of()));
        verifyNoInteractions(metadataRepository);
    }

    @Test
    void generateDigest_creatorDiffersFromVerifiedActor_provenanceMismatchDiagnostic() {
        ObjectNode manifest = validProject();
        ((ObjectNode) manifest.get("provenance")).put("created_by", "actor:someone-else");

        ProjectManifestValidationResult result = generate(manifest);

        assertOnlyDiagnostic(result, "provenance_creator_mismatch", "/provenance/created_by", "actor:someone-else",
                "provenance.created_by does not match the verified actor identity.",
                "Set created_by to the authenticated actor; do not assert authorship for another identity.");
    }

    @Test
    void validate_deprecatedExactOntologyRelease_validWithoutActiveLookup() {
        when(metadataRepository.findByReleaseId(TENANT, RELEASE_ID))
                .thenReturn(Optional.of(release(RELEASE_ID, "insurance-core", RELEASE_DIGEST, "DEPRECATED")));

        ProjectManifestValidationResult result = validator.validate(TENANT, ACTOR, fixture("valid-ontology-project.json"));

        assertThat(result).isEqualTo(new ProjectManifestValidationResult(true, ONTOLOGY_DIGEST, List.of()));
        verify(metadataRepository).findByReleaseId(TENANT, RELEASE_ID);
        verifyNoMoreInteractions(metadataRepository);
    }

    @Test
    void validate_changedContentWithOriginalDigest_digestMismatch() {
        ObjectNode manifest = validProject();
        manifest.put("project_id", "project:changed");
        String computed = validator.generateDigest(TENANT, ACTOR, write(manifest)).computedDigest();

        ProjectManifestValidationResult result = validator.validate(TENANT, ACTOR, write(manifest));

        assertOnlyDiagnostic(result, "manifest_digest_mismatch", "/manifest_digest", null,
                "Declared manifest digest does not match the computed digest " + computed + ".",
                "If this exact manifest content is intended, replace manifest_digest with the computed value.");
    }

    @Test
    void generateDigest_missingDependencyEndpoint_missingReferenceDiagnostic() {
        ObjectNode manifest = validProject();
        ((ObjectNode) manifest.withArray("dependencies").get(0)).put("to", "taxonomy:missing@1");

        ProjectManifestValidationResult result = generate(manifest);

        assertOnlyDiagnostic(result, "missing_dependency_reference", "/dependencies/0/to", "taxonomy:missing@1",
                "Dependency endpoint does not match a declared exact artifact revision: taxonomy:missing@1.",
                "Declare the referenced artifact identity and exact revision in artifacts[].");
    }

    @Test
    void generateDigest_duplicateArtifactIdentity_duplicateReferenceDiagnostic() {
        ObjectNode manifest = validProject();
        manifest.withArray("artifacts").add(manifest.withArray("artifacts").get(0).deepCopy());

        ProjectManifestValidationResult result = generate(manifest);

        assertOnlyDiagnostic(result, "duplicate_artifact_reference", "/artifacts/2/artifact_id",
                "vocabulary:policy-terms",
                "Artifact identity is declared more than once: vocabulary:policy-terms.",
                "Declare exactly one immutable revision for each artifact identity.");
    }

    @Test
    void generateDigest_duplicateDependencyEdge_duplicateReferenceDiagnostic() {
        ObjectNode manifest = validProject();
        manifest.withArray("dependencies").add(manifest.withArray("dependencies").get(0).deepCopy());

        ProjectManifestValidationResult result = generate(manifest);

        assertOnlyDiagnostic(result, "duplicate_dependency_reference", "/dependencies/1",
                "vocabulary:policy-terms@4",
                "Dependency is declared more than once: vocabulary:policy-terms@4 -> "
                        + "taxonomy:policy-taxonomy@2 (semantic-input).",
                "Remove the duplicate dependency edge.");
    }

    @Test
    void generateDigest_twoNodeCycle_cycleDiagnosticContainsPath() {
        ObjectNode manifest = validProject();
        manifest.withArray("dependencies").add(dependency(
                "taxonomy:policy-taxonomy@2", "vocabulary:policy-terms@4", "semantic-input"));

        ProjectManifestValidationResult result = generate(manifest);

        assertOnlyDiagnostic(result, "dependency_cycle", "/dependencies/0/to", null,
                "Dependency cycle detected: taxonomy:policy-taxonomy@2 -> vocabulary:policy-terms@4 -> "
                        + "taxonomy:policy-taxonomy@2.",
                "Remove or redirect an edge in the reported cycle.");
    }

    @Test
    void generateDigest_threeNodeTransitiveCycle_cycleDiagnosticContainsFullPath() {
        ObjectNode manifest = validProject();
        manifest.withArray("artifacts").add(artifact("artifact:c"));
        manifest.withArray("dependencies").add(dependency(
                "taxonomy:policy-taxonomy@2", "artifact:c@1", "mapping-input"));
        manifest.withArray("dependencies").add(dependency(
                "artifact:c@1", "vocabulary:policy-terms@4", "validation-input"));

        ProjectManifestValidationResult result = generate(manifest);

        assertOnlyDiagnostic(result, "dependency_cycle", "/dependencies/1/to", null,
                "Dependency cycle detected: artifact:c@1 -> vocabulary:policy-terms@4 -> "
                        + "taxonomy:policy-taxonomy@2 -> artifact:c@1.",
                "Remove or redirect an edge in the reported cycle.");
    }

    @Test
    void generateDigest_selfDependency_cycleDiagnostic() {
        ObjectNode manifest = validProject();
        ((ObjectNode) manifest.withArray("dependencies").get(0))
                .put("to", "vocabulary:policy-terms@4");

        ProjectManifestValidationResult result = generate(manifest);

        assertOnlyDiagnostic(result, "dependency_cycle", "/dependencies/0/to", null,
                "Dependency cycle detected: vocabulary:policy-terms@4 -> vocabulary:policy-terms@4.",
                "Remove or redirect an edge in the reported cycle.");
    }

    @Test
    void generateDigest_diamondDependencyGraph_valid() {
        ObjectNode manifest = validProject();
        ArrayNode artifacts = MAPPER.createArrayNode();
        for (String id : List.of("artifact:a", "artifact:b", "artifact:c", "artifact:d")) {
            artifacts.add(artifact(id));
        }
        manifest.set("artifacts", artifacts);
        ArrayNode dependencies = MAPPER.createArrayNode();
        dependencies.add(dependency("artifact:a@1", "artifact:b@1", "semantic-input"));
        dependencies.add(dependency("artifact:a@1", "artifact:c@1", "constraint-input"));
        dependencies.add(dependency("artifact:b@1", "artifact:d@1", "projection-input"));
        dependencies.add(dependency("artifact:c@1", "artifact:d@1", "validation-input"));
        manifest.set("dependencies", dependencies);

        ProjectManifestValidationResult result = generate(manifest);

        assertThat(result.valid()).isTrue();
        assertThat(result.diagnostics()).isEmpty();
    }

    @Test
    void generateDigest_longAcyclicChain_validWithoutRecursionOverflow() {
        ObjectNode manifest = validProject();
        ArrayNode artifacts = MAPPER.createArrayNode();
        ArrayNode dependencies = MAPPER.createArrayNode();
        for (int index = 0; index < 10_000; index++) {
            artifacts.add(artifact("artifact:%05d".formatted(index)));
            if (index > 0) {
                dependencies.add(dependency(
                        "artifact:%05d@1".formatted(index - 1),
                        "artifact:%05d@1".formatted(index),
                        "semantic-input"));
            }
        }
        manifest.set("artifacts", artifacts);
        manifest.set("dependencies", dependencies);

        ProjectManifestValidationResult result = generate(manifest);

        assertThat(result.valid()).isTrue();
        assertThat(result.diagnostics()).isEmpty();
    }

    @Test
    void validate_unsupportedManifestVersion_stableDiagnostic() {
        ObjectNode manifest = validProject();
        manifest.put("manifest_version", 2);

        ProjectManifestValidationResult result = validator.validate(TENANT, ACTOR, write(manifest));

        assertOnlyDiagnostic(result, "unsupported_manifest_version", "/manifest_version", null,
                "Unsupported manifest_version 2; supported version is 1.",
                "Set manifest_version to 1 or use a validator that supports the declared version.");
    }

    @Test
    void validate_duplicateJsonKeys_rejectedBeforeCanonicalization() {
        ProjectManifestValidationResult result = validator.validate(
                TENANT, ACTOR, "{\"manifest_version\":1,\"manifest_version\":1}");

        assertThat(result.computedDigest()).isNull();
        assertThat(result.diagnostics()).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.code()).isEqualTo("malformed_json");
            assertThat(diagnostic.path()).isEmpty();
            assertThat(diagnostic.message())
                    .startsWith("Manifest is not valid JSON or contains duplicate object keys:");
            assertThat(diagnostic.remediation()).isEqualTo("Fix the JSON syntax and remove duplicate object keys.");
        });
    }

    @Test
    void validate_duplicateKeyAfterNull_rejectedBeforeCanonicalization() {
        String duplicate = fixture("valid-project.json").replace(
                "\"created_by\": \"actor:ontology-editor\"",
                "\"created_by\": null,\"created_by\": \"actor:ontology-editor\"");

        ProjectManifestValidationResult result = validator.validate(TENANT, ACTOR, duplicate);

        assertThat(result.computedDigest()).isNull();
        assertThat(result.diagnostics()).singleElement()
                .extracting(ProjectManifestValidationResult.Diagnostic::code)
                .isEqualTo("malformed_json");
    }

    @Test
    void validate_nonObjectRoot_malformedManifestDiagnostic() {
        ProjectManifestValidationResult result = validator.validate(TENANT, ACTOR, "[]");

        assertOnlyDiagnostic(result, "malformed_manifest", "", null,
                "Manifest root must be a JSON object.", "Supply a Project Manifest v1 JSON object.");
    }

    @Test
    void generateDigest_missingRequiredProjectId_requiredFieldDiagnostic() {
        ObjectNode manifest = validProject();
        manifest.remove("project_id");

        ProjectManifestValidationResult result = generate(manifest);

        assertOnlyDiagnostic(result, "required_field", "/project_id", null,
                "Required field is missing or null: project_id.",
                "Supply the required Project Manifest v1 field.");
    }

    @Test
    void generateDigest_unspecifiedStageConfiguration_rejected() {
        ObjectNode manifest = validProject();
        ((ObjectNode) manifest.withArray("stages").get(0)).putObject("configuration").put("assume", true);

        ProjectManifestValidationResult result = generate(manifest);

        assertOnlyDiagnostic(result, "unsupported_field", "/stages/0/configuration", null,
                "Field is not defined by Project Manifest v1: configuration.",
                "Remove the unsupported field; v1 does not infer or silently preserve unspecified semantics.");
    }

    @Test
    void generateDigest_fractionalArtifactRevision_invalidRevisionDiagnostic() {
        ObjectNode manifest = validProject();
        ((ObjectNode) manifest.withArray("artifacts").get(0)).put("artifact_revision", 1.5);

        ProjectManifestValidationResult result = generate(manifest);

        assertOnlyDiagnostic(result, "invalid_revision", "/artifacts/0/artifact_revision", null,
                "artifact_revision must be a positive integer representable as a signed 64-bit value.",
                "Pin an exact positive integer revision; floating aliases and fractional values are invalid.");
    }

    @Test
    void generateDigest_uppercaseDigest_invalidDigestDiagnostic() {
        ObjectNode manifest = validProject();
        ((ObjectNode) manifest.withArray("artifacts").get(0)).put("content_digest", "sha256:ABC");

        ProjectManifestValidationResult result = generate(manifest);

        assertOnlyDiagnostic(result, "invalid_digest", "/artifacts/0/content_digest", "vocabulary:policy-terms",
                "Digest must use sha256: followed by 64 lowercase hexadecimal characters.",
                "Supply the content digest in sha256:<lowercase-hex> form.");
    }

    @Test
    void validate_missingManifestDigest_requiredFieldDiagnostic() {
        ObjectNode manifest = validProject();
        manifest.remove("manifest_digest");

        ProjectManifestValidationResult result = validator.validate(TENANT, ACTOR, write(manifest));

        assertOnlyDiagnostic(result, "required_field", "/manifest_digest", null,
                "Required field is missing or null: manifest_digest.",
                "Supply the required Project Manifest v1 field.");
    }

    @Test
    void generateDigest_notApplicableWithoutRationale_actionableDiagnostic() {
        ObjectNode manifest = validProject();
        ((ObjectNode) manifest.withArray("stages").get(1)).remove("rationale");

        ProjectManifestValidationResult result = generate(manifest);

        assertOnlyDiagnostic(result, "not_applicable_rationale_required", "/stages/1/rationale", "metadata-profile",
                "A not_applicable stage requires a non-empty rationale.",
                "Explain why this stage does not apply to the project.");
    }

    @Test
    void generateDigest_unknownOntologyRelease_missingReleaseDiagnostic() {
        when(metadataRepository.findByReleaseId(TENANT, RELEASE_ID)).thenReturn(Optional.empty());

        ProjectManifestValidationResult result = generate(validOntologyProject());

        assertOnlyDiagnostic(result, "ontology_release_not_found", "/ontology_modules/0/ontology_release_id",
                "insurance-core",
                "Exact ontology release is unavailable in the verified tenant: " + RELEASE_ID + ".",
                "Select an immutable ontology release available to the same tenant.");
    }

    @Test
    void generateDigest_wrongOntologyReleaseDigest_digestMismatchDiagnostic() {
        when(metadataRepository.findByReleaseId(TENANT, RELEASE_ID)).thenReturn(Optional.of(release(
                RELEASE_ID, "insurance-core", "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb",
                "ACTIVE")));

        ProjectManifestValidationResult result = generate(validOntologyProject());

        assertOnlyDiagnostic(result, "ontology_release_digest_mismatch",
                "/ontology_modules/0/ontology_release_digest", "insurance-core",
                "Declared ontology release digest does not match the resolved immutable release.",
                "Pin the exact digest returned by Syntology for the selected ontology release.");
    }

    @Test
    void generateDigest_wrongOntologyDefinition_identityMismatchDiagnostic() {
        when(metadataRepository.findByReleaseId(TENANT, RELEASE_ID))
                .thenReturn(Optional.of(release(RELEASE_ID, "other-ontology", RELEASE_DIGEST, "ACTIVE")));

        ProjectManifestValidationResult result = generate(validOntologyProject());

        assertOnlyDiagnostic(result, "ontology_release_identity_mismatch", "/ontology_modules/0", "insurance-core",
                "Resolved ontology release identity does not match the declared definition and release.",
                "Correct ontology_definition_id and ontology_release_id to identify one exact release.");
    }

    @Test
    void generateDigest_legacyReleaseWithoutDigest_digestUnavailableDiagnostic() {
        when(metadataRepository.findByReleaseId(TENANT, RELEASE_ID))
                .thenReturn(Optional.of(release(RELEASE_ID, "insurance-core", null, "DEPRECATED")));

        ProjectManifestValidationResult result = generate(validOntologyProject());

        assertOnlyDiagnostic(result, "ontology_release_digest_unavailable",
                "/ontology_modules/0/ontology_release_digest", "insurance-core",
                "Resolved legacy ontology release has no immutable release digest.",
                "Select a release with an established ontology-release-v1 digest.");
    }

    @Test
    void generateDigest_activeOntologyReleaseAlias_floatingReferenceDiagnostic() {
        ObjectNode manifest = validOntologyProject();
        ((ObjectNode) manifest.withArray("ontology_modules").get(0)).put("ontology_release_id", "active");

        ProjectManifestValidationResult result = generate(manifest);

        assertOnlyDiagnostic(result, "floating_release_reference", "/ontology_modules/0/ontology_release_id", null,
                "Ontology module release reference must be exact, not active.",
                "Pin an immutable ontology_release_id and its exact digest.");
        verifyNoInteractions(metadataRepository);
    }

    @Test
    void generateDigest_latestDependencyRevision_malformedReferenceDiagnostic() {
        ObjectNode manifest = validProject();
        ((ObjectNode) manifest.withArray("dependencies").get(0)).put("to", "taxonomy:policy-taxonomy@latest");

        ProjectManifestValidationResult result = generate(manifest);

        assertOnlyDiagnostic(result, "malformed_dependency_reference", "/dependencies/0/to",
                "taxonomy:policy-taxonomy@latest",
                "Dependency reference must use artifact_id@positive_artifact_revision: "
                        + "taxonomy:policy-taxonomy@latest.",
                "Pin the exact declared artifact identity and positive integer revision without aliases.");
    }

    @Test
    void generateDigest_unsupportedDependencyRelation_rejected() {
        ObjectNode manifest = validProject();
        ((ObjectNode) manifest.withArray("dependencies").get(0)).put("relation", "related-to");

        ProjectManifestValidationResult result = generate(manifest);

        assertOnlyDiagnostic(result, "unsupported_dependency_relation", "/dependencies/0/relation", null,
                "Unsupported dependency relation related-to.",
                "Use a dependency relation explicitly supported by Project Manifest v1.");
    }

    @Test
    void validate_loneUnicodeSurrogate_rejectedBeforeCanonicalization() {
        String malformed = fixture("valid-project.json").replace("project:insurance-core", "\\uD800");

        ProjectManifestValidationResult result = validator.validate(TENANT, ACTOR, malformed);

        assertThat(result.computedDigest()).isNull();
        assertOnlyDiagnostic(result, "malformed_unicode", "/project_id", null,
                "JSON string contains an unpaired surrogate or Unicode noncharacter.",
                "Supply well-formed Unicode strings as required by RFC 8785 and I-JSON.");
    }

    @Test
    void validate_unicodeNoncharacters_rejectedBeforeCanonicalization() {
        for (String escaped : List.of("\\uFDD0", "\\uFFFF", "\\uD83F\\uDFFE")) {
            String malformed = fixture("valid-project.json").replace("project:insurance-core", escaped);

            ProjectManifestValidationResult result = validator.validate(TENANT, ACTOR, malformed);

            assertThat(result.computedDigest()).isNull();
            assertThat(result.diagnostics()).singleElement()
                    .extracting(ProjectManifestValidationResult.Diagnostic::code)
                    .isEqualTo("malformed_unicode");
        }
    }

    @Test
    void generateDigest_invalidProjectRevisions_rejected() {
        for (String revision : List.of("0", "-1", "1.5", "1e3", "9223372036854775808")) {
            String malformed = fixture("valid-project.json").replace(
                    "\"project_revision\": 12", "\"project_revision\": " + revision);

            ProjectManifestValidationResult result = validator.generateDigest(TENANT, ACTOR, malformed);

            assertOnlyCode(result, "invalid_revision", "/project_revision");
            assertThat(result.computedDigest()).isNull();
        }
    }

    @Test
    void generateDigest_nonCanonicalDependencyRevisions_rejected() {
        for (String reference : List.of(
                "vocabulary:policy-terms",
                "vocabulary:policy-terms@0",
                "vocabulary:policy-terms@01",
                "vocabulary:policy-terms@-1",
                "vocabulary:policy-terms@+1",
                "vocabulary:policy-terms@9223372036854775808")) {
            ObjectNode manifest = validProject();
            ((ObjectNode) manifest.withArray("dependencies").get(0)).put("from", reference);

            ProjectManifestValidationResult result = generate(manifest);

            assertOnlyCode(result, "malformed_dependency_reference", "/dependencies/0/from");
        }
    }

    @Test
    void generateDigest_dependencyMatchesIdentityButNotRevision_missingExactReference() {
        ObjectNode manifest = validProject();
        ((ObjectNode) manifest.withArray("artifacts").get(0)).put("artifact_revision", 5);

        ProjectManifestValidationResult result = generate(manifest);

        assertOnlyCode(result, "missing_dependency_reference", "/dependencies/0/from");
    }

    @Test
    void generateDigest_duplicateArtifactAcrossRevisions_rejected() {
        ObjectNode manifest = validProject();
        ObjectNode duplicate = manifest.withArray("artifacts").get(0).deepCopy();
        duplicate.put("artifact_revision", 5);
        manifest.withArray("artifacts").add(duplicate);

        ProjectManifestValidationResult result = generate(manifest);

        assertOnlyCode(result, "duplicate_artifact_reference", "/artifacts/2/artifact_id");
    }

    @Test
    void generateDigest_duplicateStageId_rejected() {
        ObjectNode manifest = validProject();
        manifest.withArray("stages").add(manifest.withArray("stages").get(0).deepCopy());

        ProjectManifestValidationResult result = generate(manifest);

        assertOnlyCode(result, "duplicate_stage_reference", "/stages/3/stage_id");
    }

    @Test
    void generateDigest_duplicateValidationRunId_rejected() {
        ObjectNode manifest = validProject();
        manifest.withArray("validation_refs").add(manifest.withArray("validation_refs").get(0).deepCopy());

        ProjectManifestValidationResult result = generate(manifest);

        assertOnlyCode(result, "duplicate_validation_reference", "/validation_refs/1/validation_run_id");
    }

    @Test
    void generateDigest_duplicateOntologyDefinitionAcrossReleases_rejected() {
        ObjectNode manifest = validOntologyProject();
        ObjectNode duplicate = manifest.withArray("ontology_modules").get(0).deepCopy();
        duplicate.put("ontology_release_id", "release:insurance-core:3.2.1");
        manifest.withArray("ontology_modules").add(duplicate);
        when(metadataRepository.findByReleaseId(TENANT, RELEASE_ID))
                .thenReturn(Optional.of(release(RELEASE_ID, "insurance-core", RELEASE_DIGEST, "ACTIVE")));
        when(metadataRepository.findByReleaseId(TENANT, "release:insurance-core:3.2.1"))
                .thenReturn(Optional.of(release(
                        "release:insurance-core:3.2.1", "insurance-core", RELEASE_DIGEST, "ACTIVE")));

        ProjectManifestValidationResult result = generate(manifest);

        assertOnlyCode(result, "duplicate_ontology_module", "/ontology_modules/1/ontology_definition_id");
    }

    @Test
    void generateDigest_sameReleaseUnderDifferentDefinitions_duplicateReleaseDiagnostic() {
        ObjectNode manifest = validOntologyProject();
        ObjectNode duplicate = manifest.withArray("ontology_modules").get(0).deepCopy();
        duplicate.put("ontology_definition_id", "other-ontology");
        manifest.withArray("ontology_modules").add(duplicate);
        when(metadataRepository.findByReleaseId(TENANT, RELEASE_ID))
                .thenReturn(Optional.of(release(RELEASE_ID, "insurance-core", RELEASE_DIGEST, "ACTIVE")));

        ProjectManifestValidationResult result = generate(manifest);

        assertThat(result.diagnostics())
                .extracting(ProjectManifestValidationResult.Diagnostic::code)
                .contains("duplicate_ontology_release_reference", "ontology_release_identity_mismatch");
    }

    @Test
    void generateDigest_sameEndpointsWithDifferentRelations_valid() {
        ObjectNode manifest = validProject();
        manifest.withArray("dependencies").add(dependency(
                "vocabulary:policy-terms@4", "taxonomy:policy-taxonomy@2", "mapping-input"));

        ProjectManifestValidationResult result = generate(manifest);

        assertThat(result.valid()).isTrue();
        assertThat(result.diagnostics()).isEmpty();
    }

    @Test
    void generateDigest_invalidValidationResultDigest_rejectedWithoutLookup() {
        ObjectNode manifest = validProject();
        ((ObjectNode) manifest.withArray("validation_refs").get(0)).put("result_digest", "md5:abc");

        ProjectManifestValidationResult result = generate(manifest);

        assertOnlyCode(result, "invalid_digest", "/validation_refs/0/result_digest");
        verifyNoInteractions(metadataRepository);
    }

    @Test
    void generateDigest_invalidOntologyReleaseDigest_rejectedBeforeLookup() {
        ObjectNode manifest = validOntologyProject();
        ((ObjectNode) manifest.withArray("ontology_modules").get(0)).put("ontology_release_digest", "sha256:ABC");

        ProjectManifestValidationResult result = generate(manifest);

        assertOnlyCode(result, "invalid_digest", "/ontology_modules/0/ontology_release_digest");
        verifyNoInteractions(metadataRepository);
    }

    @Test
    void validate_malformedDeclaredManifestDigest_invalidRatherThanMismatch() {
        ObjectNode manifest = validProject();
        manifest.put("manifest_digest", "sha256:ABC");

        ProjectManifestValidationResult result = validator.validate(TENANT, ACTOR, write(manifest));

        assertOnlyCode(result, "invalid_digest", "/manifest_digest");
    }

    @Test
    void generateDigest_unsupportedArtifactKindAndApplicability_rejected() {
        ObjectNode badKind = validProject();
        ((ObjectNode) badKind.withArray("artifacts").get(0)).put("artifact_kind", "custom_rdf");
        assertOnlyCode(generate(badKind), "unsupported_artifact_kind", "/artifacts/0/artifact_kind");

        ObjectNode badApplicability = validProject();
        ((ObjectNode) badApplicability.withArray("stages").get(0)).put("applicability", "sometimes");
        assertOnlyCode(generate(badApplicability), "unsupported_applicability", "/stages/0/applicability");
    }

    @Test
    void validate_malformedJsonVariants_rejected() {
        List<String> malformedInputs = new java.util.ArrayList<>();
        malformedInputs.add(null);
        malformedInputs.add("{");
        malformedInputs.add(fixture("valid-project.json") + " {}");
        for (String malformed : malformedInputs) {
            ProjectManifestValidationResult result = validator.validate(TENANT, ACTOR, malformed);

            assertOnlyCode(result, "malformed_json", "");
            assertThat(result.computedDigest()).isNull();
        }
    }

    @Test
    void generateDigest_clientSuppliedTenantField_rejected() {
        ObjectNode manifest = validOntologyProject();
        manifest.put("tenant_id", "tenant-b");

        ProjectManifestValidationResult result = generate(manifest);

        assertOnlyCode(result, "unsupported_field", "/tenant_id");
        verifyNoInteractions(metadataRepository);
    }

    @Test
    void generateDigest_missingVerifiedActor_rejected() {
        for (String actor : java.util.Arrays.asList(null, "", " ")) {
            ObjectNode manifest = validProject();

            ProjectManifestValidationResult result = generate(TENANT, actor, manifest);

            assertOnlyCode(result, "actor_required", "/provenance/created_by");
            verifyNoInteractions(metadataRepository);
        }
    }

    @Test
    void generateDigest_missingVerifiedTenant_rejectedWithoutLookup() {
        for (String tenant : java.util.Arrays.asList(null, "", " ")) {
            ObjectNode manifest = validOntologyProject();

            ProjectManifestValidationResult result = generate(tenant, ACTOR, manifest);

            assertOnlyCode(result, "tenant_required", "");
            verifyNoInteractions(metadataRepository);
        }
    }

    @Test
    void generateDigest_foreignTenantRelease_notFound() {
        when(metadataRepository.findByReleaseId(TENANT, RELEASE_ID))
                .thenReturn(Optional.of(releaseInTenant(
                        "tenant-b", RELEASE_ID, "insurance-core", RELEASE_DIGEST, "ACTIVE")));

        ProjectManifestValidationResult result = generate(validOntologyProject());

        assertOnlyCode(result, "ontology_release_not_found", "/ontology_modules/0/ontology_release_id");
    }

    @Test
    void generateDigest_invalidProvenanceSourceReferences_rejected() {
        ObjectNode wrongType = validProject();
        ((ObjectNode) wrongType.get("provenance")).put("source_refs", "source:not-an-array");
        assertOnlyCode(generate(wrongType), "invalid_type", "/provenance/source_refs");

        ObjectNode blankEntry = validProject();
        ((ObjectNode) blankEntry.get("provenance")).withArray("source_refs").add(" ");
        assertOnlyCode(generate(blankEntry), "invalid_reference", "/provenance/source_refs/1");
    }

    private ProjectManifestValidationResult generate(ObjectNode manifest) {
        return generate(TENANT, ACTOR, manifest);
    }

    private ProjectManifestValidationResult generate(String tenant, String actor, ObjectNode manifest) {
        manifest.remove("manifest_digest");
        return validator.generateDigest(tenant, actor, write(manifest));
    }

    private ObjectNode validProject() {
        return (ObjectNode) readFixture("valid-project.json");
    }

    private ObjectNode validOntologyProject() {
        return (ObjectNode) readFixture("valid-ontology-project.json");
    }

    private com.fasterxml.jackson.databind.JsonNode readFixture(String name) {
        try {
            return MAPPER.readTree(fixture(name));
        } catch (JsonProcessingException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private String fixture(String name) {
        try (InputStream input = getClass().getResourceAsStream("/project-manifests/v1/" + name)) {
            if (input == null) {
                throw new IllegalStateException("Missing fixture " + name);
            }
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private String write(ObjectNode manifest) {
        try {
            return MAPPER.writeValueAsString(manifest);
        } catch (JsonProcessingException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    private ObjectNode artifact(String artifactId) {
        ObjectNode artifact = MAPPER.createObjectNode();
        artifact.put("artifact_id", artifactId);
        artifact.put("artifact_kind", "controlled_vocabulary");
        artifact.put("artifact_revision", 1);
        artifact.put("content_digest",
                "sha256:1111111111111111111111111111111111111111111111111111111111111111");
        artifact.put("media_type", "application/json");
        artifact.put("provenance_ref", "provenance:" + artifactId + ":1");
        return artifact;
    }

    private ObjectNode dependency(String from, String to, String relation) {
        ObjectNode dependency = MAPPER.createObjectNode();
        dependency.put("from", from);
        dependency.put("to", to);
        dependency.put("relation", relation);
        return dependency;
    }

    private OntologyVersion release(String releaseId, String ontologyId, String digest, String status) {
        return releaseInTenant(TENANT, releaseId, ontologyId, digest, status);
    }

    private OntologyVersion releaseInTenant(
            String tenantId,
            String releaseId,
            String ontologyId,
            String digest,
            String status
    ) {
        return new OntologyVersion(
                UUID.nameUUIDFromBytes(releaseId.getBytes(StandardCharsets.UTF_8)),
                tenantId,
                "3.2.0",
                "Insurance Core",
                null,
                "/graph",
                status,
                Instant.EPOCH,
                releaseId,
                digest,
                ontologyId
        );
    }

    private void assertOnlyCode(ProjectManifestValidationResult result, String code, String path) {
        assertThat(result.valid()).isFalse();
        assertThat(result.diagnostics()).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.code()).isEqualTo(code);
            assertThat(diagnostic.path()).isEqualTo(path);
        });
    }

    private void assertOnlyDiagnostic(
            ProjectManifestValidationResult result,
            String code,
            String path,
            String artifactId,
            String message,
            String remediation
    ) {
        assertThat(result.valid()).isFalse();
        assertThat(result.diagnostics()).containsExactly(ProjectManifestValidationResult.Diagnostic.error(
                code, path, artifactId, message, remediation));
    }
}
