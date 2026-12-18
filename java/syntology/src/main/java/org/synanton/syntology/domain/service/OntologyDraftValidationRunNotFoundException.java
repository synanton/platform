package org.synanton.syntology.domain.service;

/** Hidden/unaligned persisted draft validation run. */
public class OntologyDraftValidationRunNotFoundException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public OntologyDraftValidationRunNotFoundException(String validationRunId) {
        super("Ontology draft validation run not found: " + validationRunId);
    }
}
