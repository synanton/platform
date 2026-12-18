package org.synanton.syntology.domain.model.project;

import java.time.Instant;

/** Immutable released snapshot of one exact validated project revision. */
public record ProjectRelease(
        String tenantId,
        String releaseId,
        String projectId,
        long projectRevision,
        String manifestDigest,
        String manifestJson,
        String validationRunId,
        String createdBy,
        Instant createdAt
) {
}
