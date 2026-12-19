package org.synanton.ingestioncache.domain;

import java.util.Objects;

/** Pinned ontology release identity used for an extraction request/generation. */
public record OntologyReleaseRef(
        String releaseId,
        String releaseDigest,
        String projectReleaseId,
        String projectReleaseDigest,
        String ontologyId,
        String bindingSource
) {
    public OntologyReleaseRef(String releaseId, String releaseDigest) {
        this(releaseId, releaseDigest, null, null, null, null);
    }

    public OntologyReleaseRef(String releaseId, String releaseDigest,
                              String projectReleaseId, String projectReleaseDigest) {
        this(releaseId, releaseDigest, projectReleaseId, projectReleaseDigest, null, null);
    }

    public OntologyReleaseRef {
        Objects.requireNonNull(releaseId, "releaseId");
    }
}
