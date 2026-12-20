package org.synanton.synflux.experiment;

/** One observed stage attempt, linked to existing Processing Run/operation/workflow identity when available. */
public record StageObservation(
        String stageId,
        String componentId,
        String componentVersion,
        String contractVersion,
        int attempt,
        ExperimentOutcome outcome,
        ArtifactReference inputArtifact,
        ArtifactReference outputArtifact,
        String processingRunId,
        String operationId,
        String workflowId,
        String ingestionRunId,
        String startedAt,
        String endedAt,
        String diagnostic
) {
}
