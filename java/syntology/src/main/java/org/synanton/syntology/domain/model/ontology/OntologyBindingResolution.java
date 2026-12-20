package org.synanton.syntology.domain.model.ontology;

import java.util.List;
import java.util.Objects;

/** Explainable successful binding resolution; carries exact selected identity and decision trace. */
public record OntologyBindingResolution(
        OntologyBindingResolutionSource source,
        OntologyBindingScopeType scopeType,
        String scopeKey,
        String bindingId,
        Long bindingRevision,
        String projectReleaseId,
        String projectReleaseDigest,
        String ontologyId,
        String ontologyReleaseId,
        String ontologyReleaseDigest,
        String contractVersion,
        List<OntologyBindingResolutionCandidate> diagnostics
) {
    public OntologyBindingResolution {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(ontologyId, "ontologyId");
        Objects.requireNonNull(ontologyReleaseId, "ontologyReleaseId");
        diagnostics = diagnostics == null ? List.of() : List.copyOf(diagnostics);
    }
}
