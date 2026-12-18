package org.synanton.syntology.domain.model.project;

import java.time.Instant;

/** Immutable validation outcome bound to one exact project revision, digest, and input fingerprint. */
public record ProjectValidationRun(
        String tenantId,
        String projectId,
        long projectRevision,
        String manifestDigest,
        String validationRunId,
        String validatorVersion,
        String profileVersion,
        String rulesetVersion,
        String inputFingerprint,
        String outcome,
        String resultDigest,
        String diagnosticsJson,
        String createdBy,
        Instant createdAt
) {
    public static final String SUCCESS = "SUCCESS";
    public static final String FAILED = "FAILED";
}
