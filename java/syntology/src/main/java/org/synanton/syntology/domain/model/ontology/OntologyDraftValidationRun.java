package org.synanton.syntology.domain.model.ontology;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;

/** Persisted validation evidence bound to one exact immutable draft snapshot. */
public record OntologyDraftValidationRun(
        String tenantId,
        String validationRunId,
        String ontologyId,
        long draftRevision,
        String draftOwnerActorId,
        String contentDigest,
        OntologyDraftSnapshot snapshot,
        String validatorVersion,
        String rulesetVersion,
        OntologyDraftValidationOutcome outcome,
        @Nullable String resultDigest,
        List<OntologyDraftDiagnostic> diagnostics,
        String createdBy,
        Instant createdAt,
        @Nullable Instant startedAt,
        @Nullable Instant completedAt,
        int attemptCount
) {
    public OntologyDraftValidationRun {
        diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
    }
}
