package org.synanton.syntology.domain.model.ontology;

import java.time.Instant;
import java.util.Objects;

/** Append-only audit event committed atomically with a binding revision/head mutation. */
public record OntologyBindingAuditEvent(
        String tenantId,
        String eventId,
        String bindingId,
        long revision,
        OntologyBindingOperation operation,
        String actorId,
        Long previousRevision,
        OntologyBindingState previousState,
        OntologyBindingState newState,
        String outcome,
        String projectReleaseId,
        String projectReleaseDigest,
        String ontologyId,
        String ontologyReleaseId,
        String ontologyReleaseDigest,
        String changeReason,
        Instant occurredAt
) {
    public static final String OUTCOME_COMMITTED = "COMMITTED";

    public OntologyBindingAuditEvent {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(eventId, "eventId");
        Objects.requireNonNull(bindingId, "bindingId");
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(actorId, "actorId");
        Objects.requireNonNull(newState, "newState");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(projectReleaseId, "projectReleaseId");
        Objects.requireNonNull(projectReleaseDigest, "projectReleaseDigest");
        Objects.requireNonNull(ontologyId, "ontologyId");
        Objects.requireNonNull(ontologyReleaseId, "ontologyReleaseId");
        Objects.requireNonNull(ontologyReleaseDigest, "ontologyReleaseDigest");
        Objects.requireNonNull(occurredAt, "occurredAt");
        if (revision < 1) {
            throw new IllegalArgumentException("revision must be positive");
        }
    }
}
