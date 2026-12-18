package org.synanton.syntology.domain.model.ontology;

/** Persisted lifecycle state for an ontology-draft validation run. */
public enum OntologyDraftValidationOutcome {
    QUEUED,
    RUNNING,
    SUCCEEDED,
    FAILED
}
