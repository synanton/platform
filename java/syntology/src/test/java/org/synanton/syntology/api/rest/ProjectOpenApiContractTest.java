package org.synanton.syntology.api.rest;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class ProjectOpenApiContractTest {

    @Test
    void openapiSource_matchesPrerequisiteRoutesAndManifestContract() throws IOException {
        String document = readContract();

        assertThat(document)
                .contains("operationId: createProject")
                .contains("operationId: createArtifactRevision")
                .contains("operationId: createProjectRevision")
                .contains("operationId: validateProjectRevision")
                .contains("operationId: evaluateProjectReleaseEligibility")
                .contains("manifest_version: { type: integer, enum: [1] }")
                .contains("pattern: '^sha256:[0-9a-f]{64}$'")
                .contains("additionalProperties: false")
                .contains("validationRunId: { type: [string, 'null'] }")
                .contains("artifactId: { type: [string, 'null'] }")
                .contains("retryable: { type: boolean, enum: [false] }")
                .contains("operationId: createProjectRelease")
                .contains("operationId: getProjectRelease")
                .contains("operationId: listProjectReleases")
                .contains("operationId: listOntologies")
                .contains("operationId: createOntology")
                .contains("operationId: getOntology")
                .contains("operationId: createOntologyDraftForExisting")
                .contains("operationId: getOntologyDraft")
                .contains("operationId: updateOntologyDraft")
                .contains("operationId: importOntologyDraft")
                .contains("operationId: submitOntologyDraftValidation")
                .contains("operationId: getOntologyDraftValidationRun")
                .contains("operationId: listOntologyDraftValidationRuns")
                .contains("operationId: publishOntologyDraft")
                .contains("operationId: listOntologyReleases")
                .contains("operationId: getOntologyRelease")
                .contains("operationId: exportOntologyRelease")
                .contains("enum: [QUEUED, RUNNING, SUCCEEDED, FAILED]")
                .contains("enum: [datatype, minCount, maxCount, allowedValue]")
                .contains("enum: [turtle, hcl]")
                .contains("enum: [json]")
                .doesNotContain("AuthorizationError")
                .doesNotContain("activateProject")
                .doesNotContain("setDefaultBinding");
    }

    private String readContract() throws IOException {
        Path root = Path.of(System.getProperty("user.dir"));
        Path document = root.resolve("docs/api/rest/openapi-syntology.yaml").normalize();
        if (!Files.exists(document)) {
            document = root.resolve("../../docs/api/rest/openapi-syntology.yaml").normalize();
        }
        assertThat(document).exists();
        return Files.readString(document);
    }
}
