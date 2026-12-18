package org.synanton.syntology.domain.model.project;

import org.jspecify.annotations.Nullable;

import java.time.Instant;

/** Immutable content-addressed artifact revision owned by a project. */
public record ProjectArtifact(
        String tenantId,
        String projectId,
        String artifactId,
        ProjectManifest.ArtifactKind artifactKind,
        long artifactRevision,
        String contentDigest,
        String mediaType,
        @Nullable String profileId,
        String provenanceRef,
        byte[] content,
        Instant createdAt
) {
    public ProjectArtifact {
        content = content.clone();
    }

    @Override
    public byte[] content() {
        return content.clone();
    }
}
