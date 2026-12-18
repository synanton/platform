package org.synanton.syntology.domain.service;

/** Stable ontology-authoring conflict: duplicate identity or stale draft revision. */
public class OntologyAuthoringConflictException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public OntologyAuthoringConflictException(String message) {
        super(message);
    }
}
