package org.synanton.syntology.domain.model.project;

import java.time.Instant;

/** Immutable exact manifest snapshot for one project revision. */
public record ProjectRevision(
        String tenantId,
        String projectId,
        long projectRevision,
        String manifestDigest,
        String manifestJson,
        String createdBy,
        Instant createdAt
) {
}
