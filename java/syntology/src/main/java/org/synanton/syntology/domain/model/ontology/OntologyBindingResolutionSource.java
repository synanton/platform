package org.synanton.syntology.domain.model.ontology;

/** Explainable origin of a resolved ontology binding. */
public enum OntologyBindingResolutionSource {
    EXPLICIT_RUN,
    EXPLICIT_PROJECT_RELEASE,
    WORKSPACE_DEFAULT,
    LEGACY_ACTIVE_DEFAULT
}
