package org.synanton.synflux.experiment;

import java.util.List;

/** Immutable Factory manifest evidence for consumed upstream mention extraction/typing outputs. */
public record MentionExtractionObservation(
        String stageId,
        String tenantId,
        String contentRefId,
        String sourceVersionId,
        String extractionGeneration,
        int chunkCount,
        int candidateCount,
        ArtifactReference artifact,
        List<String> diagnostics
) {
    public MentionExtractionObservation {
        diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
    }

    public static MentionExtractionObservation from(
            String stageId, MentionExtractionReport report, ArtifactReference artifact) {
        return new MentionExtractionObservation(
                stageId,
                report.tenantId(),
                report.contentRefId(),
                report.sourceVersionId(),
                report.extractionGeneration(),
                report.chunkCount(),
                report.candidateCount(),
                artifact,
                report.diagnostics());
    }
}
