package org.synanton.synflux.experiment;

/** Immutable digest-pinned reference to a stage artifact stored through the existing Content Cache. */
public record ArtifactReference(
        String mediaType,
        String sha256,
        long bytes,
        String contentReference
) {
}
