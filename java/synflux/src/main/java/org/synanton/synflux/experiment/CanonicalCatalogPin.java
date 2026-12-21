package org.synanton.synflux.experiment;

/** Exact ontology-release and catalog pin used by the canonical-resolution Factory stage. */
public record CanonicalCatalogPin(
        String ontologyId,
        String ontologyReleaseId,
        String ontologyReleaseDigest,
        String catalogVersion,
        String catalogDigest
) {
}
