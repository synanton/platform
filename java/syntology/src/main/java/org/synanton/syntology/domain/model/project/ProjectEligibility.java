package org.synanton.syntology.domain.model.project;

import org.jspecify.annotations.Nullable;

import java.util.List;

/** Reproducible release-eligibility evaluation for one exact revision and manifest digest. */
public record ProjectEligibility(
        boolean eligible,
        String projectId,
        long projectRevision,
        String manifestDigest,
        String inputFingerprint,
        @Nullable String validationRunId,
        List<ProjectManifestValidationResult.Diagnostic> diagnostics
) {
    public ProjectEligibility {
        diagnostics = List.copyOf(diagnostics);
    }
}
