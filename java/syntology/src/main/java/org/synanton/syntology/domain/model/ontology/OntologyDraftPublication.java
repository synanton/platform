package org.synanton.syntology.domain.model.ontology;

import java.time.Instant;

/** Immutable publication evidence linking one validated draft snapshot to an ontology release. */
public record OntologyDraftPublication(
        String tenantId,
        String releaseId,
        String ontologyId,
        String version,
        long draftRevision,
        String draftOwnerActorId,
        String contentDigest,
        String releaseDigest,
        OntologyDraftSnapshot snapshot,
        String validationRunId,
        String validatorVersion,
        String rulesetVersion,
        String validationResultDigest,
        String publishedBy,
        Instant publishedAt
) {
}
