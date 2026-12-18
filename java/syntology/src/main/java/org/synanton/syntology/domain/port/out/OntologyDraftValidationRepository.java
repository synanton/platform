package org.synanton.syntology.domain.port.out;

import org.synanton.syntology.domain.model.ontology.OntologyDraftDiagnostic;
import org.synanton.syntology.domain.model.ontology.OntologyDraftValidationOutcome;
import org.synanton.syntology.domain.model.ontology.OntologyDraftValidationRun;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface OntologyDraftValidationRepository {

    Optional<OntologyDraftValidationRun> findById(String tenantId, String validationRunId);

    List<OntologyDraftValidationRun> listByOntology(String tenantId, String ontologyId);

    boolean insert(OntologyDraftValidationRun run);

    Optional<OntologyDraftValidationRun> claimNextQueued(Instant startedAt);

    List<OntologyDraftValidationRun> listStaleRunning(Instant startedBefore);

    boolean requeue(String tenantId, String validationRunId, int attemptCount);

    boolean complete(
            String tenantId,
            String validationRunId,
            int attemptCount,
            OntologyDraftValidationOutcome outcome,
            String resultDigest,
            List<OntologyDraftDiagnostic> diagnostics,
            Instant completedAt
    );
}
