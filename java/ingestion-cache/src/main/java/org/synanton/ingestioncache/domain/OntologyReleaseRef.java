package org.synanton.ingestioncache.domain;

import java.util.Objects;

/** Pinned ontology release identity used for an extraction request/generation. */
public record OntologyReleaseRef(
        String releaseId,
        String releaseDigest,
        String projectReleaseId,
        String projectReleaseDigest,
        String ontologyId,
        String bindingSource,
        String bindingId,
        Long bindingRevision,
        String bindingScopeType,
        String bindingScopeKey,
        String bindingContractVersion
) {
    public OntologyReleaseRef(String releaseId, String releaseDigest) {
        this(releaseId, releaseDigest, null, null, null, null);
    }

    public OntologyReleaseRef(String releaseId, String releaseDigest,
                              String projectReleaseId, String projectReleaseDigest) {
        this(releaseId, releaseDigest, projectReleaseId, projectReleaseDigest, null, null);
    }

    public OntologyReleaseRef(String releaseId, String releaseDigest,
                              String projectReleaseId, String projectReleaseDigest,
                              String ontologyId, String bindingSource) {
        this(releaseId, releaseDigest, projectReleaseId, projectReleaseDigest,
                ontologyId, bindingSource, null, null, null, null, null);
    }

    public OntologyReleaseRef {
        Objects.requireNonNull(releaseId, "releaseId");
    }
}
