package org.synanton.synflux.experiment;

import java.util.List;

/** Immutable artifact of persisted real mention-extraction and typing outputs. */
public record MentionExtractionReport(
        String schemaVersion,
        String tenantId,
        String contentRefId,
        String sourceVersionId,
        String extractionGeneration,
        int chunkCount,
        int candidateCount,
        List<TypedMentionCandidate> candidates,
        List<ChunkProvenance> chunkProvenance,
        List<String> diagnostics
) {
    public static final String SCHEMA_VERSION = "experiment-factory-mention-extraction-v1";

    public MentionExtractionReport {
        candidates = candidates == null ? List.of() : List.copyOf(candidates);
        chunkProvenance = chunkProvenance == null ? List.of() : List.copyOf(chunkProvenance);
        diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
    }

    public record ChunkProvenance(
            int chunkOrdinal,
            String extractedAt,
            String promptVersion,
            String promptCompiledDigest,
            String promptRenderedDigest,
            String schemaVersion,
            String schemaDigest,
            String finishReason,
            String gatewayRequestId,
            String gatewayExecutionId
    ) {
    }
}
