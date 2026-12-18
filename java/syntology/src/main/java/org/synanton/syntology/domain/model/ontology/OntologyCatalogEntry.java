package org.synanton.syntology.domain.model.ontology;

import java.time.Instant;
import java.util.List;

/** Tenant-visible ontology catalog entry combining immutable releases and an owned draft summary. */
public record OntologyCatalogEntry(
        String ontologyId,
        String name,
        String description,
        String status,
        List<String> namespaces,
        ReleaseSummary activeRelease,
        ReleaseSummary latestRelease,
        DraftSummary draft,
        Instant createdAt,
        Instant updatedAt
) {
    public record ReleaseSummary(
            String releaseId,
            String version,
            String status,
            String releaseDigest,
            Instant createdAt
    ) {
    }

    public record DraftSummary(
            long revision,
            String ownerActorId,
            String updatedBy,
            Instant createdAt,
            Instant updatedAt
    ) {
    }
}
