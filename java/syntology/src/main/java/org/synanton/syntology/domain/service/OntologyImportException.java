package org.synanton.syntology.domain.service;

import org.synanton.syntology.domain.model.ontology.OntologyDraftDiagnostic;

import java.util.List;

/** Structured ontology import rejection; no draft or release is modified. */
public class OntologyImportException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    private final transient List<OntologyDraftDiagnostic> diagnostics;

    public OntologyImportException(List<OntologyDraftDiagnostic> diagnostics) {
        super("Ontology import failed validation");
        this.diagnostics = List.copyOf(diagnostics);
    }

    public List<OntologyDraftDiagnostic> diagnostics() {
        return diagnostics;
    }

    public static OntologyImportException single(
            String code, String message, String remediation) {
        return new OntologyImportException(List.of(new OntologyDraftDiagnostic(
                code, "/import", null, message, remediation)));
    }
}
