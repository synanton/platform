package org.synanton.syntology.domain.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ProjectIdentityTest {
    private static final List<String> BASELINE = List.of(
            "tenant-a", "project:insurance-core", "12", "sha256:manifest",
            "validator-v1", "project-manifest-v1", "sha256:input", "sha256:result");

    @Test
    void validationRunId_sameExactEvidence_hasStableGoldenIdentity() {
        assertThat(identity(BASELINE))
                .isEqualTo("validation:76132a76-98be-5334-b662-3e0ba219e1cc")
                .isEqualTo(identity(BASELINE));
    }

    @Test
    void validationRunId_everyIdentityInput_changesRunId() {
        String baseline = identity(BASELINE);
        for (int index = 0; index < BASELINE.size(); index++) {
            List<String> changed = new java.util.ArrayList<>(BASELINE);
            changed.set(index, index == 2 ? "13" : changed.get(index) + "-changed");
            assertThat(identity(changed)).as("input index %s", index).isNotEqualTo(baseline);
        }
    }

    @Test
    void projectReleaseId_exactRevisionAndDigest_hasStableGoldenIdentity() {
        assertThat(releaseIdentity("tenant-a", "project:insurance-core", 12, "sha256:manifest"))
                .isEqualTo("1468550c-0961-5949-b8ac-44b7a327432b");
        assertThat(releaseIdentity("tenant-b", "project:insurance-core", 12, "sha256:manifest"))
                .isNotEqualTo("1468550c-0961-5949-b8ac-44b7a327432b");
        assertThat(releaseIdentity("tenant-a", "project:other", 12, "sha256:manifest"))
                .isNotEqualTo("1468550c-0961-5949-b8ac-44b7a327432b");
        assertThat(releaseIdentity("tenant-a", "project:insurance-core", 13, "sha256:manifest"))
                .isNotEqualTo("1468550c-0961-5949-b8ac-44b7a327432b");
        assertThat(releaseIdentity("tenant-a", "project:insurance-core", 12, "sha256:other"))
                .isNotEqualTo("1468550c-0961-5949-b8ac-44b7a327432b");
    }

    private String releaseIdentity(String tenantId, String projectId, long revision, String digest) {
        return ProjectIdentity.projectReleaseId(tenantId, projectId, revision, digest).toString();
    }

    private String identity(List<String> values) {
        return "validation:" + ProjectIdentity.validationRunId(
                values.get(0), values.get(1), Long.parseLong(values.get(2)), values.get(3),
                values.get(4), values.get(5), values.get(6), values.get(7));
    }
}
