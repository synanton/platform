package org.synanton.synflux.experiment;

import org.synanton.synflux.extraction.ontology.OntologyRelease;

/** Immutable Factory manifest evidence for the ontology binding resolved before semantic processing. */
public record OntologyBindingObservation(
        String stageId,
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
        String contractVersion,
        ArtifactReference artifact
) {
    public static OntologyBindingObservation from(
            String stageId, OntologyRelease release, ArtifactReference artifact) {
        return new OntologyBindingObservation(
                stageId,
                release.bindingSource(),
                release.bindingId(),
                release.bindingRevision(),
                release.bindingScopeType(),
                release.bindingScopeKey(),
                release.projectReleaseId(),
                release.projectReleaseDigest(),
                release.ontologyId(),
                release.releaseId(),
                release.releaseDigest(),
                release.bindingContractVersion(),
                artifact);
    }
}
