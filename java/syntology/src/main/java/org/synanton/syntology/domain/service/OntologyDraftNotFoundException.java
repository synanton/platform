package org.synanton.syntology.domain.service;

/** Hidden/unavailable ontology draft; ownership failures are indistinguishable from absence. */
public class OntologyDraftNotFoundException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public OntologyDraftNotFoundException(String ontologyId) {
        super("Ontology draft not found: " + ontologyId);
    }
}
