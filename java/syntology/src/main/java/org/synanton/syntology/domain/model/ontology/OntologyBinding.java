package org.synanton.syntology.domain.model.ontology;

import java.time.Instant;
import java.util.Objects;

/** Mutable head pointer for an immutable-revision ontology binding aggregate. */
public record OntologyBinding(
        String tenantId,
        String bindingId,
        OntologyBindingScopeType scopeType,
        String scopeKey,
        String ownerActorId,
        long currentRevision,
        OntologyBindingState state,
        Instant createdAt,
        Instant updatedAt
) {
    public OntologyBinding {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(bindingId, "bindingId");
        Objects.requireNonNull(scopeType, "scopeType");
        Objects.requireNonNull(scopeKey, "scopeKey");
        Objects.requireNonNull(ownerActorId, "ownerActorId");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
        if (currentRevision < 1) {
            throw new IllegalArgumentException("currentRevision must be positive");
        }
    }
}
