package org.synanton.syntology.domain.service;

import org.synanton.syntology.domain.model.project.ProjectManifestValidationResult;

import java.util.List;

/** Stable manifest/artifact/eligibility validation failure with actionable diagnostics. */
public class ProjectValidationException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private final transient List<ProjectManifestValidationResult.Diagnostic> diagnostics;

    public ProjectValidationException(String message, List<ProjectManifestValidationResult.Diagnostic> diagnostics) {
        super(message);
        this.diagnostics = List.copyOf(diagnostics);
    }

    public List<ProjectManifestValidationResult.Diagnostic> diagnostics() {
        return diagnostics;
    }
}
