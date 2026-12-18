package org.synanton.syntology.domain.service;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.synanton.syntology.domain.model.ontology.OntologyDraftDiagnostic;
import org.synanton.syntology.domain.model.ontology.OntologyDraftSnapshot;
import org.synanton.syntology.domain.model.ontology.OntologyDraftValidationOutcome;
import org.synanton.syntology.domain.model.ontology.OntologyDraftValidationRun;
import org.synanton.syntology.domain.port.out.OntologyDraftValidationRepository;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class OntologyDraftValidationWorkerTest {
    private static final String TENANT = "tenant-worker";
    private static final String RUN_ID = "validation:worker-test";
    private static final String DIGEST = "sha256:" + "a".repeat(64);
    private static final Instant NOW = Instant.parse("2026-12-18T00:00:00Z");

    @Test
    void transientExecutionFailureRetriesUpToLimitThenSucceeds() {
        OntologyDraftValidationRepository repository = mock(OntologyDraftValidationRepository.class);
        OntologyDraftValidationService service = mock(OntologyDraftValidationService.class);
        OntologyDraftValidationExecutor executor = mock(OntologyDraftValidationExecutor.class);
        when(repository.claimNextQueued(any()))
                .thenReturn(Optional.of(run(1)))
                .thenReturn(Optional.of(run(2)));
        when(executor.validate(any()))
                .thenThrow(new RuntimeException("transient"))
                .thenReturn(List.of());
        when(service.resultDigest(any(), any(), any())).thenReturn(DIGEST);
        var worker = new OntologyDraftValidationWorker(
                repository, service, executor, Clock.fixed(NOW, ZoneOffset.UTC), 1);

        assertThat(worker.processNext()).isTrue();
        verify(repository).requeue(TENANT, RUN_ID, 1);
        verify(repository, never()).complete(any(), any(), anyInt(), any(), any(), any(), any());

        assertThat(worker.processNext()).isTrue();
        verify(repository).complete(TENANT, RUN_ID, 2,
                OntologyDraftValidationOutcome.SUCCEEDED, DIGEST, List.of(), NOW);
    }

    @Test
    void staleRunningRunIsRequeuedOrFailedAfterMaxAttempts() {
        OntologyDraftValidationRepository repository = mock(OntologyDraftValidationRepository.class);
        OntologyDraftValidationService service = mock(OntologyDraftValidationService.class);
        OntologyDraftValidationExecutor executor = mock(OntologyDraftValidationExecutor.class);
        when(repository.listStaleRunning(any())).thenReturn(List.of(run(1), run(3)));
        when(service.resultDigest(any(), any(), any())).thenReturn(DIGEST);
        var worker = new OntologyDraftValidationWorker(
                repository, service, executor, Clock.fixed(NOW, ZoneOffset.UTC), 1);

        worker.recoverStaleRuns();

        verify(repository).requeue(TENANT, RUN_ID, 1);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OntologyDraftDiagnostic>> diagnostics =
                ArgumentCaptor.forClass(List.class);
        verify(repository).complete(eq(TENANT), eq(RUN_ID), eq(3),
                eq(OntologyDraftValidationOutcome.FAILED), eq(DIGEST), diagnostics.capture(), eq(NOW));
        assertThat(diagnostics.getValue()).extracting(OntologyDraftDiagnostic::code)
                .containsExactly("validation_execution_timed_out");
    }

    @Test
    void exhaustedTransientFailureIsPersistedAsTerminalFailed() {
        OntologyDraftValidationRepository repository = mock(OntologyDraftValidationRepository.class);
        OntologyDraftValidationService service = mock(OntologyDraftValidationService.class);
        OntologyDraftValidationExecutor executor = mock(OntologyDraftValidationExecutor.class);
        when(repository.claimNextQueued(any())).thenReturn(Optional.of(run(3)));
        when(executor.validate(any())).thenThrow(new RuntimeException("still failing"));
        when(service.resultDigest(any(), any(), any())).thenReturn(DIGEST);
        var worker = new OntologyDraftValidationWorker(
                repository, service, executor, Clock.fixed(NOW, ZoneOffset.UTC), 1);

        assertThat(worker.processNext()).isTrue();

        verify(repository, never()).requeue(any(), any(), anyInt());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<OntologyDraftDiagnostic>> diagnostics =
                ArgumentCaptor.forClass(List.class);
        verify(repository).complete(eq(TENANT), eq(RUN_ID), eq(3),
                eq(OntologyDraftValidationOutcome.FAILED), eq(DIGEST), diagnostics.capture(), eq(NOW));
        assertThat(diagnostics.getValue()).extracting(OntologyDraftDiagnostic::code)
                .containsExactly("validation_execution_failed");
    }

    private static OntologyDraftValidationRun run(int attemptCount) {
        return new OntologyDraftValidationRun(
                TENANT, RUN_ID, "ontology:test", 1, "actor:owner", DIGEST,
                new OntologyDraftSnapshot("ontology:test", 1, "Test", "",
                        List.of(), List.of(), List.of()),
                OntologyDraftValidationService.VALIDATOR_VERSION,
                OntologyDraftValidationService.RULESET_VERSION,
                OntologyDraftValidationOutcome.RUNNING, null, List.of(),
                "actor:owner", NOW, NOW, null, attemptCount);
    }
}
