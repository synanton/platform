package org.synanton.syntology.domain.model.project;

/** Exact ontology module release pinned inside one ProjectRelease. */
public record ProjectReleaseModule(
        String projectReleaseId,
        String projectReleaseDigest,
        String ontologyId,
        String ontologyReleaseId,
        String ontologyReleaseDigest
) {
}
