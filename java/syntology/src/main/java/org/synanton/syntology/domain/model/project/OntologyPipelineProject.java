package org.synanton.syntology.domain.model.project;

import java.time.Instant;

/** Tenant-owned project and its optimistic-concurrency head. */
public record OntologyPipelineProject(
        String tenantId,
        String projectId,
        String ownerActorId,
        long currentRevision,
        Instant createdAt
) {
}
