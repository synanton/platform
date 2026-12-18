package org.synanton.syntology.domain.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.synanton.syntology.domain.model.ontology.OntologyDraftDiagnostic;
import org.synanton.syntology.domain.model.ontology.OntologyDraftValidationOutcome;
import org.synanton.syntology.domain.model.ontology.OntologyDraftValidationRun;
import org.synanton.syntology.domain.port.out.OntologyDraftValidationRepository;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Background worker that claims queued validation runs and evaluates their immutable snapshots. */
@Component
public class OntologyDraftValidationWorker {
    private static final Logger log = LoggerFactory.getLogger(OntologyDraftValidationWorker.class);
    static final int MAX_EXECUTION_ATTEMPTS = 3;
    private static final long STALE_RUNNING_SECONDS = 300;

    private final OntologyDraftValidationRepository repository;
    private final OntologyDraftValidationService validationService;
    private final OntologyDraftValidationExecutor executor;
    private final Clock clock;
    private final int batchSize;
    @Value("${syntology.ontology.validation.scheduler-enabled:true}")
    private boolean schedulerEnabled = true;

    public OntologyDraftValidationWorker(
            OntologyDraftValidationRepository repository,
            OntologyDraftValidationService validationService,
            OntologyDraftValidationExecutor executor,
            Clock clock,
            @Value("${syntology.ontology.validation.batch-size:10}") int batchSize
    ) {
        this.repository = repository;
        this.validationService = validationService;
        this.executor = executor;
        this.clock = clock;
        this.batchSize = Math.max(1, batchSize);
    }

    @Scheduled(fixedDelayString = "${syntology.ontology.validation.poll-delay-ms:1000}")
    public void scheduledPoll() {
        if (!schedulerEnabled) {
            return;
        }
        try {
            poll();
        } catch (RuntimeException failure) {
            log.warn("Ontology draft validation polling skipped: {}", failure.getMessage());
        }
    }

    public void poll() {
        recoverStaleRuns();
        for (int index = 0; index < batchSize; index++) {
            if (!processNext()) {
                return;
            }
        }
    }

    public void recoverStaleRuns() {
        Instant cutoff = clock.instant().minusSeconds(STALE_RUNNING_SECONDS);
        for (OntologyDraftValidationRun run : repository.listStaleRunning(cutoff)) {
            if (run.attemptCount() < MAX_EXECUTION_ATTEMPTS) {
                repository.requeue(run.tenantId(), run.validationRunId(), run.attemptCount());
                continue;
            }
            finishExecutionFailure(
                    run,
                    "validation_execution_timed_out",
                    "Validation worker stopped before completing this run",
                    "Inspect validation worker health; this terminal run is retained as history.");
        }
    }

    public boolean processNext() {
        Instant startedAt = clock.instant();
        Optional<OntologyDraftValidationRun> claimed = repository.claimNextQueued(startedAt);
        if (claimed.isEmpty()) {
            return false;
        }
        OntologyDraftValidationRun run = claimed.get();
        OntologyDraftValidationOutcome outcome;
        List<OntologyDraftDiagnostic> diagnostics;
        try {
            diagnostics = executor.validate(run.snapshot());
            outcome = diagnostics.isEmpty()
                    ? OntologyDraftValidationOutcome.SUCCEEDED
                    : OntologyDraftValidationOutcome.FAILED;
        } catch (RuntimeException failure) {
            log.warn("Ontology draft validation execution failed run={} ontology={} revision={}",
                    run.validationRunId(), run.ontologyId(), run.draftRevision(), failure);
            if (run.attemptCount() < MAX_EXECUTION_ATTEMPTS) {
                repository.requeue(run.tenantId(), run.validationRunId(), run.attemptCount());
                return true;
            }
            finishExecutionFailure(
                    run,
                    "validation_execution_failed",
                    "Validation execution failed before producing a result",
                    "Inspect validation worker health; this terminal run is retained as history.");
            return true;
        }
        String resultDigest = validationService.resultDigest(run, outcome, diagnostics);
        Instant completedAt = clock.instant();
        boolean completed = repository.complete(
                run.tenantId(), run.validationRunId(), run.attemptCount(),
                outcome, resultDigest, diagnostics, completedAt);
        if (!completed) {
            log.warn("Ontology draft validation completion lost ownership run={} attempt={}",
                    run.validationRunId(), run.attemptCount());
        }
        return true;
    }

    private void finishExecutionFailure(
            OntologyDraftValidationRun run,
            String code,
            String message,
            String remediation
    ) {
        List<OntologyDraftDiagnostic> diagnostics = List.of(
                new OntologyDraftDiagnostic(code, "/validation", run.ontologyId(), message, remediation));
        String resultDigest = validationService.resultDigest(
                run, OntologyDraftValidationOutcome.FAILED, diagnostics);
        repository.complete(
                run.tenantId(), run.validationRunId(), run.attemptCount(),
                OntologyDraftValidationOutcome.FAILED, resultDigest, diagnostics, clock.instant());
    }
}
