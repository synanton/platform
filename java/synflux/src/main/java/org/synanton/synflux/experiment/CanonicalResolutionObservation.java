package org.synanton.synflux.experiment;

import java.util.List;
import java.util.Map;

/** Immutable Factory manifest evidence for canonical resolution against one pinned binding. */
public record CanonicalResolutionObservation(
        String stageId,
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
        List<CandidateOutcome> outcomes,
        ArtifactReference artifact
) {
    public CanonicalResolutionObservation {
        outcomeCounts = outcomeCounts == null ? Map.of() : Map.copyOf(outcomeCounts);
        outcomes = outcomes == null ? List.of() : List.copyOf(outcomes);
    }

    public static CanonicalResolutionObservation from(
            String stageId, CanonicalResolutionReport report, ArtifactReference artifact) {
        return new CanonicalResolutionObservation(
                stageId,
                report.tenantId(),
                report.bindingSource(),
                report.bindingId(),
                report.bindingRevision(),
                report.bindingScopeType(),
                report.bindingScopeKey(),
                report.projectReleaseId(),
                report.projectReleaseDigest(),
                report.ontologyId(),
                report.ontologyReleaseId(),
                report.ontologyReleaseDigest(),
                report.bindingContractVersion(),
                report.catalogVersion(),
                report.catalogDigest(),
                report.strategyVersion(),
                report.upstreamMentionExtractionStatus(),
                report.outcomeCounts(),
                report.results().stream().map(result -> new CandidateOutcome(
                        result.mentionId(), result.outcome(), result.resolutionStatus(),
                        result.canonicalId(), result.canonicalLabel(), result.matchMethod(),
                        result.reason())).toList(),
                artifact);
    }

    public record CandidateOutcome(
            String mentionId,
            CanonicalResolutionOutcome outcome,
            String resolutionStatus,
            String canonicalId,
            String canonicalLabel,
            String matchMethod,
            String reason
    ) {
    }
}
