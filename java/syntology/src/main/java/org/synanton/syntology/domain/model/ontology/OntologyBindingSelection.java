package org.synanton.syntology.domain.model.ontology;

/** Explicit exact selection input; optional expected identity fields are verified when supplied. */
public record OntologyBindingSelection(
        String projectReleaseId,
        String projectReleaseDigest,
        String ontologyId,
        String ontologyReleaseId,
        String ontologyReleaseDigest
) {
    public OntologyBindingSelection(String projectReleaseId, String ontologyId) {
        this(projectReleaseId, null, ontologyId, null, null);
    }

    public boolean hasDigestExpectations() {
        return projectReleaseDigest != null || ontologyReleaseId != null
                || ontologyReleaseDigest != null;
    }
}
