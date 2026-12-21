package org.synanton.synflux.experiment;

import java.util.List;
import java.util.Map;

/** Immutable canonical-resolution stage artifact and provenance. */
public record CanonicalResolutionReport(
        String schemaVersion,
        String tenantId,
        String bindingSource,
        String bindingId,
        Long bindingRevision,
        String bindingScopeType,
        String bindingScopeKey,
        String projectReleaseId,
        String projectReleaseDigest,
        String ontologyId,
        String ontologyReleaseId,
        String ontologyReleaseDigest,
        String bindingContractVersion,
        String catalogVersion,
        String catalogDigest,
        String strategyVersion,
        String upstreamMentionExtractionStatus,
        Map<String, Integer> outcomeCounts,
        List<CandidateResolution> results,
        List<String> diagnostics
) {
    public static final String SCHEMA_VERSION = "experiment-factory-canonical-resolution-v1";

    public CanonicalResolutionReport {
        outcomeCounts = outcomeCounts == null ? Map.of() : Map.copyOf(outcomeCounts);
        results = results == null ? List.of() : List.copyOf(results);
        diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
    }

    public record CandidateResolution(
            String mentionId,
            String surfaceForm,
            String proposedType,
            String normalizedSurface,
            CanonicalResolutionOutcome outcome,
            String resolutionStatus,
            String canonicalId,
            String canonicalLabel,
            String matchMethod,
            String reason,
            String strategyVersion,
            String catalogVersion,
            String catalogDigest,
            String sourceContentRefId,
            String sourceVersionId,
            Integer chunkOrdinal,
            Integer charStart,
            Integer charEnd,
            String context,
            String extractionGeneration
    ) {
    }
}
