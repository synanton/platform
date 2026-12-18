package org.synanton.synflux.extraction.ontology;

import java.util.Objects;

/** Immutable ontology release identity resolved for extraction. */
public record OntologyRelease(
        String releaseId,
        String releaseDigest,
        String projectReleaseId,
        String projectReleaseDigest
) {
    public OntologyRelease(String releaseId, String releaseDigest) {
        this(releaseId, releaseDigest, null, null);
    }

    public OntologyRelease {
        Objects.requireNonNull(releaseId, "releaseId");
    }
}
