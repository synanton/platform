package org.synanton.syntology.domain.model.ontology;

import java.time.Instant;
import java.util.Objects;

/** Immutable revision of one ontology binding; target fields are retained on revocation. */
public record OntologyBindingRevision(
        String tenantId,
        String bindingId,
        long revision,
        OntologyBindingScopeType scopeType,
        String scopeKey,
        OntologyBindingState state,
        String projectReleaseId,
        String projectReleaseDigest,
        String ontologyId,
        String ontologyReleaseId,
        String ontologyReleaseDigest,
        String profileId,
        String ownerActorId,
        String changedBy,
        String changeReason,
        Instant createdAt
) {
    public OntologyBindingRevision {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(bindingId, "bindingId");
        Objects.requireNonNull(scopeType, "scopeType");
        Objects.requireNonNull(scopeKey, "scopeKey");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(projectReleaseId, "projectReleaseId");
        Objects.requireNonNull(projectReleaseDigest, "projectReleaseDigest");
        Objects.requireNonNull(ontologyId, "ontologyId");
        Objects.requireNonNull(ontologyReleaseId, "ontologyReleaseId");
        Objects.requireNonNull(ontologyReleaseDigest, "ontologyReleaseDigest");
        Objects.requireNonNull(ownerActorId, "ownerActorId");
        Objects.requireNonNull(changedBy, "changedBy");
        Objects.requireNonNull(createdAt, "createdAt");
        if (revision < 1) {
            throw new IllegalArgumentException("revision must be positive");
        }
    }
}
