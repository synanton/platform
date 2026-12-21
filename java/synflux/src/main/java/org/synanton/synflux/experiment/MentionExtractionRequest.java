package org.synanton.synflux.experiment;

import java.util.UUID;

/** Exact upstream extraction identity whose persisted mention/typing outputs are consumed. */
public record MentionExtractionRequest(
        String tenantId,
        UUID contentRefId,
        UUID sourceVersionId,
        UUID extractionGeneration,
        int expectedChunkCount
) {
}
