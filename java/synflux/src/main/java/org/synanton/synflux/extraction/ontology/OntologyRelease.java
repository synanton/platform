package org.synanton.synflux.extraction.ontology;

import java.util.Objects;

/** Immutable ontology release identity resolved for extraction. */
public record OntologyRelease(
        String releaseId,
        String releaseDigest,
        String projectReleaseId,
        String projectReleaseDigest,
        String ontologyId,
        String bindingSource
) {
    public OntologyRelease(String releaseId, String releaseDigest) {
        this(releaseId, releaseDigest, null, null, null, null);
    }

    public OntologyRelease(String releaseId, String releaseDigest,
                           String projectReleaseId, String projectReleaseDigest) {
        this(releaseId, releaseDigest, projectReleaseId, projectReleaseDigest, null, null);
    }

    public OntologyRelease {
        Objects.requireNonNull(releaseId, "releaseId");
    }
}
