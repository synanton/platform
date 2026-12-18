package org.synanton.syntology.domain.service;

import org.synanton.syntology.domain.model.ontology.OntologyDraftDiagnostic;

import java.util.List;

/** Validated draft rejection with stable, actionable diagnostics. */
public class OntologyDraftValidationException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    private final transient List<OntologyDraftDiagnostic> diagnostics;

    public OntologyDraftValidationException(List<OntologyDraftDiagnostic> diagnostics) {
        super("Ontology draft failed validation");
        this.diagnostics = List.copyOf(diagnostics);
    }

    public List<OntologyDraftDiagnostic> diagnostics() {
        return diagnostics;
    }
}
